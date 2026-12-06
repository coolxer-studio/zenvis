package auth

import (
	"crypto/ed25519"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"net/http"
	"strconv"
	"strings"
	"testing"
	"time"
)

func TestVerifierAcceptsValidSignature(t *testing.T) {
	pub, priv, _ := ed25519.GenerateKey(rand.Reader)
	keyID := "test"
	v := NewVerifier(map[string]ed25519.PublicKey{keyID: pub}, "node-1")
	body := []byte(`{"ok":true}`)
	req := signedRequest(t, priv, keyID, "node-1", body, time.Now().Unix(), "nonce-12345678")
	if err := v.Verify(req, body); err != nil {
		t.Fatalf("verify: %v", err)
	}
}

func TestVerifierRejectsReplay(t *testing.T) {
	pub, priv, _ := ed25519.GenerateKey(rand.Reader)
	keyID := "test"
	v := NewVerifier(map[string]ed25519.PublicKey{keyID: pub}, "node-1")
	body := []byte(`{}`)
	req := signedRequest(t, priv, keyID, "node-1", body, time.Now().Unix(), "nonce-12345678")
	if err := v.Verify(req, body); err != nil {
		t.Fatal(err)
	}
	req2 := signedRequest(t, priv, keyID, "node-1", body, time.Now().Unix(), "nonce-12345678")
	if err := v.Verify(req2, body); err == nil {
		t.Fatal("expected replay rejection")
	}
}

func TestVerifierRejectsWrongNodeAndStaleTime(t *testing.T) {
	pub, priv, _ := ed25519.GenerateKey(rand.Reader)
	keyID := "test"
	v := NewVerifier(map[string]ed25519.PublicKey{keyID: pub}, "node-1")
	body := []byte(`{}`)
	req := signedRequest(t, priv, keyID, "node-2", body, time.Now().Unix(), "nonce-12345678")
	if err := v.Verify(req, body); err == nil {
		t.Fatal("expected node mismatch")
	}
	req = signedRequest(t, priv, keyID, "node-1", body, time.Now().Add(-time.Hour).Unix(), "nonce-87654321")
	if err := v.Verify(req, body); err == nil {
		t.Fatal("expected stale timestamp rejection")
	}
}

func signedRequest(t *testing.T, priv ed25519.PrivateKey, keyID, nodeID string, body []byte, timestamp int64, nonce string) *http.Request {
	t.Helper()
	req, _ := http.NewRequest(http.MethodPost, "/v1/jobs?x=1", strings.NewReader(string(body)))
	sum := sha256.Sum256(body)
	bodyHash := hex.EncodeToString(sum[:])
	ts := strconv.FormatInt(timestamp, 10)
	canonical := strings.Join([]string{req.Method, "/v1/jobs?x=1", ts, nonce, bodyHash, nodeID}, "\n")
	req.Header.Set(HeaderKeyID, keyID)
	req.Header.Set(HeaderNodeID, nodeID)
	req.Header.Set(HeaderTimestamp, ts)
	req.Header.Set(HeaderNonce, nonce)
	req.Header.Set(HeaderBodySHA256, bodyHash)
	req.Header.Set(HeaderSignature, base64.StdEncoding.EncodeToString(ed25519.Sign(priv, []byte(canonical))))
	return req
}
