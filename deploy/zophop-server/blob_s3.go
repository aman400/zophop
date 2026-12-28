package main

import (
	"context"
	"encoding/json"
	"log"
	"net/http"
	"sort"
	"strings"
	"time"

	"github.com/google/uuid"
)

const (
	ephemeralBlobPrefix        = "ephemeral/"
	s3PresignTTL               = 15 * time.Minute
	minS3MultipartPartBytes    = 5 * 1024 * 1024 // 5 MiB (S3 minimum non-final part size)
	maxS3MultipartParts        = 10000
	defaultPresignBatchSize    = 128
	maxPresignBatchSize        = 512
)

func ephemeralBlobKey(blobID string) string {
	return ephemeralBlobPrefix + strings.ToLower(strings.TrimSpace(blobID))
}

func chooseMultipartPartSize(totalSize int64) int64 {
	partSize := int64(minS3MultipartPartBytes)
	if totalSize <= 0 {
		return partSize
	}
	if (totalSize+partSize-1)/partSize > maxS3MultipartParts {
		mib := int64(1024 * 1024)
		raw := (totalSize + maxS3MultipartParts - 1) / maxS3MultipartParts
		partSize = ((raw + mib - 1) / mib) * mib
		if partSize < minS3MultipartPartBytes {
			partSize = minS3MultipartPartBytes
		}
	}
	return partSize
}

func registerBlobV1Routes(mux *http.ServeMux, cfg blobConfig, meta *MetaStore, store ObjectStore) {
	mux.HandleFunc("/blob/v1/presign-put", func(w http.ResponseWriter, r *http.Request) {
		handleBlobPresignPut(cfg, meta, store, w, r)
	})
	mux.HandleFunc("/blob/v1/multipart/parts", func(w http.ResponseWriter, r *http.Request) {
		handleBlobMultipartParts(cfg, meta, store, w, r)
	})
	mux.HandleFunc("/blob/v1/multipart/complete", func(w http.ResponseWriter, r *http.Request) {
		handleBlobMultipartComplete(cfg, meta, store, w, r)
	})
	mux.HandleFunc("/blob/v1/multipart/abort", func(w http.ResponseWriter, r *http.Request) {
		handleBlobMultipartAbort(cfg, meta, store, w, r)
	})
	mux.HandleFunc("/blob/v1/presign-get/", func(w http.ResponseWriter, r *http.Request) {
		handleBlobPresignGet(cfg, meta, store, w, r)
	})
}

func isBlobS3Active(cfg blobConfig, store ObjectStore) bool {
	return cfg.BlobStorageBackend == "s3" && store != nil && store.BackendName() == "s3"
}

func handleBlobCapabilities(cfg blobConfig, meta *MetaStore, store ObjectStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if _, ok := authenticateBlobUser(cfg, meta, r); !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}
	s3Active := cfg.BlobEnabled && isBlobS3Active(cfg, store)
	backend := "local"
	if s3Active {
		backend = "s3"
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"blob_enabled":              cfg.BlobEnabled,
		"storage_backend":           backend,
		"presign_supported":         s3Active,
		"max_single_upload_bytes":   cfg.MaxSingleUploadBytes,
		"multipart_part_size_bytes": minS3MultipartPartBytes,
	})
}

type blobPresignPutRequest struct {
	BlobID string `json:"blob_id"`
	Size   int64  `json:"size"`
}

func handleBlobPresignPut(cfg blobConfig, meta *MetaStore, store ObjectStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	userID, ok := authenticateBlobUser(cfg, meta, r)
	if !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}
	if !isBlobS3Active(cfg, store) {
		http.Error(w, "S3 blob presigning is not enabled", http.StatusNotImplemented)
		return
	}

	var req blobPresignPutRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16*1024)).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON request", http.StatusBadRequest)
		return
	}
	if req.Size <= 0 {
		http.Error(w, "size must be positive", http.StatusBadRequest)
		return
	}

	blobID := strings.ToLower(strings.TrimSpace(req.BlobID))
	if blobID == "" {
		blobID = uuid.New().String()
	} else if !isValidBlobID(blobID) {
		http.Error(w, "Invalid blob_id", http.StatusBadRequest)
		return
	}
	if !verifyOrClaimBlobOwner(meta, blobID, userID, true) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}

	key := ephemeralBlobKey(blobID)
	if req.Size <= cfg.MaxSingleUploadBytes {
		url, supported, err := store.PresignPut(r.Context(), key, s3PresignTTL)
		if err != nil || !supported {
			log.Printf("[BLOB S3] PresignPut failed for %s: %v", blobID, err)
			http.Error(w, "Failed to presign upload", http.StatusInternalServerError)
			return
		}
		writeJSON(w, http.StatusOK, map[string]any{
			"blob_id":            blobID,
			"mode":               "single",
			"upload_url":         url,
			"expires_in_seconds": int(s3PresignTTL.Seconds()),
		})
		return
	}

	mpStore, ok := store.(MultipartObjectStore)
	if !ok {
		http.Error(w, "Multipart S3 uploads not supported by store", http.StatusNotImplemented)
		return
	}
	uploadID, err := mpStore.CreateMultipartUpload(r.Context(), key)
	if err != nil {
		log.Printf("[BLOB S3] CreateMultipartUpload failed for %s: %v", blobID, err)
		http.Error(w, "Failed to initiate multipart upload", http.StatusInternalServerError)
		return
	}

	partSize := chooseMultipartPartSize(req.Size)
	totalParts := int((req.Size + partSize - 1) / partSize)
	initialBatch := totalParts
	if initialBatch > defaultPresignBatchSize {
		initialBatch = defaultPresignBatchSize
	}
	partURLs := make(map[int]string, initialBatch)
	for p := 1; p <= initialBatch; p++ {
		u, err := mpStore.PresignUploadPart(r.Context(), key, uploadID, int32(p), s3PresignTTL)
		if err != nil {
			_ = mpStore.AbortMultipartUpload(r.Context(), key, uploadID)
			log.Printf("[BLOB S3] PresignUploadPart failed for %s part %d: %v", blobID, p, err)
			http.Error(w, "Failed to presign multipart upload", http.StatusInternalServerError)
			return
		}
		partURLs[p] = u
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"blob_id":            blobID,
		"mode":               "multipart",
		"upload_id":          uploadID,
		"part_size_bytes":    partSize,
		"total_parts":        totalParts,
		"part_urls":          partURLs,
		"expires_in_seconds": int(s3PresignTTL.Seconds()),
	})
}

type blobMultipartPartsRequest struct {
	BlobID    string `json:"blob_id"`
	UploadID  string `json:"upload_id"`
	StartPart int    `json:"start_part"`
	EndPart   int    `json:"end_part"`
}

func handleBlobMultipartParts(cfg blobConfig, meta *MetaStore, store ObjectStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	userID, ok := authenticateBlobUser(cfg, meta, r)
	if !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}
	if !isBlobS3Active(cfg, store) {
		http.Error(w, "S3 blob presigning is not enabled", http.StatusNotImplemented)
		return
	}
	mpStore, ok := store.(MultipartObjectStore)
	if !ok {
		http.Error(w, "Multipart S3 uploads not supported by store", http.StatusNotImplemented)
		return
	}

	var req blobMultipartPartsRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16*1024)).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON request", http.StatusBadRequest)
		return
	}
	blobID := strings.ToLower(strings.TrimSpace(req.BlobID))
	if !isValidBlobID(blobID) || strings.TrimSpace(req.UploadID) == "" {
		http.Error(w, "Invalid blob_id or upload_id", http.StatusBadRequest)
		return
	}
	if !verifyOrClaimBlobOwner(meta, blobID, userID, false) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}
	if req.StartPart < 1 || req.EndPart < req.StartPart || req.EndPart > maxS3MultipartParts || (req.EndPart-req.StartPart+1) > maxPresignBatchSize {
		http.Error(w, "Invalid part range", http.StatusBadRequest)
		return
	}

	key := ephemeralBlobKey(blobID)
	partURLs := make(map[int]string, req.EndPart-req.StartPart+1)
	for p := req.StartPart; p <= req.EndPart; p++ {
		u, err := mpStore.PresignUploadPart(r.Context(), key, req.UploadID, int32(p), s3PresignTTL)
		if err != nil {
			http.Error(w, "Failed to presign part", http.StatusInternalServerError)
			return
		}
		partURLs[p] = u
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"blob_id":            blobID,
		"part_urls":          partURLs,
		"expires_in_seconds": int(s3PresignTTL.Seconds()),
	})
}

type blobMultipartCompleteRequest struct {
	BlobID   string                   `json:"blob_id"`
	UploadID string                   `json:"upload_id"`
	Parts    []CompletedMultipartPart `json:"parts"`
}

func handleBlobMultipartComplete(cfg blobConfig, meta *MetaStore, store ObjectStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	userID, ok := authenticateBlobUser(cfg, meta, r)
	if !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}
	if !isBlobS3Active(cfg, store) {
		http.Error(w, "S3 blob presigning is not enabled", http.StatusNotImplemented)
		return
	}
	mpStore, ok := store.(MultipartObjectStore)
	if !ok {
		http.Error(w, "Multipart S3 uploads not supported by store", http.StatusNotImplemented)
		return
	}

	var req blobMultipartCompleteRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 2*1024*1024)).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON request", http.StatusBadRequest)
		return
	}
	blobID := strings.ToLower(strings.TrimSpace(req.BlobID))
	if !isValidBlobID(blobID) || strings.TrimSpace(req.UploadID) == "" || len(req.Parts) == 0 {
		http.Error(w, "Invalid multipart complete request", http.StatusBadRequest)
		return
	}
	if !verifyOrClaimBlobOwner(meta, blobID, userID, false) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}

	sort.Slice(req.Parts, func(i, j int) bool {
		return req.Parts[i].PartNumber < req.Parts[j].PartNumber
	})

	key := ephemeralBlobKey(blobID)
	if err := mpStore.CompleteMultipartUpload(r.Context(), key, req.UploadID, req.Parts); err != nil {
		log.Printf("[BLOB S3] CompleteMultipartUpload failed for %s: %v", blobID, err)
		http.Error(w, "Failed to complete multipart upload", http.StatusBadGateway)
		return
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"blob_id": blobID,
		"status":  "completed",
	})
}

type blobMultipartAbortRequest struct {
	BlobID   string `json:"blob_id"`
	UploadID string `json:"upload_id"`
}

func handleBlobMultipartAbort(cfg blobConfig, meta *MetaStore, store ObjectStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	userID, ok := authenticateBlobUser(cfg, meta, r)
	if !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}
	if !isBlobS3Active(cfg, store) {
		http.Error(w, "S3 blob presigning is not enabled", http.StatusNotImplemented)
		return
	}
	mpStore, ok := store.(MultipartObjectStore)
	if !ok {
		http.Error(w, "Multipart S3 uploads not supported by store", http.StatusNotImplemented)
		return
	}

	var req blobMultipartAbortRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16*1024)).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON request", http.StatusBadRequest)
		return
	}
	blobID := strings.ToLower(strings.TrimSpace(req.BlobID))
	if !isValidBlobID(blobID) || strings.TrimSpace(req.UploadID) == "" {
		http.Error(w, "Invalid blob_id or upload_id", http.StatusBadRequest)
		return
	}
	if !verifyOrClaimBlobOwner(meta, blobID, userID, false) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}

	if err := mpStore.AbortMultipartUpload(r.Context(), ephemeralBlobKey(blobID), req.UploadID); err != nil {
		http.Error(w, "Failed to abort multipart upload", http.StatusInternalServerError)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"status": "aborted"})
}

func handleBlobPresignGet(cfg blobConfig, meta *MetaStore, store ObjectStore, w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	userID, ok := authenticateBlobUser(cfg, meta, r)
	if !ok {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}
	if !isBlobS3Active(cfg, store) {
		http.Error(w, "S3 blob presigning is not enabled", http.StatusNotImplemented)
		return
	}

	rawBlobID := strings.TrimPrefix(r.URL.Path, "/blob/v1/presign-get/")
	blobID := strings.ToLower(strings.TrimSpace(rawBlobID))
	if !isValidBlobID(blobID) {
		http.Error(w, "Invalid blob id", http.StatusBadRequest)
		return
	}
	if !verifyOrClaimBlobOwner(meta, blobID, userID, false) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}

	key := ephemeralBlobKey(blobID)
	exists, size, err := store.HeadObject(r.Context(), key)
	if err != nil {
		http.Error(w, "Failed to check blob", http.StatusInternalServerError)
		return
	}
	if !exists {
		http.Error(w, "Not found", http.StatusNotFound)
		return
	}

	url, supported, err := store.PresignGet(r.Context(), key, s3PresignTTL)
	if err != nil || !supported {
		http.Error(w, "Failed to presign download", http.StatusInternalServerError)
		return
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"blob_id":            blobID,
		"download_url":       url,
		"size":               size,
		"expires_in_seconds": int(s3PresignTTL.Seconds()),
	})
}

func cleanupExpiredS3Blobs(ctx context.Context, store ObjectStore, ttlDays int) {
	if store == nil || store.BackendName() != "s3" || ttlDays <= 0 {
		return
	}
	mpStore, ok := store.(MultipartObjectStore)
	if !ok {
		return
	}
	cutoff := time.Now().Add(-time.Duration(ttlDays) * 24 * time.Hour)
	deleted, err := mpStore.DeleteExpiredObjects(ctx, ephemeralBlobPrefix, cutoff)
	if err != nil {
		log.Printf("[BLOB S3] Cleanup error: %v", err)
	} else if deleted > 0 {
		log.Printf("[BLOB S3] Cleanup: removed %d expired ephemeral objects", deleted)
	}
}
