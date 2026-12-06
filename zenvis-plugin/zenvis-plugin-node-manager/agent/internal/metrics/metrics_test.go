package metrics

import (
	"net/netip"
	"testing"
)

func TestSelectPrimaryAddressPrefersPhysicalIPv4(t *testing.T) {
	primary := selectPrimaryAddress([]addressCandidate{
		{address: "2001:db8::10", virtual: false, order: 0},
		{address: "172.17.0.1", ipv4: true, virtual: true, order: 1},
		{address: "10.0.0.12", ipv4: true, virtual: false, order: 2},
	})
	if primary != "10.0.0.12" {
		t.Fatalf("expected physical IPv4, got %q", primary)
	}
}

func TestSelectPrimaryAddressPrefersPhysicalBeforeVirtual(t *testing.T) {
	primary := selectPrimaryAddress([]addressCandidate{
		{address: "172.17.0.1", ipv4: true, virtual: true, order: 0},
		{address: "2001:db8::10", virtual: false, order: 1},
	})
	if primary != "2001:db8::10" {
		t.Fatalf("expected physical IPv6, got %q", primary)
	}
}

func TestSelectPrimaryAddressEmpty(t *testing.T) {
	if primary := selectPrimaryAddress(nil); primary != "" {
		t.Fatalf("expected empty primary address, got %q", primary)
	}
}

func TestVirtualInterfaceNames(t *testing.T) {
	for _, name := range []string{"docker0", "veth1234", "br-abc", "virbr0", "utun3", "vEthernet (Switch)"} {
		if !isVirtualInterface(name) {
			t.Fatalf("expected %q to be virtual", name)
		}
	}
	for _, name := range []string{"eth0", "en0", "ens5", "wlan0"} {
		if isVirtualInterface(name) {
			t.Fatalf("expected %q to be physical", name)
		}
	}
}

func TestUsableAddressFiltersLoopbackAndLinkLocal(t *testing.T) {
	for _, value := range []string{"127.0.0.1", "::1", "fe80::1", "ff02::1", "0.0.0.0", "::"} {
		if usableAddress(netip.MustParseAddr(value)) {
			t.Fatalf("expected %q to be filtered", value)
		}
	}
	for _, value := range []string{"10.0.0.12", "2001:db8::12"} {
		if !usableAddress(netip.MustParseAddr(value)) {
			t.Fatalf("expected %q to be usable", value)
		}
	}
}
