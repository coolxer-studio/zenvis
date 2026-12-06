//go:build !windows

package main

func runAsService(_ []string) (bool, error) {
	return false, nil
}
