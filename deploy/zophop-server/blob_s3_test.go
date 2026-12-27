package main

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/google/uuid"
)

type fakeS3BlobStore struct {
	objects         map[string][]byte
	uploads         map[string]string
	completedParts  map[string][]CompletedMultipartPart
	abortedUploads  []string
	expiredDeleted  int
	presignPutBase  string
	presignGetBase  string
	presignPartBase string
}

func newFakeS3BlobStore() *fakeS3BlobStore {
	return &fakeS3BlobStore{
		objects:         make(map[string][]byte),
		uploads:         make(map[string]string),
		completedParts:  make(map[string][]CompletedMultipartPart),
		presignPutBase:  "https://minio.fast.example/zophop-backups/",
		presignGetBase:  "https://minio.fast.example/zophop-backups/",
		presignPartBase: "https://minio.fast.example/zophop-backups/",
	}
}

func (f *fakeS3BlobStore) BackendName() string { return "s3" }

func (f *fakeS3BlobStore) PutObject(_ context.Context, key string, body io.Reader, _ int64) error {
	b, err := io.ReadAll(body)
	if err != nil {
		return err
	}
	f.objects[key] = b
	return nil
}

func (f *fakeS3BlobStore) GetObject(_ context.Context, key string) (io.ReadCloser, int64, error) {
	b, ok := f.objects[key]
	if !ok {
		return nil, 0, io.EOF
	}
	return io.NopCloser(bytes.NewReader(b)), int64(len(b)), nil
}

func (f *fakeS3BlobStore) HeadObject(_ context.Context, key string) (bool, int64, error) {
	b, ok := f.objects[key]
	if !ok {
		return false, 0, nil
	}
	return true, int64(len(b)), nil
}

func (f *fakeS3BlobStore) DeleteObject(_ context.Context, key string) error {
	delete(f.objects, key)
	return nil
}

func (f *fakeS3BlobStore) PresignPut(_ context.Context, key string, _ time.Duration) (string, bool, error) {
	return f.presignPutBase + key + "?X-Amz-Signature=put", true, nil
}

func (f *fakeS3BlobStore) PresignGet(_ context.Context, key string, _ time.Duration) (string, bool, error) {
	return f.presignGetBase + key + "?X-Amz-Signature=get", true, nil
}

func (f *fakeS3BlobStore) CreateMultipartUpload(_ context.Context, key string) (string, error) {
	id := "upload-" + uuid.New().String()
	f.uploads[id] = key
	return id, nil
}

func (f *fakeS3BlobStore) PresignUploadPart(_ context.Context, key, uploadID string, partNumber int32, _ time.Duration) (string, error) {
	return f.presignPartBase + key + "?uploadId=" + uploadID + "&partNumber=" + strings.TrimSpace(json.Number(string(rune('0'+partNumber))).String()), nil
}

func (f *fakeS3BlobStore) CompleteMultipartUpload(_ context.Context, key, uploadID string, parts []CompletedMultipartPart) error {
	f.completedParts[uploadID] = parts
	f.objects[key] = []byte("assembled")
	return nil
}

func (f *fakeS3BlobStore) AbortMultipartUpload(_ context.Context, _ string, uploadID string) error {
	f.abortedUploads = append(f.abortedUploads, uploadID)
	delete(f.uploads, uploadID)
	return nil
}

func (f *fakeS3BlobStore) DeleteExpiredObjects(_ context.Context, prefix string, _ time.Time) (int, error) {
	count := 0
	for k := range f.objects {
		if strings.HasPrefix(k, prefix) {
			delete(f.objects, k)
			count++
		}
	}
	f.expiredDeleted += count
	return count, nil
}

func newTestS3BlobMux(t *testing.T) (blobConfig, *MetaStore, *fakeS3BlobStore, string, string, http.Handler) {
	t.Helper()
	dir := t.TempDir()
	cfg := blobConfig{
		DataDir:              dir,
		Port:                 "8081",
		MaxSingleUploadBytes: defaultMaxSingleUploadBytes,
		MaxChunkBytes:        defaultMaxChunkBytes,
		TTLDays:              defaultTTLDays,
		BlobEnabled:          true,
		BlobStorageBackend:   "s3",
		BackupMetaDBPath:     filepath.Join(dir, "backup_meta.db"),
	}
	meta, err := OpenMetaStore(cfg.BackupMetaDBPath)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = meta.Close() })

	u1, err := meta.CreateProvisionedUser("alice@example.com", "alice", "user", 1024*1024*1024, "")
	if err != nil {
		t.Fatal(err)
	}
	tok1, _, err := meta.CreateUserToken(u1.ID, "alice-phone", []string{"blob"}, 0)
	if err != nil {
		t.Fatal(err)
	}
	u2, err := meta.CreateProvisionedUser("bob@example.com", "bob", "user", 1024*1024*1024, "")
	if err != nil {
		t.Fatal(err)
	}
	tok2, _, err := meta.CreateUserToken(u2.ID, "bob-phone", []string{"blob"}, 0)
	if err != nil {
		t.Fatal(err)
	}

	store := newFakeS3BlobStore()
	return cfg, meta, store, tok1, tok2, newBlobMuxWithBackup(cfg, meta, store, nil)
}

func TestResolveBlobStorageBackend(t *testing.T) {
	if got := resolveBlobStorageBackend("auto", "zophop-backups", "http://minio:9000"); got != "local" {
		t.Fatalf("bundled minio auto should resolve to local, got %s", got)
	}
	if got := resolveBlobStorageBackend("auto", "zophop-backups", "https://minio.fast.example"); got != "s3" {
		t.Fatalf("external minio auto should resolve to s3, got %s", got)
	}
	if got := resolveBlobStorageBackend("s3", "zophop-backups", "http://minio:9000"); got != "s3" {
		t.Fatalf("explicit s3 should resolve to s3, got %s", got)
	}
	if got := resolveBlobStorageBackend("local", "zophop-backups", "https://minio.fast.example"); got != "local" {
		t.Fatalf("explicit local should resolve to local, got %s", got)
	}
}

func TestChooseMultipartPartSize(t *testing.T) {
	if got := chooseMultipartPartSize(100 * 1024 * 1024); got != minS3MultipartPartBytes {
		t.Fatalf("expected 5 MiB for 100 MiB file, got %d", got)
	}
	sixtyGiB := int64(60) * 1024 * 1024 * 1024
	got := chooseMultipartPartSize(sixtyGiB)
	if (sixtyGiB+got-1)/got > maxS3MultipartParts {
		t.Fatalf("part size %d exceeds maxS3MultipartParts for 60 GiB", got)
	}
}

func TestBlobV1PresignSingleMultipartAndDownload(t *testing.T) {
	_, _, store, tok1, tok2, handler := newTestS3BlobMux(t)

	// 1. Capabilities
	capReq := httptest.NewRequest(http.MethodGet, "/blob/v1/capabilities", nil)
	capReq.Header.Set("Authorization", "Bearer "+tok1)
	capRR := httptest.NewRecorder()
	handler.ServeHTTP(capRR, capReq)
	if capRR.Code != http.StatusOK {
		t.Fatalf("capabilities expected 200, got %d", capRR.Code)
	}
	var capResp map[string]any
	if err := json.Unmarshal(capRR.Body.Bytes(), &capResp); err != nil {
		t.Fatal(err)
	}
	if capResp["storage_backend"] != "s3" || capResp["presign_supported"] != true {
		t.Fatalf("unexpected capabilities: %+v", capResp)
	}

	// 2. Single presign-put
	singleID := uuid.New().String()
	singleBody, _ := json.Marshal(map[string]any{"blob_id": singleID, "size": 1024})
	putReq := httptest.NewRequest(http.MethodPost, "/blob/v1/presign-put", bytes.NewReader(singleBody))
	putReq.Header.Set("Authorization", "Bearer "+tok1)
	putRR := httptest.NewRecorder()
	handler.ServeHTTP(putRR, putReq)
	if putRR.Code != http.StatusOK {
		t.Fatalf("single presign-put expected 200, got %d: %s", putRR.Code, putRR.Body.String())
	}
	var putResp map[string]any
	_ = json.Unmarshal(putRR.Body.Bytes(), &putResp)
	if putResp["mode"] != "single" || !strings.Contains(putResp["upload_url"].(string), "ephemeral/"+singleID) {
		t.Fatalf("unexpected single presign response: %+v", putResp)
	}

	// 3. Multipart presign-put + complete
	mpID := uuid.New().String()
	mpBody, _ := json.Marshal(map[string]any{"blob_id": mpID, "size": 25 * 1024 * 1024})
	mpReq := httptest.NewRequest(http.MethodPost, "/blob/v1/presign-put", bytes.NewReader(mpBody))
	mpReq.Header.Set("Authorization", "Bearer "+tok1)
	mpRR := httptest.NewRecorder()
	handler.ServeHTTP(mpRR, mpReq)
	if mpRR.Code != http.StatusOK {
		t.Fatalf("multipart presign-put expected 200, got %d", mpRR.Code)
	}
	var mpResp struct {
		Mode       string         `json:"mode"`
		UploadID   string         `json:"upload_id"`
		TotalParts int            `json:"total_parts"`
		PartURLs   map[int]string `json:"part_urls"`
	}
	_ = json.Unmarshal(mpRR.Body.Bytes(), &mpResp)
	if mpResp.Mode != "multipart" || mpResp.TotalParts != 5 || len(mpResp.PartURLs) != 5 {
		t.Fatalf("unexpected multipart response: %+v", mpResp)
	}

	compBody, _ := json.Marshal(map[string]any{
		"blob_id":   mpID,
		"upload_id": mpResp.UploadID,
		"parts": []map[string]any{
			{"part_number": 1, "etag": "\"e1\""},
			{"part_number": 2, "etag": "\"e2\""},
		},
	})
	compReq := httptest.NewRequest(http.MethodPost, "/blob/v1/multipart/complete", bytes.NewReader(compBody))
	compReq.Header.Set("Authorization", "Bearer "+tok1)
	compRR := httptest.NewRecorder()
	handler.ServeHTTP(compRR, compReq)
	if compRR.Code != http.StatusOK {
		t.Fatalf("multipart complete expected 200, got %d: %s", compRR.Code, compRR.Body.String())
	}

	// 4. Presign-get + ownership check
	getReq := httptest.NewRequest(http.MethodGet, "/blob/v1/presign-get/"+mpID, nil)
	getReq.Header.Set("Authorization", "Bearer "+tok1)
	getRR := httptest.NewRecorder()
	handler.ServeHTTP(getRR, getReq)
	if getRR.Code != http.StatusOK {
		t.Fatalf("presign-get expected 200, got %d", getRR.Code)
	}

	forbiddenReq := httptest.NewRequest(http.MethodGet, "/blob/v1/presign-get/"+mpID, nil)
	forbiddenReq.Header.Set("Authorization", "Bearer "+tok2)
	forbiddenRR := httptest.NewRecorder()
	handler.ServeHTTP(forbiddenRR, forbiddenReq)
	if forbiddenRR.Code != http.StatusForbidden {
		t.Fatalf("expected 403 for other user, got %d", forbiddenRR.Code)
	}

	// 5. Legacy /download/{id} redirects to S3 presigned URL
	dlReq := httptest.NewRequest(http.MethodGet, "/download/"+mpID, nil)
	dlReq.Header.Set("Authorization", "Bearer "+tok1)
	dlRR := httptest.NewRecorder()
	handler.ServeHTTP(dlRR, dlReq)
	if dlRR.Code != http.StatusTemporaryRedirect {
		t.Fatalf("expected 307 redirect on /download in s3 mode, got %d", dlRR.Code)
	}

	// 6. Cleanup removes expired objects
	cleanupExpiredS3Blobs(context.Background(), store, 7)
	if store.expiredDeleted == 0 {
		t.Fatalf("expected cleanupExpiredS3Blobs to delete objects")
	}
}
