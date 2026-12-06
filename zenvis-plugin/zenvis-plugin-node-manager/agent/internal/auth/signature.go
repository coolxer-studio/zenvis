package auth

import (
	"crypto/ed25519"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"errors"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"time"
)

const (
	HeaderKeyID      = "X-Zenvis-Key-Id"
	HeaderNodeID     = "X-Zenvis-Node-Id"
	HeaderTimestamp  = "X-Zenvis-Timestamp"
	HeaderNonce      = "X-Zenvis-Nonce"
	HeaderBodySHA256 = "X-Zenvis-Body-Sha256"
	HeaderSignature  = "X-Zenvis-Signature"
)

type Verifier struct {
	keys   map[string]ed25519.PublicKey
	nodeID string
	window time.Duration
	mu     sync.Mutex
	seen   map[string]time.Time
}

func NewVerifier(keys map[string]ed25519.PublicKey, nodeID string) *Verifier {
	return &Verifier{keys: keys, nodeID: nodeID, window: 5 * time.Minute, seen: make(map[string]time.Time)}
}

type RequestData struct {
	Body []byte
	Hash string
}

func (v *Verifier) Verify(r *http.Request, body []byte) error {
	keyID := strings.TrimSpace(r.Header.Get(HeaderKeyID))
	key, ok := v.keys[keyID]
	if !ok {
		return errors.New("unknown key")
	}
	if strings.TrimSpace(r.Header.Get(HeaderNodeID)) != v.nodeID {
		return errors.New("node id mismatch")
	}
	timestampRaw := strings.TrimSpace(r.Header.Get(HeaderTimestamp))
	timestamp, err := strconv.ParseInt(timestampRaw, 10, 64)
	if err != nil {
		return errors.New("invalid timestamp")
	}
	now := time.Now()
	requestTime := time.Unix(timestamp, 0)
	if requestTime.Before(now.Add(-v.window)) || requestTime.After(now.Add(v.window)) {
		return errors.New("timestamp outside allowed window")
	}
	nonce := strings.TrimSpace(r.Header.Get(HeaderNonce))
	if len(nonce) < 8 || len(nonce) > 128 {
		return errors.New("invalid nonce")
	}
	sum := sha256.Sum256(body)
	bodyHash := hex.EncodeToString(sum[:])
	if !strings.EqualFold(bodyHash, strings.TrimSpace(r.Header.Get(HeaderBodySHA256))) {
		return errors.New("body hash mismatch")
	}
	signatureRaw, err := base64.StdEncoding.DecodeString(strings.TrimSpace(r.Header.Get(HeaderSignature)))
	if err != nil || len(signatureRaw) != ed25519.SignatureSize {
		return errors.New("invalid signature encoding")
	}
	path := r.URL.EscapedPath()
	if r.URL.RawQuery != "" {
		path += "?" + r.URL.RawQuery
	}
	canonical := strings.Join([]string{
		r.Method,
		path,
		timestampRaw,
		nonce,
		bodyHash,
		v.nodeID,
	}, "\n")
	if !ed25519.Verify(key, []byte(canonical), signatureRaw) {
		return errors.New("signature verification failed")
	}
	if !v.acceptNonce(nonce, now) {
		return errors.New("replayed nonce")
	}
	return nil
}

func (v *Verifier) acceptNonce(nonce string, now time.Time) bool {
	v.mu.Lock()
	defer v.mu.Unlock()
	for key, seenAt := range v.seen {
		if now.Sub(seenAt) > v.window*2 {
			delete(v.seen, key)
		}
	}
	if _, exists := v.seen[nonce]; exists {
		return false
	}
	v.seen[nonce] = now
	return true
}
