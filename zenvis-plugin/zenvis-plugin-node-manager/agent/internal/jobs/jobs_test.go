//go:build !windows

package jobs

import (
	"strings"
	"testing"
	"time"
)

func TestCommandJob(t *testing.T) {
	manager := NewManager(1, 1024, 5*time.Second, 5*time.Second, "/bin/sh")
	defer manager.Close()
	id, err := manager.Create(Request{Kind: "command", Command: "echo hello"})
	if err != nil {
		t.Fatal(err)
	}
	job := waitJob(t, manager, id)
	if job.Status != "SUCCESS" || !strings.Contains(job.Stdout, "hello") {
		t.Fatalf("unexpected job: %+v", job)
	}
}

func TestCommandJobTimeout(t *testing.T) {
	manager := NewManager(1, 1024, 5*time.Second, 5*time.Second, "/bin/sh")
	defer manager.Close()
	id, err := manager.Create(Request{Kind: "command", Command: "sleep 3", TimeoutSeconds: 1})
	if err != nil {
		t.Fatal(err)
	}
	job := waitJob(t, manager, id)
	if job.Status != "TIMEOUT" {
		t.Fatalf("expected timeout, got %+v", job)
	}
}

func waitJob(t *testing.T, manager *Manager, id string) Job {
	t.Helper()
	deadline := time.Now().Add(8 * time.Second)
	for time.Now().Before(deadline) {
		job, ok := manager.Get(id)
		if ok && job.FinishedAt > 0 {
			return job
		}
		time.Sleep(50 * time.Millisecond)
	}
	t.Fatal("job did not finish")
	return Job{}
}
