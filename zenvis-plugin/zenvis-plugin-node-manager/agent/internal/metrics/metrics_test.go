package metrics

import "testing"

func TestSnapshotHasAgentVersion(t *testing.T) {
	snapshot := NewCollector().Snapshot()
	if snapshot.AgentVersion == "" {
		t.Fatal("agent version is empty")
	}
	if snapshot.CollectedAt == 0 {
		t.Fatal("collected_at is empty")
	}
}
