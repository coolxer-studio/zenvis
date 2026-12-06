package auth

import (
	"net/http"
	"net/netip"
	"testing"
)

func TestWhitelistAllowsOnlyConfiguredCIDR(t *testing.T) {
	w := NewWhitelist([]netip.Prefix{netip.MustParsePrefix("10.0.0.0/8")}, nil, false)
	req, _ := http.NewRequest(http.MethodGet, "/v1/health", nil)
	req.RemoteAddr = "10.1.2.3:1234"
	if !w.Allow(req) {
		t.Fatal("expected allowed address")
	}
	req.RemoteAddr = "192.168.1.10:1234"
	if w.Allow(req) {
		t.Fatal("expected denied address")
	}
}

func TestWhitelistIgnoresForwardedForByDefault(t *testing.T) {
	w := NewWhitelist([]netip.Prefix{netip.MustParsePrefix("10.0.0.0/8")}, nil, false)
	req, _ := http.NewRequest(http.MethodGet, "/v1/health", nil)
	req.RemoteAddr = "192.168.1.10:1234"
	req.Header.Set("X-Forwarded-For", "10.1.2.3")
	if w.Allow(req) {
		t.Fatal("forwarded header must not be trusted")
	}
}

func TestWhitelistUsesForwardedForFromTrustedProxy(t *testing.T) {
	w := NewWhitelist(
		[]netip.Prefix{netip.MustParsePrefix("10.0.0.0/8")},
		[]netip.Prefix{netip.MustParsePrefix("192.168.1.0/24")},
		true,
	)
	req, _ := http.NewRequest(http.MethodGet, "/v1/health", nil)
	req.RemoteAddr = "192.168.1.10:1234"
	req.Header.Set("X-Forwarded-For", "203.0.113.5, 10.1.2.3")
	if !w.Allow(req) {
		t.Fatal("expected client address from trusted proxy chain")
	}
}

func TestWhitelistIPv6AndNoLoopbackExemption(t *testing.T) {
	w := NewWhitelist([]netip.Prefix{netip.MustParsePrefix("2001:db8::/32")}, nil, false)
	req, _ := http.NewRequest(http.MethodGet, "/v1/health", nil)
	req.RemoteAddr = "[2001:db8::5]:9000"
	if !w.Allow(req) {
		t.Fatal("expected IPv6 address to be allowed")
	}
	req.RemoteAddr = "[::1]:9000"
	if w.Allow(req) {
		t.Fatal("loopback must not be implicitly allowed")
	}
	req.RemoteAddr = "127.0.0.1:9000"
	if w.Allow(req) {
		t.Fatal("IPv4 loopback must not be implicitly allowed")
	}
}

func TestWhitelistIgnoresForwardedForFromUntrustedPeer(t *testing.T) {
	w := NewWhitelist(
		[]netip.Prefix{netip.MustParsePrefix("10.0.0.0/8")},
		[]netip.Prefix{netip.MustParsePrefix("192.168.1.0/24")},
		true,
	)
	req, _ := http.NewRequest(http.MethodGet, "/v1/health", nil)
	req.RemoteAddr = "203.0.113.9:9000"
	req.Header.Set("X-Forwarded-For", "10.1.2.3")
	if w.Allow(req) {
		t.Fatal("untrusted peer must not control the client address")
	}
}
