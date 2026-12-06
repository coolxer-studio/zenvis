package service

import (
	"os"
	"path/filepath"
	"runtime"
	"testing"
)

func TestInstallBinaryCopiesAndReplaces(t *testing.T) {
	root := t.TempDir()
	source := filepath.Join(root, "download", "znm-agent-source")
	if err := os.MkdirAll(filepath.Dir(source), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(source, []byte("new binary"), 0o644); err != nil {
		t.Fatal(err)
	}
	installDir := filepath.Join(root, "bin")
	target := filepath.Join(installDir, binaryName())
	if err := os.MkdirAll(installDir, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(target, []byte("old binary"), 0o644); err != nil {
		t.Fatal(err)
	}

	installed, err := installBinary(source, installDir)
	if err != nil {
		t.Fatal(err)
	}
	if installed != target {
		t.Fatalf("installed path = %q, want %q", installed, target)
	}
	content, err := os.ReadFile(target)
	if err != nil {
		t.Fatal(err)
	}
	if string(content) != "new binary" {
		t.Fatalf("target content = %q", content)
	}
	if runtime.GOOS != "windows" {
		info, err := os.Stat(target)
		if err != nil {
			t.Fatal(err)
		}
		if info.Mode().Perm() != 0o755 {
			t.Fatalf("target mode = %o, want 755", info.Mode().Perm())
		}
	}
}

func TestInstallBinarySkipsSameFile(t *testing.T) {
	dir := t.TempDir()
	target := filepath.Join(dir, binaryName())
	if err := os.WriteFile(target, []byte("same binary"), 0o755); err != nil {
		t.Fatal(err)
	}
	installed, err := installBinary(target, dir)
	if err != nil {
		t.Fatal(err)
	}
	if installed != target {
		t.Fatalf("installed path = %q, want %q", installed, target)
	}
	content, err := os.ReadFile(target)
	if err != nil {
		t.Fatal(err)
	}
	if string(content) != "same binary" {
		t.Fatalf("target content = %q", content)
	}
}
