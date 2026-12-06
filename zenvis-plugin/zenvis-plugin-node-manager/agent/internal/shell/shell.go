package shell

import (
	"crypto/rand"
	"encoding/base64"
	"errors"
	"io"
	"os/exec"
	"sync"
	"time"
)

const maxBufferBytes = 1024 * 1024

type Manager struct {
	mu          sync.RWMutex
	sessions    map[string]*Session
	maxSessions int
	idleTimeout time.Duration
	shell       string
}

type Session struct {
	ID        string
	cmd       *exec.Cmd
	stdin     io.WriteCloser
	stdout    io.ReadCloser
	mu        sync.Mutex
	notify    chan struct{}
	buffer    []byte
	start     int64
	end       int64
	done      bool
	closed    bool
	lastUsed  time.Time
	cols      int
	rows      int
	closeOnce sync.Once
}

type Output struct {
	Cursor int64  `json:"cursor"`
	Data   string `json:"data_base64"`
	EOF    bool   `json:"eof"`
	Gap    bool   `json:"gap"`
}

func NewManager(maxSessions int, idleTimeout time.Duration, shell string) *Manager {
	if maxSessions <= 0 {
		maxSessions = 4
	}
	if idleTimeout <= 0 {
		idleTimeout = 15 * time.Minute
	}
	return &Manager{
		sessions:    make(map[string]*Session),
		maxSessions: maxSessions,
		idleTimeout: idleTimeout,
		shell:       shell,
	}
}

func (m *Manager) Create(cols, rows int) (string, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if len(m.sessions) >= m.maxSessions {
		m.cleanupLocked()
		if len(m.sessions) >= m.maxSessions {
			return "", errors.New("maximum shell sessions reached")
		}
	}
	cmd, err := newShellCommand(m.shell)
	if err != nil {
		return "", err
	}
	stdin, err := cmd.StdinPipe()
	if err != nil {
		return "", err
	}
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		return "", err
	}
	cmd.Stderr = cmd.Stdout
	if err := cmd.Start(); err != nil {
		return "", err
	}
	id, err := randomID()
	if err != nil {
		_ = cmd.Process.Kill()
		return "", err
	}
	if cols <= 0 {
		cols = 120
	}
	if rows <= 0 {
		rows = 32
	}
	session := &Session{
		ID:       id,
		cmd:      cmd,
		stdin:    stdin,
		stdout:   stdout,
		notify:   make(chan struct{}, 1),
		lastUsed: time.Now(),
		cols:     cols,
		rows:     rows,
	}
	m.sessions[id] = session
	go session.readLoop()
	go session.waitLoop()
	return id, nil
}

func (m *Manager) Input(id string, data []byte) error {
	session, err := m.get(id)
	if err != nil {
		return err
	}
	session.touch()
	_, err = session.stdin.Write(data)
	return err
}

func (m *Manager) Output(id string, cursor int64, wait time.Duration) (Output, error) {
	session, err := m.get(id)
	if err != nil {
		return Output{}, err
	}
	session.touch()
	return session.read(cursor, wait), nil
}

func (m *Manager) Resize(id string, cols, rows int) error {
	session, err := m.get(id)
	if err != nil {
		return err
	}
	session.mu.Lock()
	if cols > 0 {
		session.cols = cols
	}
	if rows > 0 {
		session.rows = rows
	}
	session.lastUsed = time.Now()
	session.mu.Unlock()
	return nil
}

func (m *Manager) Close(id string) error {
	session, err := m.get(id)
	if err != nil {
		return err
	}
	session.close()
	m.mu.Lock()
	delete(m.sessions, id)
	m.mu.Unlock()
	return nil
}

func (m *Manager) CloseAll() {
	m.mu.Lock()
	sessions := make([]*Session, 0, len(m.sessions))
	for _, session := range m.sessions {
		sessions = append(sessions, session)
	}
	m.sessions = make(map[string]*Session)
	m.mu.Unlock()
	for _, session := range sessions {
		session.close()
	}
}

func (m *Manager) Cleanup() {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.cleanupLocked()
}

func (m *Manager) cleanupLocked() {
	cutoff := time.Now().Add(-m.idleTimeout)
	for id, session := range m.sessions {
		session.mu.Lock()
		idle := session.lastUsed.Before(cutoff)
		session.mu.Unlock()
		if idle {
			session.close()
			delete(m.sessions, id)
		}
	}
}

func (m *Manager) get(id string) (*Session, error) {
	m.mu.RLock()
	defer m.mu.RUnlock()
	session, ok := m.sessions[id]
	if !ok {
		return nil, errors.New("shell session not found")
	}
	return session, nil
}

func (s *Session) readLoop() {
	buf := make([]byte, 8192)
	for {
		n, err := s.stdout.Read(buf)
		if n > 0 {
			s.append(buf[:n])
		}
		if err != nil {
			s.finish()
			return
		}
	}
}

func (s *Session) waitLoop() {
	_ = s.cmd.Wait()
	s.finish()
}

func (s *Session) finish() {
	s.mu.Lock()
	s.done = true
	s.mu.Unlock()
	s.wake()
}

func (s *Session) wake() {
	select {
	case s.notify <- struct{}{}:
	default:
	}
}

func (s *Session) append(data []byte) {
	s.mu.Lock()
	s.buffer = append(s.buffer, data...)
	s.end += int64(len(data))
	if len(s.buffer) > maxBufferBytes {
		drop := len(s.buffer) - maxBufferBytes
		s.buffer = append([]byte(nil), s.buffer[drop:]...)
		s.start += int64(drop)
	}
	s.mu.Unlock()
	s.wake()
}

func (s *Session) read(cursor int64, wait time.Duration) Output {
	deadline := time.Now().Add(wait)
	for {
		s.mu.Lock()
		if cursor < s.start {
			data := append([]byte(nil), s.buffer...)
			end := s.end
			done := s.done
			s.mu.Unlock()
			return Output{
				Cursor: end,
				Data:   base64.StdEncoding.EncodeToString(data),
				EOF:    done,
				Gap:    true,
			}
		}
		if cursor < s.end || s.done {
			offset := cursor - s.start
			if offset < 0 {
				offset = 0
			}
			if offset > int64(len(s.buffer)) {
				offset = int64(len(s.buffer))
			}
			data := append([]byte(nil), s.buffer[offset:]...)
			end := s.end
			done := s.done
			s.mu.Unlock()
			return Output{
				Cursor: end,
				Data:   base64.StdEncoding.EncodeToString(data),
				EOF:    done,
			}
		}
		s.mu.Unlock()
		if wait <= 0 {
			return Output{Cursor: cursor}
		}
		remaining := time.Until(deadline)
		if remaining <= 0 {
			return Output{Cursor: cursor}
		}
		timer := time.NewTimer(remaining)
		select {
		case <-s.notify:
			timer.Stop()
		case <-timer.C:
			return Output{Cursor: cursor}
		}
	}
}

func (s *Session) touch() {
	s.mu.Lock()
	s.lastUsed = time.Now()
	s.mu.Unlock()
}

func (s *Session) close() {
	s.closeOnce.Do(func() {
		s.mu.Lock()
		s.closed = true
		s.done = true
		s.mu.Unlock()
		s.wake()
		_ = s.stdin.Close()
		if s.cmd.Process != nil {
			_ = s.cmd.Process.Kill()
		}
	})
}

func randomID() (string, error) {
	buf := make([]byte, 16)
	if _, err := rand.Read(buf); err != nil {
		return "", err
	}
	return base64.RawURLEncoding.EncodeToString(buf), nil
}
