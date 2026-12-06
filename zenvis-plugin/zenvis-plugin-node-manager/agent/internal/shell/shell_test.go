//go:build !windows

package shell

import (
	"encoding/base64"
	"testing"
	"time"
)

func TestShellSessionEcho(t *testing.T) {
	manager := NewManager(1, time.Minute, "/bin/sh")
	defer manager.CloseAll()
	id, err := manager.Create(80, 24)
	if err != nil {
		t.Fatal(err)
	}
	if err := manager.Input(id, []byte("echo znm-shell\n")); err != nil {
		t.Fatal(err)
	}
	deadline := time.Now().Add(5 * time.Second)
	var cursor int64
	for time.Now().Before(deadline) {
		output, err := manager.Output(id, cursor, 500*time.Millisecond)
		if err != nil {
			t.Fatal(err)
		}
		data, _ := base64.StdEncoding.DecodeString(output.Data)
		cursor = output.Cursor
		if len(data) > 0 && contains(string(data), "znm-shell") {
			return
		}
	}
	t.Fatal("shell output not observed")
}

func contains(value, needle string) bool {
	for i := 0; i+len(needle) <= len(value); i++ {
		if value[i:i+len(needle)] == needle {
			return true
		}
	}
	return false
}
