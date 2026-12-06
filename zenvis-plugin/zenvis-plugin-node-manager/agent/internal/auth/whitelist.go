package auth

import (
	"net"
	"net/http"
	"net/netip"
	"strings"
)

type Whitelist struct {
	allowed        []netip.Prefix
	trustProxy     bool
	trustedProxies []netip.Prefix
}

func NewWhitelist(allowed, trustedProxies []netip.Prefix, trustProxy bool) *Whitelist {
	return &Whitelist{allowed: allowed, trustedProxies: trustedProxies, trustProxy: trustProxy}
}

func (w *Whitelist) Allows(addr netip.Addr) bool {
	addr = addr.Unmap()
	for _, prefix := range w.allowed {
		if prefix.Contains(addr) {
			return true
		}
	}
	return false
}

func (w *Whitelist) ClientAddr(r *http.Request) (netip.Addr, bool) {
	remote, ok := parseRemote(r.RemoteAddr)
	if !ok {
		return netip.Addr{}, false
	}
	remote = remote.Unmap()
	if !w.trustProxy || !contains(w.trustedProxies, remote) {
		return remote, true
	}
	values := r.Header.Values("X-Forwarded-For")
	if len(values) == 0 {
		return remote, true
	}
	var chain []string
	for _, value := range values {
		chain = append(chain, strings.Split(value, ",")...)
	}
	for i := len(chain) - 1; i >= 0; i-- {
		candidate, err := netip.ParseAddr(strings.TrimSpace(chain[i]))
		if err != nil {
			continue
		}
		candidate = candidate.Unmap()
		if contains(w.trustedProxies, candidate) {
			continue
		}
		return candidate, true
	}
	return remote, true
}

func (w *Whitelist) Allow(r *http.Request) bool {
	addr, ok := w.ClientAddr(r)
	return ok && w.Allows(addr)
}

func parseRemote(value string) (netip.Addr, bool) {
	host, _, err := net.SplitHostPort(value)
	if err != nil {
		host = value
	}
	addr, err := netip.ParseAddr(strings.Trim(host, "[]"))
	if err != nil {
		return netip.Addr{}, false
	}
	return addr.Unmap(), true
}

func contains(prefixes []netip.Prefix, addr netip.Addr) bool {
	for _, prefix := range prefixes {
		if prefix.Contains(addr) {
			return true
		}
	}
	return false
}
