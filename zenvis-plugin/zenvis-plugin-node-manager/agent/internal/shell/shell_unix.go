//go:build !windows

package shell

import (
	"os"
	"os/exec"
	"runtime"
)

func newShellCommand(shell string) (*exec.Cmd, error) {
	if shell == "" {
		shell = os.Getenv("SHELL")
		if shell == "" {
			shell = "/bin/sh"
		}
	}
	scriptPath, err := exec.LookPath("script")
	if err == nil {
		if runtime.GOOS == "darwin" {
			return exec.Command(scriptPath, "-q", "/dev/null", shell), nil
		}
		return exec.Command(scriptPath, "-qfc", shell, "/dev/null"), nil
	}
	return exec.Command(shell, "-i"), nil
}
