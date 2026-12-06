package jobs

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"errors"
	"os"
	"os/exec"
	"runtime"
	"strings"
	"sync"
	"time"
)

type Request struct {
	Kind           string            `json:"kind"`
	Command        string            `json:"command"`
	ScriptPath     string            `json:"script_path"`
	ScriptContent  string            `json:"script_content"`
	Interpreter    string            `json:"interpreter"`
	Args           []string          `json:"args"`
	Cwd            string            `json:"cwd"`
	Env            map[string]string `json:"env"`
	TimeoutSeconds int               `json:"timeout_seconds"`
}

type Job struct {
	ID         string `json:"job_id"`
	Kind       string `json:"kind"`
	Status     string `json:"status"`
	ExitCode   int    `json:"exit_code"`
	Stdout     string `json:"stdout"`
	Stderr     string `json:"stderr"`
	Truncated  bool   `json:"truncated"`
	Error      string `json:"error"`
	CreatedAt  int64  `json:"created_at"`
	StartedAt  int64  `json:"started_at"`
	FinishedAt int64  `json:"finished_at"`
}

type Manager struct {
	mu         sync.RWMutex
	jobs       map[string]*jobState
	sem        chan struct{}
	ctx        context.Context
	cancel     context.CancelFunc
	maxOutput  int64
	defaultTTL time.Duration
	maxTTL     time.Duration
	shell      string
	wg         sync.WaitGroup
}

type jobState struct {
	mu     sync.RWMutex
	job    Job
	cancel context.CancelFunc
}

func NewManager(concurrency int, maxOutput int64, defaultTimeout, maxTimeout time.Duration, shell string) *Manager {
	if concurrency <= 0 {
		concurrency = 4
	}
	if maxOutput <= 0 {
		maxOutput = 1024 * 1024
	}
	ctx, cancel := context.WithCancel(context.Background())
	return &Manager{
		jobs:       make(map[string]*jobState),
		sem:        make(chan struct{}, concurrency),
		ctx:        ctx,
		cancel:     cancel,
		maxOutput:  maxOutput,
		defaultTTL: defaultTimeout,
		maxTTL:     maxTimeout,
		shell:      shell,
	}
}

func (m *Manager) Close() {
	m.cancel()
	m.wg.Wait()
}

func (m *Manager) Create(req Request) (string, error) {
	if err := validate(req); err != nil {
		return "", err
	}
	id, err := randomID()
	if err != nil {
		return "", err
	}
	timeout := time.Duration(req.TimeoutSeconds) * time.Second
	if timeout <= 0 {
		timeout = m.defaultTTL
	}
	if timeout > m.maxTTL {
		timeout = m.maxTTL
	}
	ctx, cancel := context.WithTimeout(m.ctx, timeout)
	state := &jobState{
		job:    Job{ID: id, Kind: req.Kind, Status: "QUEUED", CreatedAt: time.Now().UnixMilli()},
		cancel: cancel,
	}
	m.mu.Lock()
	m.jobs[id] = state
	m.mu.Unlock()
	m.wg.Add(1)
	go func() {
		defer m.wg.Done()
		defer cancel()
		select {
		case m.sem <- struct{}{}:
			defer func() { <-m.sem }()
		case <-ctx.Done():
			m.mark(state, "CANCELED", "job canceled before start")
			return
		case <-m.ctx.Done():
			m.mark(state, "CANCELED", "agent stopped")
			return
		}
		m.update(state, func(job *Job) {
			job.Status = "RUNNING"
			job.StartedAt = time.Now().UnixMilli()
		})
		m.execute(ctx, state, req)
	}()
	return id, nil
}

func (m *Manager) Get(id string) (Job, bool) {
	m.mu.RLock()
	state, ok := m.jobs[id]
	m.mu.RUnlock()
	if !ok {
		return Job{}, false
	}
	state.mu.RLock()
	defer state.mu.RUnlock()
	return state.job, true
}

func (m *Manager) Cancel(id string) bool {
	m.mu.RLock()
	state, ok := m.jobs[id]
	m.mu.RUnlock()
	if !ok {
		return false
	}
	state.cancel()
	m.update(state, func(job *Job) {
		if job.Status == "QUEUED" || job.Status == "RUNNING" {
			job.Status = "CANCELED"
			job.Error = "job canceled"
			job.FinishedAt = time.Now().UnixMilli()
		}
	})
	return true
}

func (m *Manager) execute(ctx context.Context, state *jobState, req Request) {
	cleanup := func() {}
	if req.Kind == "script" && strings.TrimSpace(req.ScriptPath) == "" &&
		strings.TrimSpace(req.ScriptContent) != "" {
		path, err := writeScript(req.ScriptContent, req.Interpreter)
		if err != nil {
			m.mark(state, "FAILED", "cannot create temporary script")
			return
		}
		req.ScriptPath = path
		cleanup = func() { _ = os.Remove(path) }
	}
	defer cleanup()
	command, args, err := buildCommand(req, m.shell)
	if err != nil {
		m.mark(state, "FAILED", err.Error())
		return
	}
	cmd := exec.CommandContext(ctx, command, args...)
	prepareCommand(cmd)
	cmd.Dir = req.Cwd
	cmd.Env = os.Environ()
	for key, value := range req.Env {
		cmd.Env = append(cmd.Env, key+"="+value)
	}
	stdout := newLimitedBuffer(m.maxOutput)
	stderr := newLimitedBuffer(m.maxOutput)
	cmd.Stdout = stdout
	cmd.Stderr = stderr
	err = cmd.Run()
	exitCode := 0
	status := "SUCCESS"
	errorText := ""
	if err != nil {
		var exitErr *exec.ExitError
		if errors.As(err, &exitErr) {
			exitCode = exitErr.ExitCode()
		} else {
			exitCode = 1
			errorText = err.Error()
		}
		status = "FAILED"
	}
	if errors.Is(ctx.Err(), context.DeadlineExceeded) {
		status = "TIMEOUT"
		errorText = "job timed out"
	}
	if errors.Is(ctx.Err(), context.Canceled) {
		status = "CANCELED"
		if errorText == "" {
			errorText = "job canceled"
		}
	}
	m.update(state, func(job *Job) {
		if job.Status == "CANCELED" {
			status = "CANCELED"
		}
		job.Status = status
		job.ExitCode = exitCode
		job.Stdout = string(stdout.Bytes())
		job.Stderr = string(stderr.Bytes())
		job.Truncated = stdout.Truncated() || stderr.Truncated()
		job.Error = errorText
		job.FinishedAt = time.Now().UnixMilli()
	})
}

func (m *Manager) mark(state *jobState, status, errorText string) {
	m.update(state, func(job *Job) {
		job.Status = status
		job.Error = errorText
		job.FinishedAt = time.Now().UnixMilli()
	})
}

func (m *Manager) update(state *jobState, fn func(*Job)) {
	state.mu.Lock()
	defer state.mu.Unlock()
	fn(&state.job)
}

func validate(req Request) error {
	switch req.Kind {
	case "command":
		if strings.TrimSpace(req.Command) == "" {
			return errors.New("command is required")
		}
	case "script":
		if strings.TrimSpace(req.ScriptPath) == "" && strings.TrimSpace(req.ScriptContent) == "" {
			return errors.New("script_path or script_content is required")
		}
		if len(req.ScriptContent) > 1024*1024 {
			return errors.New("script_content must not exceed 1 MiB")
		}
	default:
		return errors.New("kind must be command or script")
	}
	return nil
}

func writeScript(content, interpreter string) (string, error) {
	extension := ".sh"
	lower := strings.ToLower(strings.TrimSpace(interpreter))
	if strings.Contains(lower, "powershell") || strings.Contains(lower, "pwsh") {
		extension = ".ps1"
	} else if strings.Contains(lower, "python") {
		extension = ".py"
	} else if strings.Contains(lower, "cmd.exe") || strings.Contains(lower, "cmd") {
		extension = ".cmd"
	}
	file, err := os.CreateTemp("", "znm-script-*"+extension)
	if err != nil {
		return "", err
	}
	path := file.Name()
	if _, err := file.WriteString(content); err != nil {
		_ = file.Close()
		_ = os.Remove(path)
		return "", err
	}
	if err := file.Close(); err != nil {
		_ = os.Remove(path)
		return "", err
	}
	if err := os.Chmod(path, 0o700); err != nil {
		_ = os.Remove(path)
		return "", err
	}
	return path, nil
}

func buildCommand(req Request, shell string) (string, []string, error) {
	if req.Kind == "command" {
		if runtime.GOOS == "windows" {
			return "cmd.exe", []string{"/C", req.Command}, nil
		}
		if strings.TrimSpace(shell) == "" {
			shell = "/bin/sh"
		}
		return shell, []string{"-c", req.Command}, nil
	}
	interpreter := strings.TrimSpace(req.Interpreter)
	if interpreter == "" {
		if runtime.GOOS == "windows" {
			interpreter = "cmd.exe"
		} else {
			interpreter = "/bin/sh"
		}
	}
	args := make([]string, 0, len(req.Args)+1)
	if runtime.GOOS == "windows" && strings.EqualFold(interpreter, "cmd.exe") {
		args = append(args, "/C", req.ScriptPath)
	} else if runtime.GOOS == "windows" &&
		(strings.Contains(strings.ToLower(interpreter), "powershell") ||
			strings.Contains(strings.ToLower(interpreter), "pwsh")) {
		args = append(args, "-NoLogo", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", req.ScriptPath)
	} else {
		args = append(args, req.ScriptPath)
	}
	args = append(args, req.Args...)
	return interpreter, args, nil
}

func randomID() (string, error) {
	buf := make([]byte, 16)
	if _, err := rand.Read(buf); err != nil {
		return "", err
	}
	return hex.EncodeToString(buf), nil
}

type limitedBuffer struct {
	mu        sync.Mutex
	buf       []byte
	max       int64
	truncated bool
}

func newLimitedBuffer(max int64) *limitedBuffer {
	return &limitedBuffer{max: max}
}

func (b *limitedBuffer) Write(p []byte) (int, error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	original := len(p)
	if int64(len(b.buf))+int64(original) > b.max {
		remaining := int(b.max) - len(b.buf)
		if remaining > 0 {
			b.buf = append(b.buf, p[:remaining]...)
		}
		b.truncated = true
		return original, nil
	}
	b.buf = append(b.buf, p...)
	return original, nil
}

func (b *limitedBuffer) Bytes() []byte {
	b.mu.Lock()
	defer b.mu.Unlock()
	out := make([]byte, len(b.buf))
	copy(out, b.buf)
	return out
}

func (b *limitedBuffer) Truncated() bool {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.truncated
}
