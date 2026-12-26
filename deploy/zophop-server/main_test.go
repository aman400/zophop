package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strconv"
	"strings"
	"testing"

	"github.com/google/uuid"
)

func newTestBlobMux(t *testing.T) (blobConfig, *MetaStore, string, http.Handler) {
	t.Helper()
	dir := t.TempDir()
	cfg := blobConfig{
		DataDir:              dir,
		Port:                 "8081",
		AllowUnauthenticated: false,
		MaxSingleUploadBytes: defaultMaxSingleUploadBytes,
		MaxChunkBytes:        defaultMaxChunkBytes,
		MaxTotalChunks:       defaultMaxTotalChunks,
		TTLDays:              defaultTTLDays,
		BackupMetaDBPath:     filepath.Join(dir, "backup_meta.db"),
	}
	meta, err := OpenMetaStore(cfg.BackupMetaDBPath)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = meta.Close() })
	u, err := meta.CreateProvisionedUser("blobuser@example.com", "blobuser@example.com", "user", 1024*1024*1024, "")
	if err != nil {
		t.Fatal(err)
	}
	tok, _, err := meta.CreateUserToken(u.ID, "test-device", []string{"blob", "backup"}, 0)
	if err != nil {
		t.Fatal(err)
	}
	return cfg, meta, tok, newBlobMux(cfg, meta)
}

func TestAuthRequiredOnAllBlobEndpoints(t *testing.T) {
	_, _, _, handler := newTestBlobMux(t)
	validID := uuid.New().String()

	cases := []struct {
		method string
		path   string
	}{
		{http.MethodPost, "/upload"},
		{http.MethodPost, "/upload/chunk"},
		{http.MethodPost, "/upload/complete"},
		{http.MethodGet, "/upload/status/" + validID},
		{http.MethodGet, "/download/" + validID},
	}

	for _, tc := range cases {
		req := httptest.NewRequest(tc.method, tc.path, nil)
		rr := httptest.NewRecorder()
		handler.ServeHTTP(rr, req)
		if rr.Code != http.StatusUnauthorized {
			t.Fatalf("%s %s expected 401 without auth, got %d", tc.method, tc.path, rr.Code)
		}
	}
}

func TestInvalidBlobIDRejected(t *testing.T) {
	cfg, meta, tok, handler := newTestBlobMux(t)

	badIDs := []string{
		"..\\..\\etc\\passwd",
		"not-a-uuid",
		"1234",
	}

	for _, id := range badIDs {
		req := httptest.NewRequest(http.MethodGet, "/download/"+id, nil)
		req.Header.Set("Authorization", "Bearer "+tok)
		rr := httptest.NewRecorder()
		handler.ServeHTTP(rr, req)
		if rr.Code != http.StatusBadRequest {
			t.Fatalf("expected 400 for bad blob id %q, got %d", id, rr.Code)
		}

		statusReq := httptest.NewRequest(http.MethodGet, "/upload/status/"+id, nil)
		statusReq.Header.Set("Authorization", "Bearer "+tok)
		statusRR := httptest.NewRecorder()
		handler.ServeHTTP(statusRR, statusReq)
		if statusRR.Code != http.StatusBadRequest {
			t.Fatalf("expected 400 for bad status blob id %q, got %d", id, statusRR.Code)
		}
	}

	// Verify direct handler rejection even when http.ServeMux would otherwise canonicalize "../".
	dlReq := httptest.NewRequest(http.MethodGet, "/download/../../etc/passwd", nil)
	dlReq.Header.Set("Authorization", "Bearer "+tok)
	dlRR := httptest.NewRecorder()
	handleDownload(cfg, meta, dlRR, dlReq)
	if dlRR.Code != http.StatusBadRequest {
		t.Fatalf("expected 400 from handleDownload for dot-dot traversal, got %d", dlRR.Code)
	}

	stReq := httptest.NewRequest(http.MethodGet, "/upload/status/../../etc/passwd", nil)
	stReq.Header.Set("Authorization", "Bearer "+tok)
	stRR := httptest.NewRecorder()
	handleUploadStatus(cfg, meta, stRR, stReq)
	if stRR.Code != http.StatusBadRequest {
		t.Fatalf("expected 400 from handleUploadStatus for dot-dot traversal, got %d", stRR.Code)
	}
}

func TestChunkedUploadStatusCompleteAndDownload(t *testing.T) {
	_, _, tok, handler := newTestBlobMux(t)
	blobID := uuid.New().String()

	part0 := bytes.Repeat([]byte("A"), 1024)
	part1 := bytes.Repeat([]byte("B"), 512)

	for idx, chunk := range [][]byte{part0, part1} {
		req := httptest.NewRequest(http.MethodPost, "/upload/chunk", bytes.NewReader(chunk))
		req.Header.Set("Authorization", "Bearer "+tok)
		req.Header.Set("X-Blob-ID", blobID)
		req.Header.Set("X-Chunk-Index", strconv.Itoa(idx))
		rr := httptest.NewRecorder()
		handler.ServeHTTP(rr, req)
		if rr.Code != http.StatusOK {
			t.Fatalf("chunk %d upload failed with %d: %s", idx, rr.Code, rr.Body.String())
		}
	}

	statusReq := httptest.NewRequest(http.MethodGet, "/upload/status/"+blobID, nil)
	statusReq.Header.Set("Authorization", "Bearer "+tok)
	statusRR := httptest.NewRecorder()
	handler.ServeHTTP(statusRR, statusReq)
	if statusRR.Code != http.StatusOK {
		t.Fatalf("status failed: %d", statusRR.Code)
	}
	var st statusResponse
	if err := json.Unmarshal(statusRR.Body.Bytes(), &st); err != nil {
		t.Fatalf("decode status: %v", err)
	}
	if st.IsComplete || len(st.CompletedChunks) != 2 {
		t.Fatalf("unexpected status before complete: %+v", st)
	}

	compReq := httptest.NewRequest(http.MethodPost, "/upload/complete", strings.NewReader(""))
	compReq.Header.Set("Authorization", "Bearer "+tok)
	compReq.Header.Set("X-Blob-ID", blobID)
	compReq.Header.Set("X-Total-Chunks", "2")
	compRR := httptest.NewRecorder()
	handler.ServeHTTP(compRR, compReq)
	if compRR.Code != http.StatusOK {
		t.Fatalf("complete failed: %d %s", compRR.Code, compRR.Body.String())
	}

	dlReq := httptest.NewRequest(http.MethodGet, "/download/"+blobID, nil)
	dlReq.Header.Set("Authorization", "Bearer "+tok)
	dlRR := httptest.NewRecorder()
	handler.ServeHTTP(dlRR, dlReq)
	if dlRR.Code != http.StatusOK {
		t.Fatalf("download failed: %d", dlRR.Code)
	}
	expected := append(part0, part1...)
	if !bytes.Equal(dlRR.Body.Bytes(), expected) {
		t.Fatalf("downloaded payload mismatch: got %d bytes, want %d", dlRR.Body.Len(), len(expected))
	}
}

func TestUnlimitedAndConfiguredMaxTotalChunks(t *testing.T) {
	unlimitedCfg, unlimitedMeta, tok1, _ := newTestBlobMux(t)
	unlimitedCfg.MaxTotalChunks = 0
	unlimitedHandler := newBlobMux(unlimitedCfg, unlimitedMeta)
	blobID := uuid.New().String()

	highIdxReq := httptest.NewRequest(http.MethodPost, "/upload/chunk", bytes.NewReader([]byte("chunk")))
	highIdxReq.Header.Set("Authorization", "Bearer "+tok1)
	highIdxReq.Header.Set("X-Blob-ID", blobID)
	highIdxReq.Header.Set("X-Chunk-Index", "50000")
	highIdxRR := httptest.NewRecorder()
	unlimitedHandler.ServeHTTP(highIdxRR, highIdxReq)
	if highIdxRR.Code != http.StatusOK {
		t.Fatalf("expected 200 for high chunk index when MaxTotalChunks=0, got %d: %s", highIdxRR.Code, highIdxRR.Body.String())
	}

	cappedCfg, cappedMeta, tok2, _ := newTestBlobMux(t)
	cappedCfg.MaxTotalChunks = 2
	cappedHandler := newBlobMux(cappedCfg, cappedMeta)

	capReq := httptest.NewRequest(http.MethodPost, "/upload/chunk", bytes.NewReader([]byte("chunk")))
	capReq.Header.Set("Authorization", "Bearer "+tok2)
	capReq.Header.Set("X-Blob-ID", uuid.New().String())
	capReq.Header.Set("X-Chunk-Index", "2")
	capRR := httptest.NewRecorder()
	cappedHandler.ServeHTTP(capRR, capReq)
	if capRR.Code != http.StatusBadRequest {
		t.Fatalf("expected 400 when chunk index reaches MaxTotalChunks, got %d", capRR.Code)
	}
}
