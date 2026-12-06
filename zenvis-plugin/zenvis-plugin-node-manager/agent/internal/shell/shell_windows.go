//go:build windows

package shell

import (
	"os"
	"os/exec"
)

func newShellCommand(shell string) (*exec.Cmd, error) {
	if shell == "" {
		shell = "powershell.exe"
	}
	if shell == "cmd" || shell == "cmd.exe" {
		return exec.Command("cmd.exe"), nil
	}
	if _, err := exec.LookPath(shell); err != nil {
		return exec.Command("cmd.exe"), nil
	}
	return exec.Command(shell, "-NoLogo", "-NoProfile"), nil
}

var _ = os.ErrNotExist
