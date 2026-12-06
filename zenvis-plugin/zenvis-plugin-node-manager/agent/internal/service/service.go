package service

import (
	"errors"
	"flag"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
)

const (
	serviceName   = "znm-agent"
	displayName   = "ZenVis Node Manager Agent"
	linuxUnitPath = "/etc/systemd/system/znm-agent.service"
	macPlistPath  = "/Library/LaunchDaemons/com.coolxer.znm-agent.plist"
)

func DefaultConfigPath() string {
	switch runtime.GOOS {
	case "windows":
		programData := os.Getenv("ProgramData")
		if programData == "" {
			programData = `C:\ProgramData`
		}
		return filepath.Join(programData, "Zenvis", "znm-agent", "config.yaml")
	case "darwin":
		return "/etc/znm-agent/config.yaml"
	default:
		return "/etc/znm-agent/config.yaml"
	}
}

func Install(args []string) error {
	flags := flag.NewFlagSet("install", flag.ContinueOnError)
	configPath := flags.String("config", DefaultConfigPath(), "config file")
	binaryPath := flags.String("binary", "", "agent binary path")
	if err := flags.Parse(args); err != nil {
		return err
	}
	binary, err := resolveBinary(*binaryPath)
	if err != nil {
		return err
	}
	switch runtime.GOOS {
	case "linux":
		return installSystemd(binary, *configPath)
	case "darwin":
		return installLaunchd(binary, *configPath)
	case "windows":
		return installWindowsService(binary, *configPath)
	default:
		return fmt.Errorf("service installation is not supported on %s", runtime.GOOS)
	}
}

func Uninstall(args []string) error {
	if err := expectNoArgs("uninstall", args); err != nil {
		return err
	}
	switch runtime.GOOS {
	case "linux":
		_ = run("systemctl", "stop", serviceName)
		_ = run("systemctl", "disable", serviceName)
		if err := os.Remove(linuxUnitPath); err != nil && !errors.Is(err, os.ErrNotExist) {
			return err
		}
		return run("systemctl", "daemon-reload")
	case "darwin":
		_ = run("launchctl", "bootout", "system", macPlistPath)
		if err := os.Remove(macPlistPath); err != nil && !errors.Is(err, os.ErrNotExist) {
			return err
		}
		return nil
	case "windows":
		_ = run("sc.exe", "stop", serviceName)
		return run("sc.exe", "delete", serviceName)
	default:
		return fmt.Errorf("service removal is not supported on %s", runtime.GOOS)
	}
}

func Start(args []string) error {
	if err := expectNoArgs("start", args); err != nil {
		return err
	}
	switch runtime.GOOS {
	case "linux":
		return run("systemctl", "start", serviceName)
	case "darwin":
		if err := run("launchctl", "kickstart", "-k", "system/com.coolxer.znm-agent"); err != nil {
			return run("launchctl", "load", "-w", macPlistPath)
		}
		return nil
	case "windows":
		return run("sc.exe", "start", serviceName)
	default:
		return fmt.Errorf("service start is not supported on %s", runtime.GOOS)
	}
}

func Stop(args []string) error {
	if err := expectNoArgs("stop", args); err != nil {
		return err
	}
	switch runtime.GOOS {
	case "linux":
		return run("systemctl", "stop", serviceName)
	case "darwin":
		return run("launchctl", "bootout", "system", macPlistPath)
	case "windows":
		return run("sc.exe", "stop", serviceName)
	default:
		return fmt.Errorf("service stop is not supported on %s", runtime.GOOS)
	}
}

func Status(args []string) error {
	if err := expectNoArgs("status", args); err != nil {
		return err
	}
	switch runtime.GOOS {
	case "linux":
		return run("systemctl", "status", "--no-pager", serviceName)
	case "darwin":
		return run("launchctl", "print", "system/com.coolxer.znm-agent")
	case "windows":
		return run("sc.exe", "query", serviceName)
	default:
		return fmt.Errorf("service status is not supported on %s", runtime.GOOS)
	}
}

func installSystemd(binary, configPath string) error {
	content := fmt.Sprintf(`[Unit]
Description=%s
Documentation=https://github.com/coolxer/znm-agent
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
ExecStart=%s run --config %s
Restart=on-failure
RestartSec=5
LimitNOFILE=65535

[Install]
WantedBy=multi-user.target
`, displayName, systemdQuote(binary), systemdQuote(configPath))
	if err := os.WriteFile(linuxUnitPath, []byte(content), 0o644); err != nil {
		return fmt.Errorf("write %s (run as root): %w", linuxUnitPath, err)
	}
	if err := run("systemctl", "daemon-reload"); err != nil {
		return err
	}
	if err := run("systemctl", "enable", serviceName); err != nil {
		return err
	}
	fmt.Printf("installed %s\n", linuxUnitPath)
	fmt.Printf("configure %s, then run: znm-agent start\n", configPath)
	return nil
}

func installLaunchd(binary, configPath string) error {
	content := fmt.Sprintf(`<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>com.coolxer.znm-agent</string>
  <key>ProgramArguments</key>
  <array>
    <string>%s</string>
    <string>run</string>
    <string>--config</string>
    <string>%s</string>
  </array>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>StandardOutPath</key><string>/var/log/znm-agent.log</string>
  <key>StandardErrorPath</key><string>/var/log/znm-agent.log</string>
</dict>
</plist>
`, xmlEscape(binary), xmlEscape(configPath))
	if err := os.WriteFile(macPlistPath, []byte(content), 0o644); err != nil {
		return fmt.Errorf("write %s (run with sudo): %w", macPlistPath, err)
	}
	fmt.Printf("installed %s\n", macPlistPath)
	fmt.Printf("configure %s, then run: sudo znm-agent start\n", configPath)
	return nil
}

func installWindowsService(binary, configPath string) error {
	binPath := fmt.Sprintf(`"%s" run --config "%s"`, binary, configPath)
	if err := run("sc.exe", "create", serviceName, "binPath=", binPath, "start=", "auto",
		"DisplayName=", displayName); err != nil {
		return fmt.Errorf("create service (run from an elevated prompt): %w", err)
	}
	fmt.Printf("installed Windows service %s\n", serviceName)
	fmt.Printf("configure %s, then run: znm-agent start\n", configPath)
	return nil
}

func resolveBinary(explicit string) (string, error) {
	if strings.TrimSpace(explicit) != "" {
		return filepath.Abs(explicit)
	}
	executable, err := os.Executable()
	if err != nil {
		return "", err
	}
	return filepath.Abs(executable)
}

func expectNoArgs(command string, args []string) error {
	if len(args) > 0 {
		return fmt.Errorf("%s does not accept arguments", command)
	}
	return nil
}

func run(name string, args ...string) error {
	cmd := exec.Command(name, args...)
	cmd.Stdout = os.Stdout
	cmd.Stderr = os.Stderr
	if err := cmd.Run(); err != nil {
		return fmt.Errorf("%s %s: %w", name, strings.Join(args, " "), err)
	}
	return nil
}

func systemdQuote(value string) string {
	if !strings.ContainsAny(value, " \t\"") {
		return value
	}
	return `"` + strings.ReplaceAll(value, `"`, `\"`) + `"`
}

func xmlEscape(value string) string {
	replacer := strings.NewReplacer("&", "&amp;", "<", "&lt;", ">", "&gt;", `"`, "&quot;")
	return replacer.Replace(value)
}
