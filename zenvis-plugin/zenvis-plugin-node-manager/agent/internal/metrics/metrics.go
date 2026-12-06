package metrics

import (
	"context"
	"runtime"
	"sync"
	"time"

	"github.com/shirou/gopsutil/cpu"
	"github.com/shirou/gopsutil/disk"
	"github.com/shirou/gopsutil/host"
	"github.com/shirou/gopsutil/load"
	"github.com/shirou/gopsutil/mem"
	"github.com/shirou/gopsutil/net"
	"github.com/shirou/gopsutil/process"

	"github.com/coolxer/znm-agent/internal/version"
)

type Snapshot struct {
	AgentVersion    string  `json:"agent_version"`
	Hostname        string  `json:"hostname"`
	OS              string  `json:"os"`
	Platform        string  `json:"platform"`
	PlatformVersion string  `json:"platform_version"`
	Arch            string  `json:"arch"`
	KernelVersion   string  `json:"kernel_version"`
	BootTime        int64   `json:"boot_time"`
	UptimeSeconds   uint64  `json:"uptime_seconds"`
	CPUPercent      float64 `json:"cpu_percent"`
	CPUCores        int     `json:"cpu_cores"`
	MemoryTotal     uint64  `json:"memory_total_bytes"`
	MemoryUsed      uint64  `json:"memory_used_bytes"`
	MemoryPercent   float64 `json:"memory_percent"`
	DiskTotal       uint64  `json:"disk_total_bytes"`
	DiskUsed        uint64  `json:"disk_used_bytes"`
	DiskPercent     float64 `json:"disk_percent"`
	Load1           float64 `json:"load1"`
	Load5           float64 `json:"load5"`
	Load15          float64 `json:"load15"`
	NetRxBytes      uint64  `json:"net_rx_bytes"`
	NetTxBytes      uint64  `json:"net_tx_bytes"`
	NetRxRate       uint64  `json:"net_rx_rate"`
	NetTxRate       uint64  `json:"net_tx_rate"`
	ProcessCount    int     `json:"process_count"`
	CollectedAt     int64   `json:"collected_at"`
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
		CollectedAt:  now.UnixMilli(),
	}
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
	if counters, err := net.IOCounters(false); err == nil && len(counters) > 0 {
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
