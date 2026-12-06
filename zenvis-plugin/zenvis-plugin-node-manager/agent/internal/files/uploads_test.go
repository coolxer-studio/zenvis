package files

import (
	"crypto/sha256"
	"encoding/hex"
	"os"
	"path/filepath"
	"testing"
)

func TestUploadWritesFileAndRejectsTraversal(t *testing.T) {
	root := t.TempDir()
	manager := NewManager([]string{root}, 1024, 8)
	status, err := manager.Init(InitRequest{Path: filepath.Join(root, "a.txt"), Size: 5, Mode: "0644"})
	if err != nil {
		t.Fatal(err)
	}
	if _, err := manager.Write(status.UploadID, 0, []byte("hello"), chunkHash("hello")); err != nil {
		t.Fatal(err)
	}
	if _, err := manager.Complete(status.UploadID); err != nil {
		t.Fatal(err)
	}
	data, err := os.ReadFile(filepath.Join(root, "a.txt"))
	if err != nil || string(data) != "hello" {
		t.Fatalf("unexpected file %q err=%v", data, err)
	}
	if _, err := manager.Init(InitRequest{Path: filepath.Join(root, "..", "escape.txt"), Size: 1}); err == nil {
		t.Fatal("expected traversal rejection")
	}
}

func TestUploadRejectsBadChunkHashAndWrongOffset(t *testing.T) {
	root := t.TempDir()
	manager := NewManager([]string{root}, 1024, 8)
	status, err := manager.Init(InitRequest{Path: filepath.Join(root, "b.txt"), Size: 5})
	if err != nil {
		t.Fatal(err)
	}
	if _, err := manager.Write(status.UploadID, 0, []byte("hello"), "00"); err == nil {
		t.Fatal("expected hash mismatch")
	}
	if _, err := manager.Write(status.UploadID, 0, []byte("hello"), ""); err == nil {
		t.Fatal("expected missing hash rejection")
	}
	if _, err := manager.Write(status.UploadID, 2, []byte("hello"), chunkHash("hello")); err == nil {
		t.Fatal("expected offset rejection")
	}
	if _, err := manager.Write(status.UploadID, 0, []byte("hello"), chunkHash("hello")); err != nil {
		t.Fatal(err)
	}
	if _, err := manager.Complete(status.UploadID); err != nil {
		t.Fatal(err)
	}
}

func chunkHash(value string) string {
	sum := sha256.Sum256([]byte(value))
	return hex.EncodeToString(sum[:])
}

func TestUploadRejectsSymlinkDestination(t *testing.T) {
	root := t.TempDir()
	outside := t.TempDir()
	target := filepath.Join(root, "link")
	if err := os.Symlink(filepath.Join(outside, "x"), target); err != nil {
		t.Skipf("symlink unavailable: %v", err)
	}
	manager := NewManager([]string{root}, 1024, 8)
	if _, err := manager.Init(InitRequest{Path: target, Size: 1, Overwrite: true}); err == nil {
		t.Fatal("expected symlink rejection")
	}
}
