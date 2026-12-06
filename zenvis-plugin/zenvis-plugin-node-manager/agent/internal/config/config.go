package config

import (
	"crypto/ed25519"
	"crypto/rand"
	"encoding/base64"
	"errors"
	"fmt"
	"net/netip"
	"os"
	"path/filepath"
	"strings"
	"time"

	"gopkg.in/yaml.v3"
)

type TLSConfig struct {
	CertFile string `yaml:"cert_file"`
	KeyFile  string `yaml:"key_file"`
}

type PublicKey struct {
	KeyID     string `yaml:"key_id"`
	PublicKey string `yaml:"public_key"`
}

type SecurityConfig struct {
	AllowedSourceCIDRs []string `yaml:"allowed_source_cidrs"`
	TrustProxyHeaders  bool     `yaml:"trust_proxy_headers"`
	TrustedProxyCIDRs  []string `yaml:"trusted_proxy_cidrs"`
	AllowedFileRoots   []string `yaml:"allowed_file_roots"`
}

type JobConfig struct {
	Shell          string `yaml:"shell"`
	Concurrency    int    `yaml:"concurrency"`
	DefaultTimeout int    `yaml:"default_timeout_seconds"`
	MaxTimeout     int    `yaml:"max_timeout_seconds"`
	MaxOutputBytes int64  `yaml:"max_output_bytes"`
}

type ShellConfig struct {
	Enabled        bool   `yaml:"enabled"`
	Shell          string `yaml:"shell"`
	MaxSessions    int    `yaml:"max_sessions"`
	IdleTimeoutSec int    `yaml:"idle_timeout_seconds"`
}

type FileConfig struct {
	MaxUploadBytes int64 `yaml:"max_upload_bytes"`
	ChunkBytes     int64 `yaml:"chunk_bytes"`
}

type Config struct {
	Listen             string         `yaml:"listen"`
	AgentID            string         `yaml:"agent_id"`
	DataDir            string         `yaml:"data_dir"`
	TLS                TLSConfig      `yaml:"tls"`
	PlatformPublicKeys []PublicKey    `yaml:"platform_public_keys"`
	Security           SecurityConfig `yaml:"security"`
	Jobs               JobConfig      `yaml:"jobs"`
	Shell              ShellConfig    `yaml:"shell"`
	Files              FileConfig     `yaml:"files"`
}

type Runtime struct {
	Config
	AllowedSources []netip.Prefix
	TrustedProxies []netip.Prefix
	PublicKeys     map[string]ed25519.PublicKey
	FileRoots      []string
}

func Default() Config {
	dataDir := "/var/lib/znm-agent"
	if os.PathSeparator == '\\' {
		dataDir = filepath.Join(os.Getenv("ProgramData"), "Zenvis", "znm-agent")
	}
	return Config{
		Listen:  "0.0.0.0:18471",
		DataDir: dataDir,
		Jobs: JobConfig{
			Concurrency:    8,
			DefaultTimeout: 300,
			MaxTimeout:     3600,
			MaxOutputBytes: 1024 * 1024,
		},
		Shell: ShellConfig{
			Enabled:        true,
			MaxSessions:    4,
			IdleTimeoutSec: 900,
		},
		Files: FileConfig{
			MaxUploadBytes: 5 * 1024 * 1024 * 1024,
			ChunkBytes:     8 * 1024 * 1024,
		},
	}
}

func Load(path string) (*Runtime, error) {
	raw, err := os.ReadFile(path)
	if err != nil {
		return nil, fmt.Errorf("read config: %w", err)
	}
	cfg := Default()
	if err := yaml.Unmarshal(raw, &cfg); err != nil {
		return nil, fmt.Errorf("parse config: %w", err)
	}
	return Validate(cfg)
}

func Validate(cfg Config) (*Runtime, error) {
	if strings.TrimSpace(cfg.Listen) == "" {
		return nil, errors.New("listen is required")
	}
	if strings.TrimSpace(cfg.AgentID) == "" {
		return nil, errors.New("agent_id is required")
	}
	if len(cfg.Security.AllowedSourceCIDRs) == 0 {
		return nil, errors.New("security.allowed_source_cidrs must contain at least one IPv4/IPv6 address or CIDR")
	}
	sources, err := parsePrefixes(cfg.Security.AllowedSourceCIDRs, "allowed_source_cidrs")
	if err != nil {
		return nil, err
	}
	proxies, err := parsePrefixes(cfg.Security.TrustedProxyCIDRs, "trusted_proxy_cidrs")
	if err != nil {
		return nil, err
	}
	if cfg.Security.TrustProxyHeaders && len(proxies) == 0 {
		return nil, errors.New("security.trusted_proxy_cidrs is required when trust_proxy_headers is enabled")
	}
	if len(cfg.PlatformPublicKeys) == 0 {
		return nil, errors.New("platform_public_keys must contain at least one key")
	}
	keys := make(map[string]ed25519.PublicKey, len(cfg.PlatformPublicKeys))
	for _, item := range cfg.PlatformPublicKeys {
		key, err := decodePublicKey(item.PublicKey)
		if err != nil {
			return nil, fmt.Errorf("platform key %q: %w", item.KeyID, err)
		}
		keyID := strings.TrimSpace(item.KeyID)
		if keyID == "" {
			keyID = KeyID(key)
		}
		keys[keyID] = key
	}
	roots := make([]string, 0, len(cfg.Security.AllowedFileRoots))
	for _, root := range cfg.Security.AllowedFileRoots {
		root = strings.TrimSpace(root)
		if root == "" {
			continue
		}
		abs, err := filepath.Abs(root)
		if err != nil {
			return nil, fmt.Errorf("allowed_file_roots %q: %w", root, err)
		}
		roots = append(roots, filepath.Clean(abs))
	}
	if cfg.Jobs.Concurrency <= 0 {
		cfg.Jobs.Concurrency = 8
	}
	if cfg.Jobs.DefaultTimeout <= 0 {
		cfg.Jobs.DefaultTimeout = 300
	}
	if cfg.Jobs.MaxTimeout < cfg.Jobs.DefaultTimeout {
		cfg.Jobs.MaxTimeout = cfg.Jobs.DefaultTimeout
	}
	if cfg.Jobs.MaxOutputBytes <= 0 {
		cfg.Jobs.MaxOutputBytes = 1024 * 1024
	}
	if cfg.Shell.MaxSessions <= 0 {
		cfg.Shell.MaxSessions = 4
	}
	if cfg.Shell.IdleTimeoutSec <= 0 {
		cfg.Shell.IdleTimeoutSec = 900
	}
	if cfg.Files.MaxUploadBytes <= 0 {
		cfg.Files.MaxUploadBytes = 5 * 1024 * 1024 * 1024
	}
	if cfg.Files.ChunkBytes <= 0 || cfg.Files.ChunkBytes > 64*1024*1024 {
		cfg.Files.ChunkBytes = 8 * 1024 * 1024
	}
	cfg.Security.AllowedSourceCIDRs = normalizeStrings(cfg.Security.AllowedSourceCIDRs)
	cfg.Security.TrustedProxyCIDRs = normalizeStrings(cfg.Security.TrustedProxyCIDRs)
	cfg.Security.AllowedFileRoots = roots
	return &Runtime{
		Config:         cfg,
		AllowedSources: sources,
		TrustedProxies: proxies,
		PublicKeys:     keys,
		FileRoots:      roots,
	}, nil
}

func Save(path string, cfg Config) error {
	raw, err := yaml.Marshal(cfg)
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return err
	}
	return os.WriteFile(path, raw, 0o600)
}

func NewAgentID() (string, error) {
	buf := make([]byte, 16)
	if _, err := rand.Read(buf); err != nil {
		return "", err
	}
	return fmt.Sprintf("%x-%x-%x-%x-%x", buf[0:4], buf[4:6], buf[6:8], buf[8:10], buf[10:16]), nil
}

func GenerateKeyPair() (seedBase64, publicKeyBase64, keyID string, err error) {
	pub, priv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		return "", "", "", err
	}
	return base64.StdEncoding.EncodeToString(priv.Seed()),
		base64.StdEncoding.EncodeToString(pub),
		KeyID(pub), nil
}

func KeyID(pub ed25519.PublicKey) string {
	return fmt.Sprintf("%x", sha256Sum(pub)[:8])
}

func ParseDurationSeconds(value int) time.Duration {
	if value <= 0 {
		return 0
	}
	return time.Duration(value) * time.Second
}

func parsePrefixes(values []string, field string) ([]netip.Prefix, error) {
	result := make([]netip.Prefix, 0, len(values))
	for _, value := range values {
		value = strings.TrimSpace(value)
		if value == "" {
			continue
		}
		if strings.Contains(value, "/") {
			prefix, err := netip.ParsePrefix(value)
			if err != nil {
				return nil, fmt.Errorf("%s contains invalid CIDR %q", field, value)
			}
			result = append(result, normalizePrefix(prefix))
			continue
		}
		addr, err := netip.ParseAddr(value)
		if err != nil {
			return nil, fmt.Errorf("%s contains invalid IP %q", field, value)
		}
		addr = addr.Unmap()
		result = append(result, netip.PrefixFrom(addr, addr.BitLen()))
	}
	return result, nil
}

func normalizePrefix(prefix netip.Prefix) netip.Prefix {
	addr := prefix.Addr()
	if addr.Is4In6() {
		bits := prefix.Bits() - 96
		if bits < 0 {
			bits = 0
		}
		return netip.PrefixFrom(addr.Unmap(), bits).Masked()
	}
	return prefix.Masked()
}

func decodePublicKey(value string) (ed25519.PublicKey, error) {
	raw, err := base64.StdEncoding.DecodeString(strings.TrimSpace(value))
	if err != nil {
		return nil, errors.New("public_key must be Base64")
	}
	if len(raw) != ed25519.PublicKeySize {
		return nil, fmt.Errorf("public_key must be %d bytes", ed25519.PublicKeySize)
	}
	return ed25519.PublicKey(raw), nil
}

func normalizeStrings(values []string) []string {
	result := make([]string, 0, len(values))
	for _, value := range values {
		value = strings.TrimSpace(value)
		if value != "" {
			result = append(result, value)
		}
	}
	return result
}
