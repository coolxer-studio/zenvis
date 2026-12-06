//go:build windows

package main

import (
	"context"
	"log"
	"time"

	"github.com/coolxer/znm-agent/internal/config"
	"golang.org/x/sys/windows/svc"
)

type windowsAgentService struct {
	configPath string
}

func runAsService(args []string) (bool, error) {
	isService, err := svc.IsWindowsService()
	if err != nil || !isService {
		return false, err
	}
	return true, svc.Run("znm-agent", &windowsAgentService{configPath: parseRunConfigPath(args)})
}

func (m *windowsAgentService) Execute(_ []string, requests <-chan svc.ChangeRequest,
	changes chan<- svc.Status) (bool, uint32) {
	const accepted = svc.AcceptStop | svc.AcceptShutdown | svc.AcceptParamChange
	changes <- svc.Status{State: svc.StartPending}
	srv, errCh, err := loadAndStart(m.configPath)
	if err != nil {
		log.Printf("service start failed: %v", err)
		return true, 1
	}
	changes <- svc.Status{State: svc.Running, Accepts: accepted}
	for {
		select {
		case runErr := <-errCh:
			changes <- svc.Status{State: svc.StopPending}
			if runErr != nil {
				log.Printf("service stopped with error: %v", runErr)
				return true, 1
			}
			return false, 0
		case request := <-requests:
			switch request.Cmd {
			case svc.Interrogate:
				changes <- request.CurrentStatus
			case svc.ParamChange:
				next, loadErr := config.Load(m.configPath)
				if loadErr != nil {
					log.Printf("configuration reload failed, keeping previous configuration: %v", loadErr)
					continue
				}
				srv.Reload(next)
				warnHighRiskWhitelist(next)
				log.Printf("configuration reloaded from service parameter change")
			case svc.Stop, svc.Shutdown:
				changes <- svc.Status{State: svc.StopPending}
				ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
				shutdownErr := srv.Shutdown(ctx)
				cancel()
				if shutdownErr != nil {
					log.Printf("service shutdown failed: %v", shutdownErr)
					return true, 1
				}
				return false, 0
			}
		}
	}
}
