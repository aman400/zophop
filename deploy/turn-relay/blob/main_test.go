package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"

	"github.com/google/uuid"
)

func newTestConfig(t *testing.T) blobConfig {
	t.Helper()
	return blobConfig{
		DataDir:              t.TempDir(),
		Port:                 "8081",
		AuthToken:            "secret-token",
		AllowUnauthenticated: false,
		MaxSingleUploadBytes: defaultMaxSingleUploadBytes,
		MaxChunkBytes:        defaultMaxChunkBytes,
		MaxTotalChunks:       defaultMaxTotalChunks,
		TTLDays:              defaultTTLDays,
	}
}

func TestAuthRequiredOnAllBlobEndpoints(t *testing.T) {
	cfg := newTestConfig(t)
	handler := newBlobMux(cfg)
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
	cfg := newTestConfig(t)
	handler := newBlobMux(cfg)

	badIDs := []string{
		"..\\..\\etc\\passwd",
		"not-a-uuid",
		"1234",
	}

	for _, id := range badIDs {
		req := httptest.NewRequest(http.MethodGet, "/download/"+id, nil)
		req.Header.Set("Authorization", "Bearer "+cfg.AuthToken)
		rr := httptest.NewRecorder()
		handler.ServeHTTP(rr, req)
		if rr.Code != http.StatusBadRequest {
			t.Fatalf("expected 400 for bad blob id %q, got %d", id, rr.Code)
		}

		statusReq := httptest.NewRequest(http.MethodGet, "/upload/status/"+id, nil)
		statusReq.Header.Set("Authorization", "Bearer "+cfg.AuthToken)
		statusRR := httptest.NewRecorder()
		handler.ServeHTTP(statusRR, statusReq)
		if statusRR.Code != http.StatusBadRequest {
			t.Fatalf("expected 400 for bad status blob id %q, got %d", id, statusRR.Code)
		}
	}

	// Verify direct handler rejection even when http.ServeMux would otherwise canonicalize "../".
	dlReq := httptest.NewRequest(http.MethodGet, "/download/../../etc/passwd", nil)
	dlReq.Header.Set("Authorization", "Bearer "+cfg.AuthToken)
	dlRR := httptest.NewRecorder()
	handleDownload(cfg, dlRR, dlReq)
	if dlRR.Code != http.StatusBadRequest {
		t.Fatalf("expected 400 from handleDownload for dot-dot traversal, got %d", dlRR.Code)
	}

	stReq := httptest.NewRequest(http.MethodGet, "/upload/status/../../etc/passwd", nil)
	stReq.Header.Set("Authorization", "Bearer "+cfg.AuthToken)
	stRR := httptest.NewRecorder()
	handleUploadStatus(cfg, stRR, stReq)
	if stRR.Code != http.StatusBadRequest {
		t.Fatalf("expected 400 from handleUploadStatus for dot-dot traversal, got %d", stRR.Code)
	}
}

func TestChunkedUploadStatusCompleteAndDownload(t *testing.T) {
	cfg := newTestConfig(t)
	handler := newBlobMux(cfg)
	blobID := uuid.New().String()

	part0 := bytes.Repeat([]byte("A"), 1024)
	part1 := bytes.Repeat([]byte("B"), 512)

	for idx, chunk := range [][]byte{part0, part1} {
		req := httptest.NewRequest(http.MethodPost, "/upload/chunk", bytes.NewReader(chunk))
		req.Header.Set("Authorization", "Bearer "+cfg.AuthToken)
		req.Header.Set("X-Blob-ID", blobID)
		req.Header.Set("X-Chunk-Index", strconv.Itoa(idx))
		rr := httptest.NewRecorder()
		handler.ServeHTTP(rr, req)
		if rr.Code != http.StatusOK {
			t.Fatalf("chunk %d upload failed with %d: %s", idx, rr.Code, rr.Body.String())
		}
	}

	statusReq := httptest.NewRequest(http.MethodGet, "/upload/status/"+blobID, nil)
	statusReq.Header.Set("Authorization", "Bearer "+cfg.AuthToken)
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
	compReq.Header.Set("Authorization", "Bearer "+cfg.AuthToken)
	compReq.Header.Set("X-Blob-ID", blobID)
	compReq.Header.Set("X-Total-Chunks", "2")
	compRR := httptest.NewRecorder()
	handler.ServeHTTP(compRR, compReq)
	if compRR.Code != http.StatusOK {
		t.Fatalf("complete failed: %d %s", compRR.Code, compRR.Body.String())
	}

	dlReq := httptest.NewRequest(http.MethodGet, "/download/"+blobID, nil)
	dlReq.Header.Set("Authorization", "Bearer "+cfg.AuthToken)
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
	unlimitedCfg := newTestConfig(t)
	unlimitedCfg.MaxTotalChunks = 0
	unlimitedHandler := newBlobMux(unlimitedCfg)
	blobID := uuid.New().String()

	highIdxReq := httptest.NewRequest(http.MethodPost, "/upload/chunk", bytes.NewReader([]byte("chunk")))
	highIdxReq.Header.Set("Authorization", "Bearer "+unlimitedCfg.AuthToken)
	highIdxReq.Header.Set("X-Blob-ID", blobID)
	highIdxReq.Header.Set("X-Chunk-Index", "50000")
	highIdxRR := httptest.NewRecorder()
	unlimitedHandler.ServeHTTP(highIdxRR, highIdxReq)
	if highIdxRR.Code != http.StatusOK {
		t.Fatalf("expected 200 for high chunk index when MaxTotalChunks=0, got %d: %s", highIdxRR.Code, highIdxRR.Body.String())
	}

	cappedCfg := newTestConfig(t)
	cappedCfg.MaxTotalChunks = 2
	cappedHandler := newBlobMux(cappedCfg)

	capReq := httptest.NewRequest(http.MethodPost, "/upload/chunk", bytes.NewReader([]byte("chunk")))
	capReq.Header.Set("Authorization", "Bearer "+cappedCfg.AuthToken)
	capReq.Header.Set("X-Blob-ID", uuid.New().String())
	capReq.Header.Set("X-Chunk-Index", "2")
	capRR := httptest.NewRecorder()
	cappedHandler.ServeHTTP(capRR, capReq)
	if capRR.Code != http.StatusBadRequest {
		t.Fatalf("expected 400 when chunk index reaches MaxTotalChunks, got %d", capRR.Code)
	}
}
