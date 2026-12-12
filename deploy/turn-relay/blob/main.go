package main

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"github.com/google/uuid"
)

var (
	dataDir   = os.Getenv("BLOB_DATA_DIR")
	authToken = os.Getenv("BLOB_AUTH_TOKEN")
	ttlDays   = 7
)

type uploadResponse struct {
	BlobID string `json:"blob_id"`
	Size   int64  `json:"size"`
}

type statusResponse struct {
	BlobID          string  `json:"blob_id"`
	CompletedChunks []int   `json:"completed_chunks"`
	TotalChunks     int     `json:"total_chunks"`
	IsComplete      bool    `json:"is_complete"`
}

func main() {
	if dataDir == "" {
		dataDir = "/data"
	}

	if err := os.MkdirAll(dataDir, 0755); err != nil {
		log.Fatalf("Failed to create data dir: %v", err)
	}

	go cleanupLoop()

	mux := http.NewServeMux()
	mux.HandleFunc("/upload", handleUpload)
	mux.HandleFunc("/upload/chunk", handleUploadChunk)
	mux.HandleFunc("/upload/complete", handleUploadComplete)
	mux.HandleFunc("/upload/status/", handleUploadStatus)
	mux.HandleFunc("/download/", handleDownload)
	mux.HandleFunc("/health", func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusOK)
		w.Write([]byte("ok"))
	})

	port := os.Getenv("PORT")
	if port == "" {
		port = "8081"
	}

	log.Printf("Starting lightweight resumable blob server on port %s, data dir: %s", port, dataDir)
	if err := http.ListenAndServe(":"+port, mux); err != nil {
		log.Fatalf("Server failed: %v", err)
	}
}

func checkAuth(r *http.Request) bool {
	if authToken == "" {
		return true
	}
	authHeader := r.Header.Get("Authorization")
	return authHeader == "Bearer "+authToken
}

func handleUpload(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	if !checkAuth(r) {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	blobID := uuid.New().String()
	destPath := filepath.Join(dataDir, blobID)

	file, err := os.Create(destPath)
	if err != nil {
		log.Printf("Failed to create file: %v", err)
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}
	defer file.Close()

	size, err := io.Copy(file, r.Body)
	if err != nil {
		log.Printf("Failed to write file: %v", err)
		os.Remove(destPath)
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}

	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusOK)
	json.NewEncoder(w).Encode(uploadResponse{BlobID: blobID, Size: size})
}

func handleUploadChunk(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	if !checkAuth(r) {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	blobID := r.Header.Get("X-Blob-ID")
	chunkIdxStr := r.Header.Get("X-Chunk-Index")
	if blobID == "" || chunkIdxStr == "" {
		http.Error(w, "Missing X-Blob-ID or X-Chunk-Index header", http.StatusBadRequest)
		return
	}

	chunkIdx, err := strconv.Atoi(chunkIdxStr)
	if err != nil || chunkIdx < 0 {
		http.Error(w, "Invalid X-Chunk-Index", http.StatusBadRequest)
		return
	}

	partPath := filepath.Join(dataDir, fmt.Sprintf("%s.part_%d", blobID, chunkIdx))
	file, err := os.Create(partPath)
	if err != nil {
		log.Printf("Failed to create part file: %v", err)
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}
	defer file.Close()

	size, err := io.Copy(file, r.Body)
	if err != nil {
		log.Printf("Failed to write part file: %v", err)
		os.Remove(partPath)
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}

	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusOK)
	json.NewEncoder(w).Encode(uploadResponse{BlobID: blobID, Size: size})
}

func handleUploadComplete(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	if !checkAuth(r) {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	blobID := r.Header.Get("X-Blob-ID")
	totalChunksStr := r.Header.Get("X-Total-Chunks")
	if blobID == "" || totalChunksStr == "" {
		http.Error(w, "Missing headers", http.StatusBadRequest)
		return
	}

	totalChunks, err := strconv.Atoi(totalChunksStr)
	if err != nil || totalChunks <= 0 {
		http.Error(w, "Invalid X-Total-Chunks", http.StatusBadRequest)
		return
	}

	destPath := filepath.Join(dataDir, blobID)
	destFile, err := os.Create(destPath)
	if err != nil {
		http.Error(w, "Internal server error", http.StatusInternalServerError)
		return
	}
	defer destFile.Close()

	hasher := sha256.New()
	multiWriter := io.MultiWriter(destFile, hasher)

	for i := 0; i < totalChunks; i++ {
		partPath := filepath.Join(dataDir, fmt.Sprintf("%s.part_%d", blobID, i))
		partFile, err := os.Open(partPath)
		if err != nil {
			os.Remove(destPath)
			http.Error(w, fmt.Sprintf("Missing chunk %d", i), http.StatusBadRequest)
			return
		}

		_, err = io.Copy(multiWriter, partFile)
		partFile.Close()
		if err != nil {
			os.Remove(destPath)
			http.Error(w, "Failed reassembling file", http.StatusInternalServerError)
			return
		}
	}

	// Clean up parts
	for i := 0; i < totalChunks; i++ {
		partPath := filepath.Join(dataDir, fmt.Sprintf("%s.part_%d", blobID, i))
		os.Remove(partPath)
	}

	stat, _ := destFile.Stat()
	finalSha256 := hex.EncodeToString(hasher.Sum(nil))

	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusOK)
	json.NewEncoder(w).Encode(map[string]interface{}{
		"blob_id": blobID,
		"size":    stat.Size(),
		"sha256":  finalSha256,
		"status":  "complete",
	})
}

func handleUploadStatus(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	blobID := filepath.Base(r.URL.Path)
	destPath := filepath.Join(dataDir, blobID)
	if _, err := os.Stat(destPath); err == nil {
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(statusResponse{
			BlobID:     blobID,
			IsComplete: true,
		})
		return
	}

	completed := []int{}
	entries, err := os.ReadDir(dataDir)
	if err == nil {
		prefix := fmt.Sprintf("%s.part_", blobID)
		for _, entry := range entries {
			if strings.HasPrefix(entry.Name(), prefix) {
				idxStr := strings.TrimPrefix(entry.Name(), prefix)
				if idx, err := strconv.Atoi(idxStr); err == nil {
					completed = append(completed, idx)
				}
			}
		}
	}

	w.Header().Set("Content-Type", "application/json")
	json.NewEncoder(w).Encode(statusResponse{
		BlobID:          blobID,
		CompletedChunks: completed,
		IsComplete:      false,
	})
}

func handleDownload(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}

	pathParts := strings.Split(r.URL.Path, "/")
	if len(pathParts) < 3 || pathParts[2] == "" {
		http.Error(w, "Bad request", http.StatusBadRequest)
		return
	}

	blobID := filepath.Base(pathParts[2])
	if blobID == "." || blobID == "/" {
		http.Error(w, "Bad request", http.StatusBadRequest)
		return
	}

	destPath := filepath.Join(dataDir, blobID)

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
	if err == nil {
		w.Header().Set("Content-Length", fmt.Sprintf("%d", stat.Size()))
	}
	w.Header().Set("Content-Type", "application/octet-stream")
	w.Header().Set("Cache-Control", "public, max-age=31536000")

	io.Copy(w, file)
}

func cleanupLoop() {
	ttlDuration := time.Duration(ttlDays) * 24 * time.Hour
	ticker := time.NewTicker(1 * time.Hour)
	for {
		<-ticker.C
		entries, err := os.ReadDir(dataDir)
		if err != nil {
			log.Printf("Cleanup error: failed to read dir: %v", err)
			continue
		}

		cutoff := time.Now().Add(-ttlDuration)
		for _, entry := range entries {
			info, err := entry.Info()
			if err == nil && info.ModTime().Before(cutoff) {
				path := filepath.Join(dataDir, entry.Name())
				os.Remove(path)
				log.Printf("Cleanup: removed expired file/part %s", entry.Name())
			}
		}
	}
}
