package main

import (
	"crypto/sha256"
	"crypto/subtle"
	"encoding/hex"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"

	"github.com/google/uuid"
)

const (
	defaultMaxSingleUploadBytes = 16 * 1024 * 1024 // 16 MiB
	defaultMaxChunkBytes        = 4 * 1024 * 1024  // 4 MiB
	defaultMaxTotalChunks       = 0                // 0 = unlimited (bounded by disk space)
	defaultMinFreeBytes         = 0                // 0 = disabled
	defaultTTLDays              = 7
)

type blobConfig struct {
	DataDir              string
	Port                 string
	AuthToken            string
	AllowUnauthenticated bool
	MaxSingleUploadBytes int64
	MaxChunkBytes        int64
	MaxTotalChunks       int
	MinFreeBytes         int64
	TTLDays              int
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
		port = "8081"
	}
	return blobConfig{
		DataDir:              dataDir,
		Port:                 port,
		AuthToken:            strings.TrimSpace(os.Getenv("BLOB_AUTH_TOKEN")),
		AllowUnauthenticated: envBool("BLOB_ALLOW_UNAUTHENTICATED", false),
		MaxSingleUploadBytes: envInt64("BLOB_MAX_SINGLE_UPLOAD_BYTES", defaultMaxSingleUploadBytes),
		MaxChunkBytes:        envInt64("BLOB_MAX_CHUNK_BYTES", defaultMaxChunkBytes),
		MaxTotalChunks:       int(envInt64("BLOB_MAX_TOTAL_CHUNKS", defaultMaxTotalChunks)),
		MinFreeBytes:         envInt64("BLOB_MIN_FREE_BYTES", defaultMinFreeBytes),
		TTLDays:              int(envInt64("BLOB_TTL_DAYS", defaultTTLDays)),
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
	allowUnauthFlag := flag.Bool("allow-unauthenticated", false, "explicitly permit running without BLOB_AUTH_TOKEN")
	flag.Parse()

	cfg := loadConfig()
	if *allowUnauthFlag {
		cfg.AllowUnauthenticated = true
	}

	if *healthcheckFlag {
		os.Exit(runHealthcheck(cfg.Port))
	}

	if cfg.AuthToken == "" && !cfg.AllowUnauthenticated {
		log.Fatalf("Refusing to start with empty BLOB_AUTH_TOKEN (set BLOB_AUTH_TOKEN or pass -allow-unauthenticated / BLOB_ALLOW_UNAUTHENTICATED=true)")
	}

	if err := os.MkdirAll(cfg.DataDir, 0755); err != nil {
		log.Fatalf("Failed to create data dir: %v", err)
	}

	stopCleaner := make(chan struct{})
	go cleanupLoop(cfg, stopCleaner)

	server := &http.Server{
		Addr:              ":" + cfg.Port,
		Handler:           newBlobMux(cfg),
		ReadHeaderTimeout: 10 * time.Second,
	}

	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	go func() {
		<-sigCh
		close(stopCleaner)
		_ = server.Close()
	}()

	log.Printf("Starting lightweight resumable blob server on port %s, data dir: %s (auth=%v)", cfg.Port, cfg.DataDir, cfg.AuthToken != "")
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

func newBlobMux(cfg blobConfig) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/upload", func(w http.ResponseWriter, r *http.Request) {
		handleUpload(cfg, w, r)
	})
	mux.HandleFunc("/upload/chunk", func(w http.ResponseWriter, r *http.Request) {
		handleUploadChunk(cfg, w, r)
	})
	mux.HandleFunc("/upload/complete", func(w http.ResponseWriter, r *http.Request) {
		handleUploadComplete(cfg, w, r)
	})
	mux.HandleFunc("/upload/status/", func(w http.ResponseWriter, r *http.Request) {
		handleUploadStatus(cfg, w, r)
	})
	mux.HandleFunc("/download/", func(w http.ResponseWriter, r *http.Request) {
		handleDownload(cfg, w, r)
	})
	mux.HandleFunc("/health", func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte("ok"))
	})
	return mux
}

func checkAuth(cfg blobConfig, r *http.Request) bool {
	if cfg.AuthToken == "" {
		return cfg.AllowUnauthenticated
	}
	expected := "Bearer " + cfg.AuthToken
	actual := r.Header.Get("Authorization")
	if len(actual) != len(expected) {
		return false
	}
	return subtle.ConstantTimeCompare([]byte(actual), []byte(expected)) == 1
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

func handleUpload(cfg blobConfig, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	if !checkAuth(cfg, r) {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	if !hasSufficientDiskSpaceFor(cfg, r.ContentLength) {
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

	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusOK)
	_ = json.NewEncoder(w).Encode(uploadResponse{BlobID: blobID, Size: size})
}

func handleUploadChunk(cfg blobConfig, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	if !checkAuth(cfg, r) {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	if !hasSufficientDiskSpaceFor(cfg, r.ContentLength) {
		http.Error(w, "Insufficient storage", http.StatusInsufficientStorage)
		return
	}

	blobID := strings.ToLower(strings.TrimSpace(r.Header.Get("X-Blob-ID")))
	chunkIdxStr := strings.TrimSpace(r.Header.Get("X-Chunk-Index"))
	if !isValidBlobID(blobID) || chunkIdxStr == "" {
		http.Error(w, "Invalid or missing X-Blob-ID or X-Chunk-Index header", http.StatusBadRequest)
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

func handleUploadComplete(cfg blobConfig, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	if !checkAuth(cfg, r) {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	blobID := strings.ToLower(strings.TrimSpace(r.Header.Get("X-Blob-ID")))
	totalChunksStr := strings.TrimSpace(r.Header.Get("X-Total-Chunks"))
	if !isValidBlobID(blobID) || totalChunksStr == "" {
		http.Error(w, "Invalid or missing headers", http.StatusBadRequest)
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

func handleUploadStatus(cfg blobConfig, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	if !checkAuth(cfg, r) {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	rawBlobID := strings.TrimPrefix(r.URL.Path, "/upload/status/")
	blobID := strings.ToLower(strings.TrimSpace(rawBlobID))
	if !isValidBlobID(blobID) {
		http.Error(w, "Invalid blob id", http.StatusBadRequest)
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

func handleDownload(cfg blobConfig, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	if !checkAuth(cfg, r) {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	rawBlobID := strings.TrimPrefix(r.URL.Path, "/download/")
	blobID := strings.ToLower(strings.TrimSpace(rawBlobID))
	if !isValidBlobID(blobID) {
		http.Error(w, "Invalid blob id", http.StatusBadRequest)
		return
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

func cleanupLoop(cfg blobConfig, stopCh <-chan struct{}) {
	ttlDuration := time.Duration(cfg.TTLDays) * 24 * time.Hour
	ticker := time.NewTicker(1 * time.Hour)
	defer ticker.Stop()

	for {
		select {
		case <-stopCh:
			return
		case <-ticker.C:
			entries, err := os.ReadDir(cfg.DataDir)
			if err != nil {
				log.Printf("Cleanup error: failed to read dir: %v", err)
				continue
			}

			cutoff := time.Now().Add(-ttlDuration)
			for _, entry := range entries {
				info, err := entry.Info()
				if err == nil && info.ModTime().Before(cutoff) {
					path := filepath.Join(cfg.DataDir, entry.Name())
					_ = os.Remove(path)
					log.Printf("Cleanup: removed expired file/part %s", entry.Name())
				}
			}
		}
	}
}
