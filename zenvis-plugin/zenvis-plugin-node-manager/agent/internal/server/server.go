package server

import (
	"context"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"runtime"
	"strconv"
	"time"

	"github.com/coolxer/znm-agent/internal/auth"
	"github.com/coolxer/znm-agent/internal/config"
	"github.com/coolxer/znm-agent/internal/files"
	"github.com/coolxer/znm-agent/internal/jobs"
	"github.com/coolxer/znm-agent/internal/metrics"
	"github.com/coolxer/znm-agent/internal/shell"
	"github.com/coolxer/znm-agent/internal/version"
)

type Server struct {
	cfg       *config.Runtime
	http      *http.Server
	whitelist *auth.Whitelist
	verifier  *auth.Verifier
	metrics   *metrics.Collector
	jobs      *jobs.Manager
	files     *files.Manager
	shells    *shell.Manager
}

type envelope struct {
	Status int         `json:"status"`
	Msg    string      `json:"msg"`
	Data   interface{} `json:"data,omitempty"`
}

type bodyContextKey struct{}

func New(cfg *config.Runtime) *Server {
	collector := metrics.NewCollector()
	manager := &Server{
		cfg:       cfg,
		whitelist: auth.NewWhitelist(cfg.AllowedSources, cfg.TrustedProxies, cfg.Security.TrustProxyHeaders),
		verifier:  auth.NewVerifier(cfg.PublicKeys, cfg.AgentID),
		metrics:   collector,
		jobs: jobs.NewManager(
			cfg.Jobs.Concurrency,
			cfg.Jobs.MaxOutputBytes,
			config.ParseDurationSeconds(cfg.Jobs.DefaultTimeout),
			config.ParseDurationSeconds(cfg.Jobs.MaxTimeout),
			cfg.Jobs.Shell,
		),
		files:  files.NewManager(cfg.FileRoots, cfg.Files.MaxUploadBytes, cfg.Files.ChunkBytes),
		shells: shell.NewManager(cfg.Shell.MaxSessions, config.ParseDurationSeconds(cfg.Shell.IdleTimeoutSec), cfg.Shell.Shell),
	}
	go collector.Run(context.Background(), 15*time.Second)
	manager.http = &http.Server{
		Addr:              cfg.Listen,
		Handler:           manager.routes(),
		ReadHeaderTimeout: 10 * time.Second,
		IdleTimeout:       120 * time.Second,
		MaxHeaderBytes:    1 << 20,
	}
	return manager
}

func (s *Server) ListenAndServe() error {
	if s.cfg.TLS.CertFile != "" && s.cfg.TLS.KeyFile != "" {
		return s.http.ListenAndServeTLS(s.cfg.TLS.CertFile, s.cfg.TLS.KeyFile)
	}
	return s.http.ListenAndServe()
}

func (s *Server) Shutdown(ctx context.Context) error {
	s.shells.CloseAll()
	s.jobs.Close()
	return s.http.Shutdown(ctx)
}

// Reload applies configuration that can change without restarting in-flight
// jobs or terminal sessions. Listener, TLS, job and shell limits still require
// a service restart.
func (s *Server) Reload(cfg *config.Runtime) {
	s.cfg = cfg
	s.whitelist = auth.NewWhitelist(cfg.AllowedSources, cfg.TrustedProxies, cfg.Security.TrustProxyHeaders)
	s.verifier = auth.NewVerifier(cfg.PublicKeys, cfg.AgentID)
}

func (s *Server) routes() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /v1/health", s.handleHealth)
	mux.HandleFunc("GET /v1/metrics", s.handleMetrics)
	mux.HandleFunc("POST /v1/jobs", s.handleCreateJob)
	mux.HandleFunc("GET /v1/jobs/{id}", s.handleGetJob)
	mux.HandleFunc("POST /v1/jobs/{id}/cancel", s.handleCancelJob)
	mux.HandleFunc("POST /v1/files/uploads", s.handleFileInit)
	mux.HandleFunc("POST /v1/files/uploads/{id}/chunks", s.handleFileChunk)
	mux.HandleFunc("POST /v1/files/uploads/{id}/complete", s.handleFileComplete)
	mux.HandleFunc("GET /v1/files/uploads/{id}", s.handleFileStatus)
	mux.HandleFunc("POST /v1/shell/sessions", s.handleShellCreate)
	mux.HandleFunc("POST /v1/shell/sessions/{id}/input", s.handleShellInput)
	mux.HandleFunc("GET /v1/shell/sessions/{id}/output", s.handleShellOutput)
	mux.HandleFunc("POST /v1/shell/sessions/{id}/resize", s.handleShellResize)
	mux.HandleFunc("POST /v1/shell/sessions/{id}/close", s.handleShellClose)
	return s.security(mux)
}

func (s *Server) security(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Content-Type-Options", "nosniff")
		if !s.whitelist.Allow(r) {
			addr, _ := s.whitelist.ClientAddr(r)
			log.Printf("source address denied: %s %s %s", addr, r.Method, r.URL.Path)
			writeEnvelope(w, http.StatusForbidden, 403, "source address not allowed", nil)
			return
		}
		limit := s.cfg.Files.ChunkBytes
		if limit < 2*1024*1024 {
			limit = 2 * 1024 * 1024
		}
		r.Body = http.MaxBytesReader(w, r.Body, limit+1024*1024)
		body, err := io.ReadAll(r.Body)
		if err != nil {
			writeEnvelope(w, http.StatusRequestEntityTooLarge, 413, "request body is too large", nil)
			return
		}
		if err := s.verifier.Verify(r, body); err != nil {
			writeEnvelope(w, http.StatusUnauthorized, 401, "authentication failed", nil)
			return
		}
		ctx := context.WithValue(r.Context(), bodyContextKey{}, body)
		next.ServeHTTP(w, r.WithContext(ctx))
	})
}

func (s *Server) handleHealth(w http.ResponseWriter, r *http.Request) {
	snapshot := s.metrics.Snapshot()
	data := map[string]interface{}{
		"protocol_version": version.ProtocolVersion,
		"agent_id":         s.cfg.AgentID,
		"agent_version":    version.Version,
		"hostname":         snapshot.Hostname,
		"os":               runtime.GOOS,
		"arch":             runtime.GOARCH,
		"uptime_seconds":   snapshot.UptimeSeconds,
		"ip_address":       snapshot.IPAddress,
		"ip_addresses":     snapshot.IPAddresses,
		"server_time":      time.Now().UTC().Format(time.RFC3339),
	}
	writeEnvelope(w, http.StatusOK, 0, "", data)
}

func (s *Server) handleMetrics(w http.ResponseWriter, r *http.Request) {
	writeEnvelope(w, http.StatusOK, 0, "", s.metrics.Snapshot())
}

func (s *Server) handleCreateJob(w http.ResponseWriter, r *http.Request) {
	var request jobs.Request
	if err := json.Unmarshal(requestBody(r), &request); err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, "invalid JSON request", nil)
		return
	}
	id, err := s.jobs.Create(request)
	if err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, err.Error(), nil)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", map[string]string{"job_id": id})
}

func (s *Server) handleGetJob(w http.ResponseWriter, r *http.Request) {
	job, ok := s.jobs.Get(r.PathValue("id"))
	if !ok {
		writeEnvelope(w, http.StatusNotFound, 404, "job not found", nil)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", job)
}

func (s *Server) handleCancelJob(w http.ResponseWriter, r *http.Request) {
	if !s.jobs.Cancel(r.PathValue("id")) {
		writeEnvelope(w, http.StatusNotFound, 404, "job not found", nil)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", map[string]bool{"canceled": true})
}

func (s *Server) handleFileInit(w http.ResponseWriter, r *http.Request) {
	var request files.InitRequest
	if err := json.Unmarshal(requestBody(r), &request); err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, "invalid JSON request", nil)
		return
	}
	status, err := s.files.Init(request)
	if err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, err.Error(), nil)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", status)
}

func (s *Server) handleFileChunk(w http.ResponseWriter, r *http.Request) {
	offset, err := strconv.ParseInt(r.URL.Query().Get("offset"), 10, 64)
	if err != nil || offset < 0 {
		writeEnvelope(w, http.StatusBadRequest, 400, "invalid offset", nil)
		return
	}
	status, err := s.files.Write(r.PathValue("id"), offset, requestBody(r),
		r.Header.Get("X-Zenvis-Chunk-Sha256"))
	if err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, err.Error(), status)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", status)
}

func (s *Server) handleFileComplete(w http.ResponseWriter, r *http.Request) {
	status, err := s.files.Complete(r.PathValue("id"))
	if err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, err.Error(), status)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", status)
}

func (s *Server) handleFileStatus(w http.ResponseWriter, r *http.Request) {
	status, err := s.files.Status(r.PathValue("id"))
	if err != nil {
		writeEnvelope(w, http.StatusNotFound, 404, err.Error(), nil)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", status)
}

func (s *Server) handleShellCreate(w http.ResponseWriter, r *http.Request) {
	if !s.cfg.Shell.Enabled {
		writeEnvelope(w, http.StatusForbidden, 403, "shell is disabled", nil)
		return
	}
	var request struct {
		Cols int `json:"cols"`
		Rows int `json:"rows"`
	}
	if err := json.Unmarshal(requestBody(r), &request); err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, "invalid JSON request", nil)
		return
	}
	id, err := s.shells.Create(request.Cols, request.Rows)
	if err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, err.Error(), nil)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", map[string]string{"session_id": id})
}

func (s *Server) handleShellInput(w http.ResponseWriter, r *http.Request) {
	var request struct {
		Data string `json:"data_base64"`
	}
	if err := json.Unmarshal(requestBody(r), &request); err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, "invalid JSON request", nil)
		return
	}
	data, err := base64.StdEncoding.DecodeString(request.Data)
	if err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, "data_base64 is invalid", nil)
		return
	}
	if err := s.shells.Input(r.PathValue("id"), data); err != nil {
		writeEnvelope(w, http.StatusNotFound, 404, err.Error(), nil)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", map[string]bool{"accepted": true})
}

func (s *Server) handleShellOutput(w http.ResponseWriter, r *http.Request) {
	cursor, _ := strconv.ParseInt(r.URL.Query().Get("cursor"), 10, 64)
	waitMS, _ := strconv.Atoi(r.URL.Query().Get("wait_ms"))
	if waitMS <= 0 || waitMS > 30000 {
		waitMS = 20000
	}
	output, err := s.shells.Output(r.PathValue("id"), cursor, time.Duration(waitMS)*time.Millisecond)
	if err != nil {
		writeEnvelope(w, http.StatusNotFound, 404, err.Error(), nil)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", output)
}

func (s *Server) handleShellResize(w http.ResponseWriter, r *http.Request) {
	var request struct {
		Cols int `json:"cols"`
		Rows int `json:"rows"`
	}
	if err := json.Unmarshal(requestBody(r), &request); err != nil {
		writeEnvelope(w, http.StatusBadRequest, 400, "invalid JSON request", nil)
		return
	}
	if err := s.shells.Resize(r.PathValue("id"), request.Cols, request.Rows); err != nil {
		writeEnvelope(w, http.StatusNotFound, 404, err.Error(), nil)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", map[string]bool{"resized": true})
}

func (s *Server) handleShellClose(w http.ResponseWriter, r *http.Request) {
	if err := s.shells.Close(r.PathValue("id")); err != nil {
		writeEnvelope(w, http.StatusNotFound, 404, err.Error(), nil)
		return
	}
	writeEnvelope(w, http.StatusOK, 0, "", map[string]bool{"closed": true})
}

func requestBody(r *http.Request) []byte {
	if value, ok := r.Context().Value(bodyContextKey{}).([]byte); ok {
		return value
	}
	return nil
}

func writeEnvelope(w http.ResponseWriter, httpStatus, status int, msg string, data interface{}) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(httpStatus)
	_ = json.NewEncoder(w).Encode(envelope{Status: status, Msg: msg, Data: data})
}

func (s *Server) String() string {
	return fmt.Sprintf("znm-agent(%s)", s.cfg.AgentID)
}
