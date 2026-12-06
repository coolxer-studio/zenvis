package config

import (
	"crypto/ed25519"
	"crypto/rand"
	"encoding/base64"
	"testing"
)

func TestValidateRequiresWhitelistAndPlatformKey(t *testing.T) {
	cfg := Default()
	cfg.AgentID = "agent-1"
	cfg.Security.AllowedSourceCIDRs = []string{"10.0.0.0/8"}
	if _, err := Validate(cfg); err == nil {
		t.Fatal("expected missing platform key rejection")
	}
	cfg.PlatformPublicKeys = []PublicKey{{KeyID: "k", PublicKey: testPublicKey(t)}}
	cfg.Security.AllowedSourceCIDRs = nil
	if _, err := Validate(cfg); err == nil {
		t.Fatal("expected empty whitelist rejection")
	}
}

func TestValidateNormalizesIPv4MappedPrefix(t *testing.T) {
	pub, _, _ := ed25519.GenerateKey(rand.Reader)
	cfg := Default()
	cfg.AgentID = "agent-1"
	cfg.PlatformPublicKeys = []PublicKey{{
		KeyID:     "k",
		PublicKey: base64.StdEncoding.EncodeToString(pub),
	}}
	cfg.Security.AllowedSourceCIDRs = []string{"::ffff:10.0.0.0/104"}
	cfg.Security.AllowedFileRoots = nil
	runtime, err := Validate(cfg)
	if err != nil {
		t.Fatal(err)
	}
	if len(runtime.AllowedSources) != 1 || runtime.AllowedSources[0].String() != "10.0.0.0/8" {
		t.Fatalf("unexpected normalized prefix: %v", runtime.AllowedSources)
	}
}

func testPublicKey(t *testing.T) string {
	t.Helper()
	pub, _, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	return base64.StdEncoding.EncodeToString(pub)
}
