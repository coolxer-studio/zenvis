package metrics

import (
	"context"
	"net"
	"net/netip"
	"runtime"
	"sort"
	"strings"
	"sync"
	"time"

	"github.com/shirou/gopsutil/cpu"
	"github.com/shirou/gopsutil/disk"
	"github.com/shirou/gopsutil/host"
	"github.com/shirou/gopsutil/load"
	"github.com/shirou/gopsutil/mem"
	gnet "github.com/shirou/gopsutil/net"
	"github.com/shirou/gopsutil/process"

	"github.com/coolxer/znm-agent/internal/version"
)

type Snapshot struct {
	AgentVersion    string   `json:"agent_version"`
	Hostname        string   `json:"hostname"`
	OS              string   `json:"os"`
	Platform        string   `json:"platform"`
	PlatformVersion string   `json:"platform_version"`
	Arch            string   `json:"arch"`
	KernelVersion   string   `json:"kernel_version"`
	BootTime        int64    `json:"boot_time"`
	UptimeSeconds   uint64   `json:"uptime_seconds"`
	IPAddress       string   `json:"ip_address"`
	IPAddresses     []string `json:"ip_addresses"`
	CPUPercent      float64  `json:"cpu_percent"`
	CPUCores        int      `json:"cpu_cores"`
	MemoryTotal     uint64   `json:"memory_total_bytes"`
	MemoryUsed      uint64   `json:"memory_used_bytes"`
	MemoryPercent   float64  `json:"memory_percent"`
	DiskTotal       uint64   `json:"disk_total_bytes"`
	DiskUsed        uint64   `json:"disk_used_bytes"`
	DiskPercent     float64  `json:"disk_percent"`
	Load1           float64  `json:"load1"`
	Load5           float64  `json:"load5"`
	Load15          float64  `json:"load15"`
	NetRxBytes      uint64   `json:"net_rx_bytes"`
	NetTxBytes      uint64   `json:"net_tx_bytes"`
	NetRxRate       uint64   `json:"net_rx_rate"`
	NetTxRate       uint64   `json:"net_tx_rate"`
	ProcessCount    int      `json:"process_count"`
	CollectedAt     int64    `json:"collected_at"`
}

type Collector struct {
	mu       sync.RWMutex
	snapshot Snapshot
	lastRX   uint64
	lastTX   uint64
	lastAt   time.Time
}

func NewCollector() *Collector {
	c := &Collector{}
	c.collect()
	return c
}

func (c *Collector) Snapshot() Snapshot {
	c.mu.RLock()
	defer c.mu.RUnlock()
	return c.snapshot
}

func (c *Collector) Run(ctx context.Context, interval time.Duration) {
	ticker := time.NewTicker(interval)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			c.collect()
		}
	}
}

func (c *Collector) collect() {
	now := time.Now()
	snapshot := Snapshot{
		AgentVersion: version.Version,
		Arch:         runtime.GOARCH,
		IPAddresses:  make([]string, 0),
		CollectedAt:  now.UnixMilli(),
	}
	snapshot.IPAddress, snapshot.IPAddresses = collectIPAddresses()
	if info, err := host.Info(); err == nil {
		snapshot.Hostname = info.Hostname
		snapshot.OS = info.OS
		snapshot.Platform = info.Platform
		snapshot.PlatformVersion = info.PlatformVersion
		snapshot.KernelVersion = info.KernelVersion
		snapshot.BootTime = int64(info.BootTime)
		snapshot.UptimeSeconds = info.Uptime
	}
	if values, err := cpu.Percent(200*time.Millisecond, false); err == nil && len(values) > 0 {
		snapshot.CPUPercent = values[0]
	}
	if count, err := cpu.Counts(true); err == nil {
		snapshot.CPUCores = count
	}
	if memory, err := mem.VirtualMemory(); err == nil {
		snapshot.MemoryTotal = memory.Total
		snapshot.MemoryUsed = memory.Used
		snapshot.MemoryPercent = memory.UsedPercent
	}
	root := "/"
	if runtime.GOOS == "windows" {
		root = "C:\\"
	}
	if usage, err := disk.Usage(root); err == nil {
		snapshot.DiskTotal = usage.Total
		snapshot.DiskUsed = usage.Used
		snapshot.DiskPercent = usage.UsedPercent
	}
	if average, err := load.Avg(); err == nil {
		snapshot.Load1 = average.Load1
		snapshot.Load5 = average.Load5
		snapshot.Load15 = average.Load15
	}
	if counters, err := gnet.IOCounters(false); err == nil && len(counters) > 0 {
		snapshot.NetRxBytes = counters[0].BytesRecv
		snapshot.NetTxBytes = counters[0].BytesSent
		if !c.lastAt.IsZero() {
			seconds := now.Sub(c.lastAt).Seconds()
			if seconds > 0 {
				if snapshot.NetRxBytes >= c.lastRX {
					snapshot.NetRxRate = uint64(float64(snapshot.NetRxBytes-c.lastRX) / seconds)
				}
				if snapshot.NetTxBytes >= c.lastTX {
					snapshot.NetTxRate = uint64(float64(snapshot.NetTxBytes-c.lastTX) / seconds)
				}
			}
		}
		c.lastRX = snapshot.NetRxBytes
		c.lastTX = snapshot.NetTxBytes
		c.lastAt = now
	}
	if pids, err := process.Pids(); err == nil {
		snapshot.ProcessCount = len(pids)
	}
	c.mu.Lock()
	c.snapshot = snapshot
	c.mu.Unlock()
}

type addressCandidate struct {
	address string
	ipv4    bool
	virtual bool
	order   int
}

func collectIPAddresses() (string, []string) {
	interfaces, err := net.Interfaces()
	if err != nil {
		return "", []string{}
	}
	candidates := make([]addressCandidate, 0)
	addresses := make([]string, 0)
	seen := make(map[string]struct{})
	for order, iface := range interfaces {
		if iface.Flags&net.FlagUp == 0 {
			continue
		}
		addrs, err := iface.Addrs()
		if err != nil {
			continue
		}
		virtual := isVirtualInterface(iface.Name)
		for _, raw := range addrs {
			prefix, err := netip.ParsePrefix(raw.String())
			if err != nil {
				continue
			}
			address := prefix.Addr().Unmap()
			if !usableAddress(address) {
				continue
			}
			text := address.String()
			if _, exists := seen[text]; exists {
				continue
			}
			seen[text] = struct{}{}
			addresses = append(addresses, text)
			candidates = append(candidates, addressCandidate{
				address: text,
				ipv4:    address.Is4(),
				virtual: virtual,
				order:   order,
			})
		}
	}
	sort.Strings(addresses)
	return selectPrimaryAddress(candidates), addresses
}

func usableAddress(address netip.Addr) bool {
	return address.IsValid() && !address.IsLoopback() && !address.IsLinkLocalUnicast() &&
		!address.IsMulticast() && !address.IsUnspecified()
}

func selectPrimaryAddress(candidates []addressCandidate) string {
	if len(candidates) == 0 {
		return ""
	}
	ordered := append([]addressCandidate(nil), candidates...)
	sort.SliceStable(ordered, func(i, j int) bool {
		if ordered[i].virtual != ordered[j].virtual {
			return !ordered[i].virtual
		}
		if ordered[i].ipv4 != ordered[j].ipv4 {
			return ordered[i].ipv4
		}
		return ordered[i].order < ordered[j].order
	})
	return ordered[0].address
}

func isVirtualInterface(name string) bool {
	lower := strings.ToLower(name)
	prefixes := []string{
		"docker", "veth", "br-", "virbr", "vmnet", "vbox", "vethernet", "hyper-v",
		"utun", "tun", "tap", "cni", "flannel", "cali", "kube", "tailscale", "zt",
	}
	for _, prefix := range prefixes {
		if strings.HasPrefix(lower, prefix) {
			return true
		}
	}
	return false
}
