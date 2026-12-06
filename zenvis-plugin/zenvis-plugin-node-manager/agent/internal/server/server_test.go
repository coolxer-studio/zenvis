package server

import (
	"context"
	"crypto/ed25519"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
	"time"

	"github.com/coolxer/znm-agent/internal/auth"
	"github.com/coolxer/znm-agent/internal/config"
)

func TestHealthRequiresWhitelistThenSignature(t *testing.T) {
	pub, priv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	cfg := config.Default()
	cfg.AgentID = "agent-1"
	cfg.Security.AllowedSourceCIDRs = []string{"10.0.0.0/8"}
	cfg.PlatformPublicKeys = []config.PublicKey{{KeyID: "k", PublicKey: base64.StdEncoding.EncodeToString(pub)}}
	runtimeConfig, err := config.Validate(cfg)
	if err != nil {
		t.Fatal(err)
	}
	srv := New(runtimeConfig)
	defer srv.Shutdown(context.Background())
	handler := srv.routes()

	denied := httptest.NewRequest(http.MethodGet, "/v1/health", nil)
	denied.RemoteAddr = "192.0.2.9:1234"
	recorder := httptest.NewRecorder()
	handler.ServeHTTP(recorder, denied)
	if recorder.Code != http.StatusForbidden {
		t.Fatalf("expected 403 before authentication, got %d", recorder.Code)
	}

	unsigned := httptest.NewRequest(http.MethodGet, "/v1/health", nil)
	unsigned.RemoteAddr = "10.1.2.3:1234"
	recorder = httptest.NewRecorder()
	handler.ServeHTTP(recorder, unsigned)
	if recorder.Code != http.StatusUnauthorized {
		t.Fatalf("expected 401 without signature, got %d", recorder.Code)
	}

	signed := signedHealthRequest(t, priv, "agent-1", "10.1.2.3:1234")
	recorder = httptest.NewRecorder()
	handler.ServeHTTP(recorder, signed)
	if recorder.Code != http.StatusOK {
		t.Fatalf("expected 200, got %d: %s", recorder.Code, recorder.Body.String())
	}
	if !strings.Contains(recorder.Body.String(), `"protocol_version"`) {
		t.Fatalf("unexpected body: %s", recorder.Body.String())
	}
	if !strings.Contains(recorder.Body.String(), `"ip_address"`) ||
		!strings.Contains(recorder.Body.String(), `"ip_addresses"`) {
		t.Fatalf("health response is missing address fields: %s", recorder.Body.String())
	}
}

func signedHealthRequest(t *testing.T, priv ed25519.PrivateKey, nodeID, remote string) *http.Request {
	t.Helper()
	req := httptest.NewRequest(http.MethodGet, "/v1/health", nil)
	req.RemoteAddr = remote
	body := []byte{}
	sum := sha256.Sum256(body)
	bodyHash := hex.EncodeToString(sum[:])
	timestamp := strconv.FormatInt(time.Now().Unix(), 10)
	nonce := "nonce-1234567890"
	canonical := strings.Join([]string{http.MethodGet, "/v1/health", timestamp, nonce, bodyHash, nodeID}, "\n")
	req.Header.Set(auth.HeaderKeyID, "k")
	req.Header.Set(auth.HeaderNodeID, nodeID)
	req.Header.Set(auth.HeaderTimestamp, timestamp)
	req.Header.Set(auth.HeaderNonce, nonce)
	req.Header.Set(auth.HeaderBodySHA256, bodyHash)
	req.Header.Set(auth.HeaderSignature, base64.StdEncoding.EncodeToString(ed25519.Sign(priv, []byte(canonical))))
	return req
}
