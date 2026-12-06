package files

import (
	"crypto/rand"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"
)

type InitRequest struct {
	Path      string `json:"path"`
	Size      int64  `json:"size"`
	Mode      string `json:"mode"`
	Overwrite bool   `json:"overwrite"`
}

type Status struct {
	UploadID    string `json:"upload_id"`
	Offset      int64  `json:"offset"`
	Size        int64  `json:"size"`
	Done        bool   `json:"done"`
	Error       string `json:"error"`
	Destination string `json:"destination"`
}

type Manager struct {
	mu             sync.RWMutex
	uploads        map[string]*upload
	allowedRoots   []string
	maxUploadBytes int64
	chunkBytes     int64
}

type upload struct {
	mu        sync.Mutex
	id        string
	path      string
	partPath  string
	file      *os.File
	size      int64
	offset    int64
	mode      os.FileMode
	overwrite bool
	done      bool
	errorText string
	createdAt time.Time
}

func NewManager(allowedRoots []string, maxUploadBytes, chunkBytes int64) *Manager {
	return &Manager{
		uploads:        make(map[string]*upload),
		allowedRoots:   allowedRoots,
		maxUploadBytes: maxUploadBytes,
		chunkBytes:     chunkBytes,
	}
}

func (m *Manager) Init(req InitRequest) (Status, error) {
	if len(m.allowedRoots) == 0 {
		return Status{}, errors.New("file upload is disabled: security.allowed_file_roots is empty")
	}
	if req.Size < 0 || req.Size > m.maxUploadBytes {
		return Status{}, fmt.Errorf("file size must be between 0 and %d bytes", m.maxUploadBytes)
	}
	path, err := m.resolvePath(req.Path)
	if err != nil {
		return Status{}, err
	}
	if info, err := os.Lstat(path); err == nil {
		if info.Mode()&os.ModeSymlink != 0 {
			return Status{}, errors.New("destination must not be a symbolic link")
		}
		if info.IsDir() {
			return Status{}, errors.New("destination is a directory")
		}
		if !req.Overwrite {
			return Status{}, errors.New("destination exists and overwrite is disabled")
		}
	} else if !errors.Is(err, os.ErrNotExist) {
		return Status{}, err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return Status{}, err
	}
	mode, err := parseMode(req.Mode)
	if err != nil {
		return Status{}, err
	}
	id, err := randomID()
	if err != nil {
		return Status{}, err
	}
	partPath := filepath.Join(filepath.Dir(path), "."+filepath.Base(path)+".znm-"+id+".part")
	file, err := os.OpenFile(partPath, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0o600)
	if err != nil {
		return Status{}, err
	}
	item := &upload{
		id:        id,
		path:      path,
		partPath:  partPath,
		file:      file,
		size:      req.Size,
		mode:      mode,
		overwrite: req.Overwrite,
		createdAt: time.Now(),
	}
	m.mu.Lock()
	m.cleanupLocked()
	m.uploads[id] = item
	m.mu.Unlock()
	return item.status(), nil
}

func (m *Manager) Write(uploadID string, offset int64, body []byte, chunkSHA256 string) (Status, error) {
	item, err := m.find(uploadID)
	if err != nil {
		return Status{}, err
	}
	item.mu.Lock()
	defer item.mu.Unlock()
	if item.done {
		return item.statusLocked(), errors.New("upload already completed")
	}
	if item.errorText != "" {
		return item.statusLocked(), errors.New(item.errorText)
	}
	if offset != item.offset {
		return item.statusLocked(), fmt.Errorf("offset mismatch: expected %d", item.offset)
	}
	if int64(len(body)) == 0 {
		return item.statusLocked(), errors.New("empty chunk")
	}
	if int64(len(body)) > m.chunkBytes {
		return item.statusLocked(), fmt.Errorf("chunk exceeds %d bytes", m.chunkBytes)
	}
	if strings.TrimSpace(chunkSHA256) == "" {
		return item.statusLocked(), errors.New("X-Zenvis-Chunk-Sha256 is required")
	}
	sum := sha256.Sum256(body)
	if !strings.EqualFold(hex.EncodeToString(sum[:]), strings.TrimSpace(chunkSHA256)) {
		return item.statusLocked(), errors.New("chunk sha256 mismatch")
	}
	if item.offset+int64(len(body)) > item.size {
		return item.statusLocked(), errors.New("chunk exceeds declared file size")
	}
	if _, err := item.file.Write(body); err != nil {
		item.errorText = err.Error()
		return item.statusLocked(), err
	}
	item.offset += int64(len(body))
	return item.statusLocked(), nil
}

func (m *Manager) Complete(uploadID string) (Status, error) {
	item, err := m.find(uploadID)
	if err != nil {
		return Status{}, err
	}
	item.mu.Lock()
	defer item.mu.Unlock()
	if item.done {
		return item.statusLocked(), nil
	}
	if item.offset != item.size {
		return item.statusLocked(), fmt.Errorf("upload incomplete: %d/%d", item.offset, item.size)
	}
	if err := item.file.Sync(); err != nil {
		item.errorText = err.Error()
		return item.statusLocked(), err
	}
	if err := item.file.Close(); err != nil {
		item.errorText = err.Error()
		return item.statusLocked(), err
	}
	item.file = nil
	if err := os.Chmod(item.partPath, item.mode); err != nil {
		item.errorText = err.Error()
		return item.statusLocked(), err
	}
	if item.overwrite {
		if _, err := os.Lstat(item.path); err == nil {
			if err := os.Remove(item.path); err != nil {
				item.errorText = err.Error()
				return item.statusLocked(), err
			}
		}
	}
	if err := os.Rename(item.partPath, item.path); err != nil {
		item.errorText = err.Error()
		return item.statusLocked(), err
	}
	item.done = true
	return item.statusLocked(), nil
}

func (m *Manager) Status(uploadID string) (Status, error) {
	item, err := m.find(uploadID)
	if err != nil {
		return Status{}, err
	}
	item.mu.Lock()
	defer item.mu.Unlock()
	return item.statusLocked(), nil
}

func (m *Manager) find(uploadID string) (*upload, error) {
	m.mu.RLock()
	defer m.mu.RUnlock()
	item, ok := m.uploads[uploadID]
	if !ok {
		return nil, errors.New("upload not found")
	}
	return item, nil
}

func (m *Manager) resolvePath(value string) (string, error) {
	value = strings.TrimSpace(value)
	if value == "" {
		return "", errors.New("path is required")
	}
	abs, err := filepath.Abs(value)
	if err != nil {
		return "", err
	}
	abs = filepath.Clean(abs)
	for _, root := range m.allowedRoots {
		if insideRoot(root, abs) {
			return abs, nil
		}
	}
	return "", errors.New("path is outside security.allowed_file_roots")
}

func insideRoot(root, target string) bool {
	rootAbs, err := filepath.Abs(root)
	if err != nil {
		return false
	}
	rootAbs = filepath.Clean(rootAbs)
	rel, err := filepath.Rel(rootAbs, target)
	if err != nil {
		return false
	}
	if rel == ".." || strings.HasPrefix(rel, ".."+string(os.PathSeparator)) {
		return false
	}
	if resolvedRoot, err := filepath.EvalSymlinks(rootAbs); err == nil {
		rootAbs = resolvedRoot
	}
	parent := filepath.Dir(target)
	for {
		if resolved, err := filepath.EvalSymlinks(parent); err == nil {
			rel, err := filepath.Rel(rootAbs, resolved)
			if err != nil || rel == ".." || strings.HasPrefix(rel, ".."+string(os.PathSeparator)) {
				return false
			}
			return true
		}
		next := filepath.Dir(parent)
		if next == parent {
			break
		}
		parent = next
	}
	return false
}

func parseMode(value string) (os.FileMode, error) {
	value = strings.TrimSpace(value)
	if value == "" {
		return 0o644, nil
	}
	value = strings.TrimPrefix(value, "0o")
	value = strings.TrimPrefix(value, "0")
	if value == "" {
		value = "0"
	}
	parsed, err := strconv.ParseUint(value, 8, 32)
	if err != nil {
		return 0, errors.New("mode must be an octal permission such as 0644")
	}
	if parsed > 0o777 {
		return 0, errors.New("mode must not contain setuid, setgid or sticky bits")
	}
	return os.FileMode(parsed), nil
}

func (u *upload) status() Status {
	u.mu.Lock()
	defer u.mu.Unlock()
	return u.statusLocked()
}

func (u *upload) statusLocked() Status {
	return Status{
		UploadID:    u.id,
		Offset:      u.offset,
		Size:        u.size,
		Done:        u.done,
		Error:       u.errorText,
		Destination: u.path,
	}
}

func (m *Manager) cleanupLocked() {
	cutoff := time.Now().Add(-24 * time.Hour)
	for id, item := range m.uploads {
		if item.createdAt.Before(cutoff) {
			item.mu.Lock()
			if !item.done {
				if item.file != nil {
					_ = item.file.Close()
				}
				_ = os.Remove(item.partPath)
			}
			item.mu.Unlock()
			delete(m.uploads, id)
		}
	}
}

func randomID() (string, error) {
	buf := make([]byte, 16)
	if _, err := io.ReadFull(rand.Reader, buf); err != nil {
		return "", err
	}
	return hex.EncodeToString(buf), nil
}
