package main

import (
	"context"
	"crypto/ed25519"
	"encoding/base64"
	"errors"
	"flag"
	"fmt"
	"log"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"runtime"
	"strings"
	"time"

	"github.com/coolxer/znm-agent/internal/config"
	"github.com/coolxer/znm-agent/internal/server"
	"github.com/coolxer/znm-agent/internal/service"
	"github.com/coolxer/znm-agent/internal/version"
)

const configTemplate = `# ZenVis node manager agent configuration.
# All /v1 endpoints are protected by the source address whitelist below and by
# Ed25519 request signatures. An empty allowed_source_cidrs list prevents the
# agent from starting on purpose.
listen: %q
agent_id: %q
data_dir: %q

platform_public_keys:
  - key_id: %q
    public_key: %q

security:
  # Source addresses that are allowed to call this agent. These are the
  # addresses the ZenVis platform presents when it connects to the agent,
  # not the agent's own address.
  allowed_source_cidrs:
%s
  trust_proxy_headers: false
  trusted_proxy_cidrs: []
  # File delivery is disabled until at least one directory is listed here.
  allowed_file_roots: []

jobs:
  shell: ""
  concurrency: 8
  default_timeout_seconds: 300
  max_timeout_seconds: 3600
  max_output_bytes: 1048576

shell:
  enabled: true
  shell: ""
  max_sessions: 4
  idle_timeout_seconds: 900

files:
  max_upload_bytes: 5368709120
  chunk_bytes: 8388608

tls:
  cert_file: ""
  key_file: ""
`

func main() {
	log.SetFlags(log.LstdFlags | log.LUTC)
	if len(os.Args) < 2 {
		usage()
		os.Exit(2)
	}
	command := os.Args[1]
	args := os.Args[2:]
	var err error
	switch command {
	case "run":
		handled, serviceErr := runAsService(args)
		if handled {
			err = serviceErr
		} else {
			err = runCommand(args)
		}
	case "init":
		err = initCommand(args)
	case "keygen":
		err = keygenCommand(args)
	case "install":
		err = service.Install(args)
	case "uninstall":
		err = service.Uninstall(args)
	case "start":
		err = service.Start(args)
	case "stop":
		err = service.Stop(args)
	case "status":
		err = service.Status(args)
	case "version", "--version", "-v":
		fmt.Printf("znm-agent %s protocol=%s %s/%s\n", version.Version, version.ProtocolVersion, osName(), osArch())
	case "help", "--help", "-h":
		usage()
	default:
		usage()
		os.Exit(2)
	}
	if err != nil {
		log.Printf("error: %v", err)
		os.Exit(1)
	}
}

func runCommand(args []string) error {
	flags := flag.NewFlagSet("run", flag.ContinueOnError)
	configPath := flags.String("config", service.DefaultConfigPath(), "config file")
	if err := flags.Parse(args); err != nil {
		return err
	}
	srv, errCh, err := loadAndStart(*configPath)
	if err != nil {
		return err
	}
	signals := make(chan os.Signal, 2)
	signal.Notify(signals, terminationSignals()...)
	for {
		select {
		case err := <-errCh:
			if errors.Is(err, http.ErrServerClosed) {
				return nil
			}
			return err
		case sig := <-signals:
			if isReloadSignal(sig) {
				next, loadErr := config.Load(*configPath)
				if loadErr != nil {
					log.Printf("configuration reload failed, keeping previous configuration: %v", loadErr)
					continue
				}
				srv.Reload(next)
				warnHighRiskWhitelist(next)
				log.Printf("configuration reloaded: whitelist, keys and agent identity updated; listener and limit changes require restart")
				continue
			}
			log.Printf("shutting down on %s", sig)
			ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
			defer cancel()
			return srv.Shutdown(ctx)
		}
	}
}

func loadAndStart(configPath string) (*server.Server, <-chan error, error) {
	cfg, err := config.Load(configPath)
	if err != nil {
		return nil, nil, err
	}
	warnHighRiskWhitelist(cfg)
	srv := server.New(cfg)
	errCh := make(chan error, 1)
	go func() {
		log.Printf("znm-agent %s listening on %s as %s", version.Version, cfg.Listen, cfg.AgentID)
		errCh <- srv.ListenAndServe()
	}()
	return srv, errCh, nil
}

func parseRunConfigPath(args []string) string {
	flags := flag.NewFlagSet("run", flag.ContinueOnError)
	configPath := flags.String("config", service.DefaultConfigPath(), "config file")
	_ = flags.Parse(args)
	return *configPath
}

func initCommand(args []string) error {
	flags := flag.NewFlagSet("init", flag.ContinueOnError)
	configPath := flags.String("config", service.DefaultConfigPath(), "config file")
	listen := flags.String("listen", "0.0.0.0:18471", "listen address")
	agentID := flags.String("agent-id", "", "agent id (generated when empty)")
	publicKey := flags.String("platform-public-key", "", "platform Ed25519 public key (Base64)")
	dataDir := flags.String("data-dir", "", "data directory")
	allow := flags.String("allow", "", "comma separated source IP/CIDR whitelist")
	force := flags.Bool("force", false, "overwrite an existing config")
	if err := flags.Parse(args); err != nil {
		return err
	}
	if _, err := os.Stat(*configPath); err == nil && !*force {
		return fmt.Errorf("%s already exists; use --force to overwrite", *configPath)
	}
	if strings.TrimSpace(*agentID) == "" {
		generated, err := config.NewAgentID()
		if err != nil {
			return err
		}
		*agentID = generated
	}
	if strings.TrimSpace(*dataDir) == "" {
		*dataDir = filepath.Join(filepath.Dir(*configPath), "data")
	}
	keyID := ""
	allowed := "    # - 203.0.113.10/32\n    # - 2001:db8::/64"
	if strings.TrimSpace(*allow) != "" {
		lines := make([]string, 0)
		for _, value := range strings.Split(*allow, ",") {
			value = strings.TrimSpace(value)
			if value != "" {
				lines = append(lines, "    - "+value)
			}
		}
		allowed = strings.Join(lines, "\n")
	}
	if strings.TrimSpace(*publicKey) == "" {
		*publicKey = ""
	} else {
		raw, err := base64.StdEncoding.DecodeString(strings.TrimSpace(*publicKey))
		if err != nil || len(raw) != 32 {
			return errors.New("--platform-public-key must be a Base64 encoded 32-byte Ed25519 public key")
		}
		keyID = config.KeyID(ed25519.PublicKey(raw))
	}
	content := fmt.Sprintf(configTemplate, *listen, *agentID, *dataDir, keyID, *publicKey, allowed)
	if err := os.MkdirAll(filepath.Dir(*configPath), 0o700); err != nil {
		return err
	}
	if err := os.WriteFile(*configPath, []byte(content), 0o600); err != nil {
		return err
	}
	fmt.Printf("created %s\n", *configPath)
	if *publicKey == "" {
		fmt.Println("warning: platform_public_keys is empty. Run 'znm-agent keygen' on a trusted workstation, then set public_key before starting the agent.")
	}
	if strings.TrimSpace(*allow) == "" {
		fmt.Println("warning: security.allowed_source_cidrs is empty. The agent will refuse to start until the platform egress IP/CIDR is configured.")
	}
	return nil
}

func keygenCommand(args []string) error {
	flags := flag.NewFlagSet("keygen", flag.ContinueOnError)
	out := flags.String("out", "", "write the private key seed to this file (mode 0600)")
	if err := flags.Parse(args); err != nil {
		return err
	}
	seedBase64, publicKeyBase64, keyID, err := config.GenerateKeyPair()
	if err != nil {
		return err
	}
	fmt.Println("=== platform signing key (store privately, shown only once) ===")
	fmt.Printf("ZENVIS_NODE_MANAGER_SIGNING_KEY=%s\n", seedBase64)
	fmt.Println()
	fmt.Println("=== agent public key (safe to distribute) ===")
	fmt.Printf("key_id: %s\n", keyID)
	fmt.Printf("public_key: %s\n", publicKeyBase64)
	if *out != "" {
		if err := os.MkdirAll(filepath.Dir(*out), 0o700); err != nil {
			return err
		}
		if err := os.WriteFile(*out, []byte(seedBase64+"\n"), 0o600); err != nil {
			return err
		}
		fmt.Printf("private key seed written to %s\n", *out)
	}
	return nil
}

func warnHighRiskWhitelist(cfg *config.Runtime) {
	for _, value := range cfg.Security.AllowedSourceCIDRs {
		value = strings.TrimSpace(value)
		if value == "0.0.0.0/0" || value == "::/0" {
			log.Printf("WARNING: allowed_source_cidrs contains %s; every network source can reach this agent. Use a narrow platform egress CIDR in production.", value)
		}
	}
	if len(cfg.FileRoots) == 0 {
		log.Printf("file delivery disabled: security.allowed_file_roots is empty")
	}
}

func usage() {
	fmt.Println(`znm-agent - ZenVis node manager agent

Usage:
  znm-agent run       [--config PATH]
  znm-agent init      [--config PATH] [--listen ADDR] [--agent-id ID]
                      [--platform-public-key BASE64] [--allow CIDR,...]
  znm-agent keygen    [--out FILE]
  znm-agent install   [--config PATH] [--binary PATH] [--install-dir DIR]
  znm-agent uninstall
  znm-agent start|stop|status
  znm-agent version`)
}

func osName() string {
	return runtime.GOOS
}

func osArch() string {
	return runtime.GOARCH
}
