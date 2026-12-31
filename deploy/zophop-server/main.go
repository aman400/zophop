package main

import (
	"bufio"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"

	"github.com/google/uuid"
	"golang.org/x/crypto/bcrypt"
)

const (
	defaultMaxSingleUploadBytes = 16 * 1024 * 1024 // 16 MiB
	defaultMaxChunkBytes        = 4 * 1024 * 1024  // 4 MiB
	defaultMaxTotalChunks       = 0                // 0 = unlimited (bounded by disk space)
	defaultMinFreeBytes         = 0                // 0 = disabled
	defaultTTLDays              = 7
)

type blobConfig struct {
	DataDir                string
	Port                   string
	AllowUnauthenticated   bool
	MaxSingleUploadBytes   int64
	MaxChunkBytes          int64
	MaxTotalChunks         int
	MinFreeBytes           int64
	TTLDays                int
	BlobEnabled            bool
	BlobStorageBackend     string
	BackupEnabled          bool
	BackupStorageBackend   string
	BackupRPID            string
	BackupMetaDBPath      string
	BackupMasterKey       string
	DefaultUserQuotaBytes int64
	AdminEmail            string
	AdminPassword         string
	AdminPasswordHash     string
	S3Endpoint            string
	S3PublicEndpoint      string
	S3Region              string
	S3Bucket              string
	S3AccessKey           string
	S3SecretKey           string
	S3ForcePathStyle      bool
	SMTPHost              string
	SMTPPort              string
	SMTPUser              string
	SMTPPass              string
	SMTPFrom              string
	RelayEnabled          bool
	Relay                 RelayConfig
}

type uploadResponse struct {
	BlobID string `json:"blob_id"`
	Size   int64  `json:"size"`
}

type statusResponse struct {
	BlobID          string `json:"blob_id"`
	CompletedChunks []int  `json:"completed_chunks"`
	TotalChunks     int    `json:"total_chunks"`
	IsComplete      bool   `json:"is_complete"`
}

func loadConfig() blobConfig {
	dataDir := strings.TrimSpace(os.Getenv("BLOB_DATA_DIR"))
	if dataDir == "" {
		dataDir = "/data"
	}
	port := strings.TrimSpace(os.Getenv("PORT"))
	if port == "" {
		if listenAddr := strings.TrimSpace(os.Getenv("RELAY_LISTEN_ADDR")); listenAddr != "" {
			if _, p, err := net.SplitHostPort(listenAddr); err == nil && p != "" {
				port = p
			} else if p := strings.TrimPrefix(listenAddr, ":"); p != "" {
				port = p
			}
		}
	}
	if port == "" {
		port = "8081"
	}
	s3Bucket := strings.TrimSpace(os.Getenv("S3_BUCKET"))
	s3Endpoint := strings.TrimSpace(os.Getenv("S3_ENDPOINT"))
	backend := strings.TrimSpace(strings.ToLower(os.Getenv("BACKUP_STORAGE_BACKEND")))
	if backend == "" {
		if s3Bucket != "" {
			backend = "s3"
		} else {
			backend = "local"
		}
	}
	blobBackend := resolveBlobStorageBackend(os.Getenv("BLOB_STORAGE_BACKEND"), s3Bucket, s3Endpoint)
	rpID := strings.TrimSpace(os.Getenv("BACKUP_RP_ID"))
	if rpID == "" {
		rpID = strings.TrimSpace(os.Getenv("ZOPHOP_DOMAIN"))
	}
	if rpID == "" {
		rpID = strings.TrimSpace(os.Getenv("BLOB_DOMAIN"))
	}
	metaDB := strings.TrimSpace(os.Getenv("BACKUP_META_DB"))
	if metaDB == "" {
		metaDB = filepath.Join(dataDir, "backup_meta.db")
	}
	relayCfg := loadRelayConfigFromEnv()
	return blobConfig{
		DataDir:               dataDir,
		Port:                  port,
		AllowUnauthenticated:  envBool("BLOB_ALLOW_UNAUTHENTICATED", false),
		MaxSingleUploadBytes:  envInt64("BLOB_MAX_SINGLE_UPLOAD_BYTES", defaultMaxSingleUploadBytes),
		MaxChunkBytes:         envInt64("BLOB_MAX_CHUNK_BYTES", defaultMaxChunkBytes),
		MaxTotalChunks:        int(envInt64("BLOB_MAX_TOTAL_CHUNKS", defaultMaxTotalChunks)),
		MinFreeBytes:          envInt64("BLOB_MIN_FREE_BYTES", defaultMinFreeBytes),
		TTLDays:               int(envInt64("BLOB_TTL_DAYS", defaultTTLDays)),
		BlobEnabled:           envBool("BLOB_ENABLED", true),
		BlobStorageBackend:    blobBackend,
		BackupEnabled:         envBool("BACKUP_ENABLED", true),
		BackupStorageBackend:  backend,
		BackupRPID:            rpID,
		BackupMetaDBPath:      metaDB,
		BackupMasterKey:       strings.TrimSpace(os.Getenv("BACKUP_MASTER_KEY")),
		DefaultUserQuotaBytes: envInt64("BACKUP_DEFAULT_USER_QUOTA_BYTES", 10*1024*1024*1024),
		AdminEmail:            strings.TrimSpace(os.Getenv("ADMIN_EMAIL")),
		AdminPassword:         strings.TrimSpace(os.Getenv("ADMIN_PASSWORD")),
		AdminPasswordHash:     strings.TrimSpace(os.Getenv("ADMIN_PASSWORD_HASH")),
		S3Endpoint:            s3Endpoint,
		S3PublicEndpoint:      strings.TrimSpace(os.Getenv("S3_PUBLIC_ENDPOINT")),
		S3Region:              strings.TrimSpace(os.Getenv("S3_REGION")),
		S3Bucket:              s3Bucket,
		S3AccessKey:           strings.TrimSpace(os.Getenv("S3_ACCESS_KEY_ID")),
		S3SecretKey:           strings.TrimSpace(os.Getenv("S3_SECRET_ACCESS_KEY")),
		S3ForcePathStyle:      envBool("S3_FORCE_PATH_STYLE", true),
		SMTPHost:              strings.TrimSpace(os.Getenv("SMTP_HOST")),
		SMTPPort:              strings.TrimSpace(os.Getenv("SMTP_PORT")),
		SMTPUser:              strings.TrimSpace(os.Getenv("SMTP_USER")),
		SMTPPass:              strings.TrimSpace(os.Getenv("SMTP_PASS")),
		SMTPFrom:              strings.TrimSpace(os.Getenv("SMTP_FROM")),
		RelayEnabled:          envBool("RELAY_ENABLED", relayCfg.AuthToken != ""),
		Relay:                 relayCfg,
	}
}

func envInt64(key string, fallback int64) int64 {
	raw := strings.TrimSpace(os.Getenv(key))
	if raw == "" {
		return fallback
	}
	v, err := strconv.ParseInt(raw, 10, 64)
	if err != nil || v < 0 {
		return fallback
	}
	return v
}

func hasSufficientDiskSpaceFor(cfg blobConfig, neededBytes int64) bool {
	if cfg.MinFreeBytes <= 0 && neededBytes <= 0 {
		return true
	}
	var stat syscall.Statfs_t
	if err := syscall.Statfs(cfg.DataDir, &stat); err != nil {
		return true
	}
	avail := uint64(stat.Bavail) * uint64(stat.Bsize)
	var required uint64
	if cfg.MinFreeBytes > 0 {
		required += uint64(cfg.MinFreeBytes)
	}
	if neededBytes > 0 {
		required += uint64(neededBytes)
	}
	return avail >= required
}

func envBool(key string, fallback bool) bool {
	switch strings.TrimSpace(strings.ToLower(os.Getenv(key))) {
	case "true", "1", "yes":
		return true
	case "false", "0", "no":
		return false
	default:
		return fallback
	}
}

func main() {
	healthcheckFlag := flag.Bool("healthcheck", false, "run local healthcheck probe and exit")
	allowUnauthFlag := flag.Bool("allow-unauthenticated", false, "explicitly permit unauthenticated blob requests (dev/test only)")
	setQuotaFlag := flag.String("set-quota", "", "set per-user quota: handle:bytes")
	createAdminFlag := flag.String("create-admin", "", "create or update admin user: email:password")
	flag.Parse()

	cfg := loadConfig()
	if *allowUnauthFlag {
		cfg.AllowUnauthenticated = true
		cfg.Relay.AllowUnauthenticated = true
	}

	if *healthcheckFlag {
		os.Exit(runHealthcheck(cfg.Port))
	}

	needsStorage := cfg.BlobEnabled || cfg.BackupEnabled || *createAdminFlag != "" || *setQuotaFlag != ""
	if !needsStorage && !cfg.RelayEnabled {
		log.Fatalf("All server modules are disabled; enable at least one of RELAY_ENABLED, BLOB_ENABLED, or BACKUP_ENABLED")
	}

	if cfg.RelayEnabled && cfg.Relay.AuthToken == "" && !cfg.Relay.AllowUnauthenticated {
		log.Fatalf("[wss-relay] Refusing to start with empty RELAY_AUTH_TOKEN (set RELAY_AUTH_TOKEN or pass -allow-unauthenticated / RELAY_ALLOW_UNAUTHENTICATED=true)")
	}

	var meta *MetaStore
	var store ObjectStore
	var backupSvc *BackupService

	if needsStorage {
		if err := os.MkdirAll(cfg.DataDir, 0755); err != nil {
			log.Fatalf("Failed to create data dir: %v", err)
		}

		var err error
		meta, err = OpenMetaStore(cfg.BackupMetaDBPath)
		if err != nil {
			log.Fatalf("Failed to open meta store: %v", err)
		}
		defer meta.Close()

		if *createAdminFlag != "" {
			parts := strings.SplitN(*createAdminFlag, ":", 2)
			if len(parts) != 2 || strings.TrimSpace(parts[0]) == "" || strings.TrimSpace(parts[1]) == "" {
				log.Fatalf("Invalid -create-admin format; expected email:password")
			}
			hashBytes, err := bcrypt.GenerateFromPassword([]byte(parts[1]), bcrypt.DefaultCost)
			if err != nil {
				log.Fatalf("Failed to hash admin password: %v", err)
			}
			if err := ensureAdminUser(meta, cfg.DefaultUserQuotaBytes, parts[0], string(hashBytes)); err != nil {
				log.Fatalf("Failed to create/update admin: %v", err)
			}
			log.Printf("Admin account ready for %s", strings.ToLower(strings.TrimSpace(parts[0])))
			return
		}

		if *setQuotaFlag != "" {
			parts := strings.SplitN(*setQuotaFlag, ":", 2)
			if len(parts) != 2 {
				log.Fatalf("Invalid -set-quota format; expected handle:bytes")
			}
			bytesVal, err := strconv.ParseInt(strings.TrimSpace(parts[1]), 10, 64)
			if err != nil || bytesVal < 0 {
				log.Fatalf("Invalid quota bytes: %v", err)
			}
			if err := meta.SetUserQuota(parts[0], bytesVal); err != nil {
				log.Fatalf("Failed to update quota: %v", err)
			}
			log.Printf("Updated quota for %s to %d bytes", parts[0], bytesVal)
			return
		}

		if err := bootstrapAdminFromEnv(meta, cfg); err != nil {
			log.Printf("[WARN] Admin bootstrap skipped: %v", err)
		}

		if cfg.BackupStorageBackend == "s3" || cfg.BlobStorageBackend == "s3" {
			secret := strings.TrimSpace(cfg.S3SecretKey)
			if secret == "" || secret == "change-me-minio-secret" {
				log.Fatalf("Refusing to start with empty or default S3_SECRET_ACCESS_KEY; set a strong secret in environment/.env")
			}
			s3Store, err := NewS3ObjectStore(cfg)
			if err != nil {
				log.Fatalf("Failed to initialize S3 object store: %v", err)
			}
			store = s3Store
		} else {
			store = &LocalObjectStore{RootDir: cfg.DataDir}
		}

		if cfg.BackupEnabled {
			svc, err := NewBackupService(cfg, store, meta)
			if err != nil {
				log.Fatalf("Failed to initialize backup service: %v", err)
			}
			backupSvc = svc
		}
	}

	stopCleaner := make(chan struct{})
	if cfg.BlobEnabled {
		go cleanupLoop(cfg, store, stopCleaner)
	}

	var relayHub *Hub
	stopRelayCleaner := make(chan struct{})
	if cfg.RelayEnabled {
		relayHub = NewHub(cfg.Relay)
		go func() {
			ticker := time.NewTicker(30 * time.Second)
			defer ticker.Stop()
			for {
				select {
				case <-ticker.C:
					relayHub.PruneExpired()
				case <-stopRelayCleaner:
					return
				}
			}
		}()
	}

	server := &http.Server{
		Addr:              ":" + cfg.Port,
		Handler:           newServerMux(cfg, meta, store, backupSvc, relayHub),
		ReadHeaderTimeout: 10 * time.Second,
		IdleTimeout:       120 * time.Second,
	}

	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	go func() {
		<-sigCh
		close(stopCleaner)
		close(stopRelayCleaner)
		if relayHub != nil {
			relayHub.CloseAll()
		}
		ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		if err := server.Shutdown(ctx); err != nil {
			_ = server.Close()
		}
	}()

	log.Printf("Starting ZopHop Server on port %s, data dir: %s (blob=%v/%s, backup=%v/%s, relay=%v%s, s3_public=%s)",
		cfg.Port, cfg.DataDir, cfg.BlobEnabled, cfg.BlobStorageBackend, cfg.BackupEnabled, cfg.BackupStorageBackend,
		cfg.RelayEnabled, func() string {
			if cfg.RelayEnabled {
				return ":" + cfg.Relay.RelayPath
			}
			return ""
		}(), cfg.S3PublicEndpoint)
	if err := server.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
		log.Fatalf("Server failed: %v", err)
	}
}

func runHealthcheck(port string) int {
	client := &http.Client{Timeout: 2 * time.Second}
	resp, err := client.Get("http://127.0.0.1:" + port + "/health")
	if err != nil {
		return 1
	}
	_ = resp.Body.Close()
	if resp.StatusCode == http.StatusOK {
		return 0
	}
	return 1
}

func newBlobMux(cfg blobConfig, meta *MetaStore) http.Handler {
	cfg.BlobEnabled = true
	return newServerMux(cfg, meta, nil, nil, nil)
}

func newBlobMuxWithBackup(cfg blobConfig, meta *MetaStore, store ObjectStore, backupSvc *BackupService) http.Handler {
	return newServerMux(cfg, meta, store, backupSvc, nil)
}

func newServerMux(cfg blobConfig, meta *MetaStore, store ObjectStore, backupSvc *BackupService, relayHub *Hub) http.Handler {
	mux := http.NewServeMux()
	if cfg.BlobEnabled {
		mux.HandleFunc("/upload", func(w http.ResponseWriter, r *http.Request) {
			handleUpload(cfg, meta, w, r)
		})
		mux.HandleFunc("/upload/chunk", func(w http.ResponseWriter, r *http.Request) {
			handleUploadChunk(cfg, meta, w, r)
		})
		mux.HandleFunc("/upload/complete", func(w http.ResponseWriter, r *http.Request) {
			handleUploadComplete(cfg, meta, w, r)
		})
		mux.HandleFunc("/upload/status/", func(w http.ResponseWriter, r *http.Request) {
			handleUploadStatus(cfg, meta, w, r)
		})
		mux.HandleFunc("/download/", func(w http.ResponseWriter, r *http.Request) {
			handleDownloadWithStore(cfg, meta, store, w, r)
		})
		registerBlobV1Routes(mux, cfg, meta, store)
	}
	if cfg.BlobEnabled || cfg.BackupEnabled {
		mux.HandleFunc("/blob/v1/capabilities", func(w http.ResponseWriter, r *http.Request) {
			handleBlobCapabilities(cfg, meta, store, w, r)
		})
	}
	mux.HandleFunc("/health", func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte("ok"))
	})
	if relayHub != nil {
		registerRelayRoutes(mux, cfg.Relay, relayHub)
	} else {
		mux.HandleFunc("/healthz", func(w http.ResponseWriter, r *http.Request) {
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{"status":"ok"}`))
		})
	}
	if backupSvc != nil {
		backupSvc.RegisterRoutes(mux)
	}
	if meta != nil {
		if store == nil {
			store = &LocalObjectStore{RootDir: cfg.DataDir}
		}
		NewDashboardService(cfg, meta, store, backupSvc).RegisterRoutes(mux)
	}
	return withSecurityHeaders(withRequestLogging(mux))
}

func withSecurityHeaders(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h := w.Header()
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("X-Frame-Options", "DENY")
		h.Set("Referrer-Policy", "same-origin")
		if r.TLS != nil || strings.EqualFold(r.Header.Get("X-Forwarded-Proto"), "https") {
			h.Set("Strict-Transport-Security", "max-age=31536000; includeSubDomains")
		}
		next.ServeHTTP(w, r)
	})
}

type statusRecorder struct {
	http.ResponseWriter
	status int
	bytes  int64
}

func (sr *statusRecorder) WriteHeader(code int) {
	sr.status = code
	sr.ResponseWriter.WriteHeader(code)
}

func (sr *statusRecorder) Write(p []byte) (int, error) {
	if sr.status == 0 {
		sr.status = http.StatusOK
	}
	n, err := sr.ResponseWriter.Write(p)
	sr.bytes += int64(n)
	return n, err
}

func (sr *statusRecorder) Unwrap() http.ResponseWriter {
	return sr.ResponseWriter
}

func (sr *statusRecorder) Hijack() (net.Conn, *bufio.ReadWriter, error) {
	hj, ok := sr.ResponseWriter.(http.Hijacker)
	if !ok {
		return nil, nil, errors.New("underlying ResponseWriter does not implement http.Hijacker")
	}
	return hj.Hijack()
}

func withRequestLogging(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		start := time.Now()
		rec := &statusRecorder{ResponseWriter: w, status: http.StatusOK}
		next.ServeHTTP(rec, r)
		path := r.URL.Path
		if rec.status == http.StatusOK && (path == "/health" || strings.HasPrefix(path, "/static/")) {
			return
		}
		level := "HTTP"
		if rec.status >= 500 {
			level = "HTTP ERROR"
		} else if rec.status >= 400 {
			level = "HTTP WARN"
		}
		log.Printf("[%s] %s %s -> %d (%dB in %s) from %s",
			level, r.Method, path, rec.status, rec.bytes, time.Since(start).Round(time.Millisecond), clientIP(r))
	})
}

func authenticateBlobUser(cfg blobConfig, meta *MetaStore, r *http.Request) (string, bool) {
	if cfg.AllowUnauthenticated {
		return "unauthenticated", true
	}
	if meta == nil {
		return "", false
	}
	token := extractBearerOrServerToken(r)
	if token == "" {
		return "", false
	}
	_, user, err := meta.AuthenticateUserToken(token, "blob")
	if err != nil {
		return "", false
	}
	return user.ID, true
}

func checkAuth(cfg blobConfig, meta *MetaStore, r *http.Request) bool {
	_, ok := authenticateBlobUser(cfg, meta, r)
	return ok
}

func verifyOrClaimBlobOwner(meta *MetaStore, blobID, userID string, allowClaim bool) bool {
	if meta == nil || userID == "unauthenticated" {
		return true
	}
	owner, err := meta.GetBlobOwner(blobID)
	if err != nil {
		if allowClaim {
			_ = meta.SetBlobOwner(blobID, userID)
			return true
		}
		return false
	}
	return owner == userID
}

func extractBearerOrServerToken(r *http.Request) string {
	auth := strings.TrimSpace(r.Header.Get("Authorization"))
	if strings.HasPrefix(auth, "Bearer ") {
		return strings.TrimSpace(strings.TrimPrefix(auth, "Bearer "))
	}
	if strings.HasPrefix(auth, "Server ") {
		return strings.TrimSpace(strings.TrimPrefix(auth, "Server "))
	}
	return strings.TrimSpace(r.Header.Get("X-Server-Token"))
}

func isValidBlobID(blobID string) bool {
	if len(blobID) != 36 {
		return false
	}
	parsed, err := uuid.Parse(blobID)
	if err != nil {
		return false
	}
	return strings.EqualFold(parsed.String(), blobID)
}

func handleUpload(cfg blobConfig, meta *MetaStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	userID, ok := authenticateBlobUser(cfg, meta, r)
	if !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	needed := r.ContentLength
	if needed < 0 {
		needed = cfg.MaxSingleUploadBytes
	}
	if !hasSufficientDiskSpaceFor(cfg, needed) {
		http.Error(w, "Insufficient storage", http.StatusInsufficientStorage)
		return
	}

	blobID := uuid.New().String()
	tmpPath := filepath.Join(cfg.DataDir, blobID+".uploading")
	destPath := filepath.Join(cfg.DataDir, blobID)

	file, err := os.Create(tmpPath)
	if err != nil {
		log.Printf("Failed to create file: %v", err)
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}

	limitedBody := http.MaxBytesReader(w, r.Body, cfg.MaxSingleUploadBytes)
	size, copyErr := io.Copy(file, limitedBody)
	closeErr := file.Close()
	if copyErr != nil || closeErr != nil {
		_ = os.Remove(tmpPath)
		var maxBytesErr *http.MaxBytesError
		if errors.As(copyErr, &maxBytesErr) {
			http.Error(w, "Payload too large", http.StatusRequestEntityTooLarge)
			return
		}
		log.Printf("Failed to write file: %v", copyErr)
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}

	if err := os.Rename(tmpPath, destPath); err != nil {
		_ = os.Remove(tmpPath)
		log.Printf("Failed to finalize upload: %v", err)
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}
	if meta != nil && userID != "unauthenticated" {
		_ = meta.SetBlobOwner(blobID, userID)
	}

	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusOK)
	_ = json.NewEncoder(w).Encode(uploadResponse{BlobID: blobID, Size: size})
}

func handleUploadChunk(cfg blobConfig, meta *MetaStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	userID, ok := authenticateBlobUser(cfg, meta, r)
	if !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	needed := r.ContentLength
	if needed < 0 {
		needed = cfg.MaxChunkBytes
	}
	if !hasSufficientDiskSpaceFor(cfg, needed) {
		http.Error(w, "Insufficient storage", http.StatusInsufficientStorage)
		return
	}

	blobID := strings.ToLower(strings.TrimSpace(r.Header.Get("X-Blob-ID")))
	chunkIdxStr := strings.TrimSpace(r.Header.Get("X-Chunk-Index"))
	if !isValidBlobID(blobID) || chunkIdxStr == "" {
		http.Error(w, "Invalid or missing X-Blob-ID or X-Chunk-Index header", http.StatusBadRequest)
		return
	}
	if !verifyOrClaimBlobOwner(meta, blobID, userID, true) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}

	chunkIdx, err := strconv.Atoi(chunkIdxStr)
	if err != nil || chunkIdx < 0 || (cfg.MaxTotalChunks > 0 && chunkIdx >= cfg.MaxTotalChunks) {
		http.Error(w, "Invalid X-Chunk-Index", http.StatusBadRequest)
		return
	}

	tmpPath := filepath.Join(cfg.DataDir, fmt.Sprintf("%s.part_%d.tmp", blobID, chunkIdx))
	partPath := filepath.Join(cfg.DataDir, fmt.Sprintf("%s.part_%d", blobID, chunkIdx))
	file, err := os.Create(tmpPath)
	if err != nil {
		log.Printf("Failed to create part file: %v", err)
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}

	limitedBody := http.MaxBytesReader(w, r.Body, cfg.MaxChunkBytes)
	size, copyErr := io.Copy(file, limitedBody)
	closeErr := file.Close()
	if copyErr != nil || closeErr != nil {
		_ = os.Remove(tmpPath)
		var maxBytesErr *http.MaxBytesError
		if errors.As(copyErr, &maxBytesErr) {
			http.Error(w, "Chunk too large", http.StatusRequestEntityTooLarge)
			return
		}
		log.Printf("Failed to write part file: %v", copyErr)
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}

	if err := os.Rename(tmpPath, partPath); err != nil {
		_ = os.Remove(tmpPath)
		log.Printf("Failed to finalize part file: %v", err)
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}

	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusOK)
	_ = json.NewEncoder(w).Encode(uploadResponse{BlobID: blobID, Size: size})
}

func handleUploadComplete(cfg blobConfig, meta *MetaStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	userID, ok := authenticateBlobUser(cfg, meta, r)
	if !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	blobID := strings.ToLower(strings.TrimSpace(r.Header.Get("X-Blob-ID")))
	totalChunksStr := strings.TrimSpace(r.Header.Get("X-Total-Chunks"))
	if !isValidBlobID(blobID) || totalChunksStr == "" {
		http.Error(w, "Invalid or missing headers", http.StatusBadRequest)
		return
	}
	if !verifyOrClaimBlobOwner(meta, blobID, userID, false) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}

	totalChunks, err := strconv.Atoi(totalChunksStr)
	if err != nil || totalChunks <= 0 || (cfg.MaxTotalChunks > 0 && totalChunks > cfg.MaxTotalChunks) {
		http.Error(w, "Invalid X-Total-Chunks", http.StatusBadRequest)
		return
	}

	var totalPartBytes int64
	for i := 0; i < totalChunks; i++ {
		partPath := filepath.Join(cfg.DataDir, fmt.Sprintf("%s.part_%d", blobID, i))
		info, statErr := os.Stat(partPath)
		if statErr != nil {
			http.Error(w, fmt.Sprintf("Missing chunk %d", i), http.StatusBadRequest)
			return
		}
		totalPartBytes += info.Size()
	}
	if !hasSufficientDiskSpaceFor(cfg, totalPartBytes) {
		http.Error(w, "Insufficient storage", http.StatusInsufficientStorage)
		return
	}

	tmpPath := filepath.Join(cfg.DataDir, blobID+".assembling")
	destPath := filepath.Join(cfg.DataDir, blobID)
	destFile, err := os.Create(tmpPath)
	if err != nil {
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}

	hasher := sha256.New()
	multiWriter := io.MultiWriter(destFile, hasher)

	for i := 0; i < totalChunks; i++ {
		partPath := filepath.Join(cfg.DataDir, fmt.Sprintf("%s.part_%d", blobID, i))
		partFile, openErr := os.Open(partPath)
		if openErr != nil {
			_ = destFile.Close()
			_ = os.Remove(tmpPath)
			http.Error(w, fmt.Sprintf("Missing chunk %d", i), http.StatusBadRequest)
			return
		}

		_, copyErr := io.Copy(multiWriter, partFile)
		_ = partFile.Close()
		if copyErr != nil {
			_ = destFile.Close()
			_ = os.Remove(tmpPath)
			http.Error(w, "Failed reassembling file", http.StatusInternalServerError)
			return
		}
	}

	if err := destFile.Close(); err != nil {
		_ = os.Remove(tmpPath)
		http.Error(w, "Failed finalizing file", http.StatusInternalServerError)
		return
	}

	if err := os.Rename(tmpPath, destPath); err != nil {
		_ = os.Remove(tmpPath)
		http.Error(w, "Failed storing assembled file", http.StatusInternalServerError)
		return
	}

	for i := 0; i < totalChunks; i++ {
		partPath := filepath.Join(cfg.DataDir, fmt.Sprintf("%s.part_%d", blobID, i))
		_ = os.Remove(partPath)
	}

	stat, statErr := os.Stat(destPath)
	if statErr != nil {
		http.Error(w, "Failed reading assembled file info", http.StatusInternalServerError)
		return
	}
	finalSha256 := hex.EncodeToString(hasher.Sum(nil))

	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusOK)
	_ = json.NewEncoder(w).Encode(map[string]interface{}{
		"blob_id": blobID,
		"size":    stat.Size(),
		"sha256":  finalSha256,
		"status":  "complete",
	})
}

func handleUploadStatus(cfg blobConfig, meta *MetaStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	userID, ok := authenticateBlobUser(cfg, meta, r)
	if !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	rawBlobID := strings.TrimPrefix(r.URL.Path, "/upload/status/")
	blobID := strings.ToLower(strings.TrimSpace(rawBlobID))
	if !isValidBlobID(blobID) {
		http.Error(w, "Invalid blob id", http.StatusBadRequest)
		return
	}
	if !verifyOrClaimBlobOwner(meta, blobID, userID, false) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}

	destPath := filepath.Join(cfg.DataDir, blobID)
	if _, err := os.Stat(destPath); err == nil {
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(statusResponse{
			BlobID:     blobID,
			IsComplete: true,
		})
		return
	}

	completed := []int{}
	entries, err := os.ReadDir(cfg.DataDir)
	if err == nil {
		prefix := fmt.Sprintf("%s.part_", blobID)
		for _, entry := range entries {
			if strings.HasPrefix(entry.Name(), prefix) && !strings.HasSuffix(entry.Name(), ".tmp") {
				idxStr := strings.TrimPrefix(entry.Name(), prefix)
				if idx, convErr := strconv.Atoi(idxStr); convErr == nil {
					completed = append(completed, idx)
				}
			}
		}
	}

	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(statusResponse{
		BlobID:          blobID,
		CompletedChunks: completed,
		IsComplete:      false,
	})
}

func handleDownload(cfg blobConfig, meta *MetaStore, w http.ResponseWriter, r *http.Request) {
	handleDownloadWithStore(cfg, meta, nil, w, r)
}

func handleDownloadWithStore(cfg blobConfig, meta *MetaStore, store ObjectStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	userID, ok := authenticateBlobUser(cfg, meta, r)
	if !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	rawBlobID := strings.TrimPrefix(r.URL.Path, "/download/")
	blobID := strings.ToLower(strings.TrimSpace(rawBlobID))
	if !isValidBlobID(blobID) {
		http.Error(w, "Invalid blob id", http.StatusBadRequest)
		return
	}
	if !verifyOrClaimBlobOwner(meta, blobID, userID, false) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}

	if isBlobS3Active(cfg, store) {
		key := ephemeralBlobKey(blobID)
		if exists, _, err := store.HeadObject(r.Context(), key); err == nil && exists {
			if url, supported, err := store.PresignGet(r.Context(), key, s3PresignTTL); err == nil && supported {
				http.Redirect(w, r, url, http.StatusTemporaryRedirect)
				return
			}
		}
	}

	destPath := filepath.Join(cfg.DataDir, blobID)
	file, err := os.Open(destPath)
	if err != nil {
		if os.IsNotExist(err) {
			http.Error(w, "Not found", http.StatusNotFound)
		} else {
			http.Error(w, "Internal server error", http.StatusInternalServerError)
		}
		return
	}
	defer file.Close()

	stat, err := file.Stat()
	if err != nil {
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}

	w.Header().Set("Content-Length", fmt.Sprintf("%d", stat.Size()))
	w.Header().Set("Content-Type", "application/octet-stream")
	w.Header().Set("Cache-Control", "private, max-age=31536000")

	_, _ = io.Copy(w, file)
}

func cleanupExpiredEphemeralFiles(cfg blobConfig, now time.Time) {
	ttlDuration := time.Duration(cfg.TTLDays) * 24 * time.Hour
	entries, err := os.ReadDir(cfg.DataDir)
	if err != nil {
		log.Printf("Cleanup error: failed to read dir: %v", err)
		return
	}

	cutoff := now.Add(-ttlDuration)
	for _, entry := range entries {
		name := entry.Name()
		// Never delete durable backups, subdirectories (e.g. backups/), metadata DB files, or the server backup master key.
		if entry.IsDir() || name == "backups" || name == ".backup_master_key" || strings.HasPrefix(name, "backup_meta.db") {
			continue
		}
		info, err := entry.Info()
		if err == nil && info.ModTime().Before(cutoff) {
			path := filepath.Join(cfg.DataDir, name)
			_ = os.Remove(path)
			log.Printf("Cleanup: removed expired file/part %s", name)
		}
	}
}

func cleanupLoop(cfg blobConfig, store ObjectStore, stopCh <-chan struct{}) {
	ticker := time.NewTicker(1 * time.Hour)
	defer ticker.Stop()

	for {
		select {
		case <-stopCh:
			return
		case <-ticker.C:
			cleanupExpiredEphemeralFiles(cfg, time.Now())
			if isBlobS3Active(cfg, store) {
				ctx, cancel := context.WithTimeout(context.Background(), 2*time.Minute)
				cleanupExpiredS3Blobs(ctx, store, cfg.TTLDays)
				cancel()
			}
		}
	}
}

func resolveBlobStorageBackend(rawBackend, s3Bucket, s3Endpoint string) string {
	switch strings.TrimSpace(strings.ToLower(rawBackend)) {
	case "s3":
		if s3Bucket != "" {
			return "s3"
		}
		return "local"
	case "local":
		return "local"
	default:
		// "auto" (default): use S3 for ephemeral blobs when S3_BUCKET is configured
		// with an external/separate S3/MinIO server (not the bundled http://minio:9000 container).
		ep := strings.TrimSpace(strings.ToLower(s3Endpoint))
		if s3Bucket != "" && ep != "" && ep != "http://minio:9000" {
			return "s3"
		}
		return "local"
	}
}
