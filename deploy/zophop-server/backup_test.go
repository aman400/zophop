package main

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func TestCleanupLoopSkipsBackups(t *testing.T) {
	dir := t.TempDir()
	cfg := blobConfig{
		DataDir: dir,
		TTLDays: 7,
	}

	oldTime := time.Now().Add(-10 * 24 * time.Hour)

	// 1. Expired ephemeral blob in root DataDir -> should be deleted
	ephemeralPath := filepath.Join(dir, "11111111-1111-1111-1111-111111111111")
	if err := os.WriteFile(ephemeralPath, []byte("ephemeral"), 0644); err != nil {
		t.Fatal(err)
	}
	if err := os.Chtimes(ephemeralPath, oldTime, oldTime); err != nil {
		t.Fatal(err)
	}

	// 2. Durable backup object under backups/ -> MUST NOT be deleted
	backupFile := filepath.Join(dir, "backups", "user1", "media", "deadbeef")
	if err := os.MkdirAll(filepath.Dir(backupFile), 0755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(backupFile, []byte("encrypted-media"), 0644); err != nil {
		t.Fatal(err)
	}
	if err := os.Chtimes(backupFile, oldTime, oldTime); err != nil {
		t.Fatal(err)
	}
	if err := os.Chtimes(filepath.Join(dir, "backups"), oldTime, oldTime); err != nil {
		t.Fatal(err)
	}

	// 3. Metadata DB -> MUST NOT be deleted
	metaDB := filepath.Join(dir, "backup_meta.db")
	if err := os.WriteFile(metaDB, []byte("bbolt"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := os.Chtimes(metaDB, oldTime, oldTime); err != nil {
		t.Fatal(err)
	}

	// 4. Server-managed backup master key -> MUST NOT be deleted
	masterKeyFile := filepath.Join(dir, ".backup_master_key")
	if err := os.WriteFile(masterKeyFile, []byte("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="), 0600); err != nil {
		t.Fatal(err)
	}
	if err := os.Chtimes(masterKeyFile, oldTime, oldTime); err != nil {
		t.Fatal(err)
	}

	cleanupExpiredEphemeralFiles(cfg, time.Now())

	if _, err := os.Stat(ephemeralPath); !os.IsNotExist(err) {
		t.Fatalf("expected expired ephemeral file to be deleted")
	}
	if _, err := os.Stat(backupFile); err != nil {
		t.Fatalf("expected backup file to be preserved, got err: %v", err)
	}
	if _, err := os.Stat(metaDB); err != nil {
		t.Fatalf("expected backup_meta.db to be preserved, got err: %v", err)
	}
	if _, err := os.Stat(masterKeyFile); err != nil {
		t.Fatalf("expected .backup_master_key to be preserved, got err: %v", err)
	}
}

func TestBackupServerTokenGateQuotaAndDedup(t *testing.T) {
	dir := t.TempDir()
	cfg := blobConfig{
		DataDir:               dir,
		BackupEnabled:         true,
		BackupStorageBackend:  "local",
		BackupRPID:            "localhost",
		BackupMetaDBPath:      filepath.Join(dir, "backup_meta.db"),
		DefaultUserQuotaBytes: 1000,
	}

	meta, err := OpenMetaStore(cfg.BackupMetaDBPath)
	if err != nil {
		t.Fatal(err)
	}
	defer meta.Close()

	store := &LocalObjectStore{RootDir: dir}
	svc, err := NewBackupService(cfg, store, meta)
	if err != nil {
		t.Fatal(err)
	}
	mux := newBlobMuxWithBackup(cfg, meta, store, svc)

	provisioned, err := meta.CreateProvisionedUser("alice@example.com", "alice@example.com", "user", 1000, "")
	if err != nil {
		t.Fatal(err)
	}
	userToken, tokRec, err := meta.CreateUserToken(provisioned.ID, "Pixel 9", []string{"blob", "backup"}, 0)
	if err != nil {
		t.Fatal(err)
	}

	// 1. Server info requires valid user token
	req := httptest.NewRequest(http.MethodGet, "/backup/v1/server-info", nil)
	rr := httptest.NewRecorder()
	mux.ServeHTTP(rr, req)
	if rr.Code != http.StatusUnauthorized {
		t.Fatalf("expected 401 without user token, got %d", rr.Code)
	}

	req = httptest.NewRequest(http.MethodGet, "/backup/v1/server-info", nil)
	req.Header.Set("X-Server-Token", userToken)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, req)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 with valid user token, got %d", rr.Code)
	}

	// Revoking user token immediately blocks server-info
	if err := meta.RevokeUserToken(provisioned.ID, tokRec.ID); err != nil {
		t.Fatal(err)
	}
	reqRevoked := httptest.NewRequest(http.MethodGet, "/backup/v1/server-info", nil)
	reqRevoked.Header.Set("X-Server-Token", userToken)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, reqRevoked)
	if rr.Code != http.StatusUnauthorized {
		t.Fatalf("expected 401 after token revocation, got %d", rr.Code)
	}

	// 2. Test quota + dedup + snapshot delete with session token
	token, err := meta.CreateSession(provisioned.ID, "full", time.Hour)
	if err != nil {
		t.Fatal(err)
	}

	// Exceed quota (1500 > 1000) -> 507 Insufficient Storage
	presignReq := httptest.NewRequest(http.MethodPost, "/backup/v1/objects/presign-put",
		bytes.NewBufferString(`{"objects":[{"key":"media/abc","size_bytes":1500}]}`))
	presignReq.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, presignReq)
	if rr.Code != http.StatusInsufficientStorage {
		t.Fatalf("expected 507 for quota exceeded, got %d: %s", rr.Code, rr.Body.String())
	}

	// Upload object (400 bytes) via raw endpoint and commit snapshot
	rawPut := httptest.NewRequest(http.MethodPut, "/backup/v1/objects/raw/media/abc", bytes.NewBuffer(make([]byte, 400)))
	rawPut.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, rawPut)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on raw object put, got %d", rr.Code)
	}

	// Add rate-limit / password-login check for handleUserPasswordLogin if needed and upload manifest before commit
	manifestPut := httptest.NewRequest(http.MethodPut, "/backup/v1/objects/raw/manifests/s1.json", bytes.NewBufferString(`{"v":2}`))
	manifestPut.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, manifestPut)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on manifest put, got %d", rr.Code)
	}

	// Negative size_bytes rejected
	negReq := httptest.NewRequest(http.MethodPost, "/backup/v1/objects/presign-put",
		bytes.NewBufferString(`{"objects":[{"key":"media/neg","size_bytes":-500}]}`))
	negReq.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, negReq)
	if rr.Code != http.StatusBadRequest {
		t.Fatalf("expected 400 for negative size_bytes, got %d", rr.Code)
	}

	commitReq := httptest.NewRequest(http.MethodPost, "/backup/v1/snapshots/commit",
		bytes.NewBufferString(`{"kind":"full","manifest_object_key":"manifests/s1.json","objects":[{"object_key":"media/abc","kind":"media","size_bytes":400}],"media_bytes":400,"media_count":1,"workflows_count":3,"credentials_count":2,"preconditions_count":4}`))
	commitReq.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, commitReq)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on commit, got %d: %s", rr.Code, rr.Body.String())
	}
	var snap SnapshotRecord
	if err := json.Unmarshal(rr.Body.Bytes(), &snap); err != nil {
		t.Fatal(err)
	}
	if snap.WorkflowsCount != 3 || snap.CredentialsCount != 2 || snap.PreconditionsCount != 4 {
		t.Fatalf("expected config counts (3, 2, 4), got (%d, %d, %d)", snap.WorkflowsCount, snap.CredentialsCount, snap.PreconditionsCount)
	}

	// Verify dedup: presign-put for media/abc reports it in existing_keys
	presignReq2 := httptest.NewRequest(http.MethodPost, "/backup/v1/objects/presign-put",
		bytes.NewBufferString(`{"objects":[{"key":"media/abc","size_bytes":400},{"key":"media/def","size_bytes":200}]}`))
	presignReq2.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, presignReq2)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on presign-put dedup, got %d", rr.Code)
	}
	var presignResp struct {
		ExistingKeys []string `json:"existing_keys"`
		UploadURLs   []any    `json:"upload_urls"`
	}
	if err := json.Unmarshal(rr.Body.Bytes(), &presignResp); err != nil {
		t.Fatal(err)
	}
	if len(presignResp.ExistingKeys) != 1 || presignResp.ExistingKeys[0] != "media/abc" {
		t.Fatalf("expected media/abc in existing_keys, got %+v", presignResp.ExistingKeys)
	}
	if len(presignResp.UploadURLs) != 1 {
		t.Fatalf("expected 1 upload_url for media/def, got %d", len(presignResp.UploadURLs))
	}

	// Delete snapshot -> reclaims object & resets used_bytes to 0
	delReq := httptest.NewRequest(http.MethodDelete, "/backup/v1/snapshots/"+snap.ID, nil)
	delReq.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, delReq)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on delete snapshot, got %d", rr.Code)
	}
	u, _ := meta.GetUserByID(provisioned.ID)
	if u.UsedBytes != 0 {
		t.Fatalf("expected used_bytes=0 after snapshot delete, got %d", u.UsedBytes)
	}
	exists, _, _ := store.HeadObject(context.Background(), filepath.ToSlash(filepath.Join("backups", provisioned.ID, "media/abc")))
	if exists {
		t.Fatalf("expected unreferenced media object to be deleted from store")
	}
}

func TestP1ServerHardening(t *testing.T) {
	dir := t.TempDir()
	cfg := blobConfig{
		DataDir:               dir,
		BackupEnabled:         true,
		BackupStorageBackend:  "local",
		BackupMetaDBPath:      filepath.Join(dir, "backup_meta.db"),
		DefaultUserQuotaBytes: 10000,
	}
	meta, err := OpenMetaStore(cfg.BackupMetaDBPath)
	if err != nil {
		t.Fatal(err)
	}
	defer meta.Close()

	u, err := meta.CreateProvisionedUser("bob@example.com", "bob@example.com", "user", 10000, "")
	if err != nil {
		t.Fatal(err)
	}

	// OTP locks out after 5 failed attempts
	if err := meta.SaveEmailOTP(EmailOTPRecord{
		UserID: u.ID, Email: "bob@example.com", Code: "123456", Purpose: "verify",
		ExpiresAt: time.Now().Add(10 * time.Minute).Unix(),
	}); err != nil {
		t.Fatal(err)
	}
	for i := 0; i < 5; i++ {
		if _, err := meta.VerifyEmailOTP(u.ID, "verify", "000000"); err == nil {
			t.Fatalf("expected failure on wrong OTP attempt %d", i)
		}
	}
	if _, err := meta.VerifyEmailOTP(u.ID, "verify", "123456"); err == nil {
		t.Fatalf("expected OTP to be invalidated after 5 failed attempts")
	}

	// Suspending user revokes active sessions and blocks GetSession
	sessTok, err := meta.CreateSession(u.ID, "full", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	suspended := "suspended"
	if _, err := meta.UpdateUserAdmin(u.ID, nil, &suspended, nil, nil, nil); err != nil {
		t.Fatal(err)
	}
	if _, err := meta.GetSession(sessTok); err == nil {
		t.Fatalf("expected session to be invalidated after suspension")
	}

	// CRLF email injection rejected
	if _, err := validateEmailAddress("victim@example.com\r\nBcc: evil@example.com"); err == nil {
		t.Fatalf("expected CRLF email to be rejected")
	}
}

func TestAdminDashboardAndDeviceRevocation(t *testing.T) {
	dir := t.TempDir()
	cfg := blobConfig{
		DataDir:               dir,
		BackupEnabled:         true,
		BackupStorageBackend:  "local",
		BackupRPID:            "localhost",
		BackupMetaDBPath:      filepath.Join(dir, "backup_meta.db"),
		DefaultUserQuotaBytes: 5000,
		AdminEmail:            "admin@example.com",
		AdminPassword:         "super-secret-admin-pass",
	}
	meta, err := OpenMetaStore(cfg.BackupMetaDBPath)
	if err != nil {
		t.Fatal(err)
	}
	defer meta.Close()
	if err := bootstrapAdminFromEnv(meta, cfg); err != nil {
		t.Fatal(err)
	}
	store := &LocalObjectStore{RootDir: dir}
	svc, err := NewBackupService(cfg, store, meta)
	if err != nil {
		t.Fatal(err)
	}
	mux := newBlobMuxWithBackup(cfg, meta, store, svc)

	// Admin login with remember=true sets persistent SameSite=Lax cookie
	loginReq := httptest.NewRequest(http.MethodPost, "/api/admin/v1/login",
		bytes.NewBufferString(`{"email":"admin@example.com","password":"super-secret-admin-pass","remember":true}`))
	rr := httptest.NewRecorder()
	mux.ServeHTTP(rr, loginReq)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on admin login, got %d: %s", rr.Code, rr.Body.String())
	}
	cookies := rr.Result().Cookies()
	if len(cookies) == 0 {
		t.Fatalf("expected session cookie on admin login")
	}
	if cookies[0].SameSite != http.SameSiteLaxMode {
		t.Fatalf("expected SameSite=Lax cookie, got %v", cookies[0].SameSite)
	}
	if cookies[0].MaxAge < int((29*24*time.Hour).Seconds()) {
		t.Fatalf("expected 30-day MaxAge when remember=true, got %d", cookies[0].MaxAge)
	}
	csrf := sha256Hex(cookies[0].Value)[:24]

	// Admin page renders Tailwind template
	pageReq := httptest.NewRequest(http.MethodGet, "/admin", nil)
	pageReq.AddCookie(cookies[0])
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, pageReq)
	if rr.Code != http.StatusOK || !bytes.Contains(rr.Body.Bytes(), []byte("ZopHop Console")) {
		t.Fatalf("expected admin dashboard HTML, got %d", rr.Code)
	}

	// Admin provisions user + token
	createReq := httptest.NewRequest(http.MethodPost, "/api/admin/v1/users",
		bytes.NewBufferString(`{"email":"bob@example.com","quota_bytes":2048,"generate_token":true,"token_label":"MacBook"}`))
	createReq.AddCookie(cookies[0])
	createReq.Header.Set("X-CSRF-Token", csrf)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, createReq)
	if rr.Code != http.StatusCreated {
		t.Fatalf("expected 201 on admin user create, got %d: %s", rr.Code, rr.Body.String())
	}
	var created struct {
		User           UserRecord `json:"user"`
		PlaintextToken string     `json:"plaintext_token"`
	}
	if err := json.Unmarshal(rr.Body.Bytes(), &created); err != nil {
		t.Fatal(err)
	}
	if created.PlaintextToken == "" {
		t.Fatalf("expected plaintext_token on user creation")
	}

	// Client reports linked device heartbeat using user token
	hbReq := httptest.NewRequest(http.MethodPut, "/backup/v1/devices/heartbeat",
		bytes.NewBufferString(`{"device_id":"dev-1","device_name":"Bob Mac","platform":"macos","spki_fingerprint":"sha256/abc"}`))
	hbReq.Header.Set("X-Server-Token", created.PlaintextToken)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, hbReq)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on device heartbeat, got %d: %s", rr.Code, rr.Body.String())
	}

	// Admin revokes linked device -> also revokes its token
	revReq := httptest.NewRequest(http.MethodDelete, "/api/admin/v1/users/"+created.User.ID+"/devices/dev-1", nil)
	revReq.AddCookie(cookies[0])
	revReq.Header.Set("X-CSRF-Token", csrf)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, revReq)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on device revoke, got %d", rr.Code)
	}

	infoReq := httptest.NewRequest(http.MethodGet, "/backup/v1/server-info", nil)
	infoReq.Header.Set("X-Server-Token", created.PlaintextToken)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, infoReq)
	if rr.Code != http.StatusUnauthorized {
		t.Fatalf("expected 401 after linked device revocation, got %d", rr.Code)
	}

	// Admin generates password reset link for user
	prReq := httptest.NewRequest(http.MethodPost, "/api/admin/v1/users/"+created.User.ID+"/password-reset", nil)
	prReq.AddCookie(cookies[0])
	prReq.Header.Set("X-CSRF-Token", csrf)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, prReq)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on password-reset, got %d: %s", rr.Code, rr.Body.String())
	}
	var prResp struct {
		ResetURL string `json:"reset_url"`
	}
	if err := json.Unmarshal(rr.Body.Bytes(), &prResp); err != nil {
		t.Fatal(err)
	}
	parts := bytes.Split([]byte(prResp.ResetURL), []byte("?token="))
	if len(parts) != 2 {
		t.Fatalf("unexpected reset_url: %s", prResp.ResetURL)
	}
	resetToken := string(parts[1])

	// User consumes reset token to set password
	setPwdReq := httptest.NewRequest(http.MethodPost, "/api/account/v1/password/reset",
		bytes.NewBufferString(`{"token":"`+resetToken+`","password":"bob-new-password-123"}`))
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, setPwdReq)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on password reset, got %d: %s", rr.Code, rr.Body.String())
	}

	// User logs in with email + new password
	userLoginReq := httptest.NewRequest(http.MethodPost, "/api/account/v1/auth/password",
		bytes.NewBufferString(`{"email":"bob@example.com","password":"bob-new-password-123"}`))
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, userLoginReq)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on user password login, got %d: %s", rr.Code, rr.Body.String())
	}
	userCookies := rr.Result().Cookies()
	if len(userCookies) == 0 {
		t.Fatalf("expected user session cookie")
	}
	if userCookies[0].SameSite != http.SameSiteLaxMode {
		t.Fatalf("expected SameSite=Lax user cookie, got %v", userCookies[0].SameSite)
	}

	// Logout without CSRF token is rejected (403)
	logoutNoCSRF := httptest.NewRequest(http.MethodPost, "/api/account/v1/logout", nil)
	logoutNoCSRF.AddCookie(userCookies[0])
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, logoutNoCSRF)
	if rr.Code != http.StatusForbidden {
		t.Fatalf("expected 403 on logout without CSRF token, got %d", rr.Code)
	}

	// Logout with valid CSRF token deletes the server-side session from bbolt
	logoutReq := httptest.NewRequest(http.MethodPost, "/api/account/v1/logout", nil)
	logoutReq.AddCookie(userCookies[0])
	logoutReq.Header.Set("X-CSRF-Token", sha256Hex(userCookies[0].Value)[:24])
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, logoutReq)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200 on logout, got %d", rr.Code)
	}
	if _, err := meta.GetSession(userCookies[0].Value); err == nil {
		t.Fatalf("expected server-side session to be deleted after logout")
	}

	// Sliding renewal extends session expiry when less than half TTL remains
	shortTok, err := meta.CreateSession(created.User.ID, "account", time.Second*2)
	if err != nil {
		t.Fatal(err)
	}
	if err := meta.ExtendSession(shortTok, 24*time.Hour); err != nil {
		t.Fatalf("expected ExtendSession to succeed, got %v", err)
	}
	extended, err := meta.GetSession(shortTok)
	if err != nil {
		t.Fatalf("expected extended session to exist, got %v", err)
	}
	if time.Until(time.Unix(extended.ExpiresAt, 0)) < 23*time.Hour {
		t.Fatalf("expected extended ExpiresAt ~24h from now, got %v", time.Unix(extended.ExpiresAt, 0))
	}
}

func TestHybridEnvelopeServerManagedAndPassphraseSwitch(t *testing.T) {
	dir := t.TempDir()
	cfg := blobConfig{
		DataDir:              dir,
		BackupEnabled:        true,
		BackupStorageBackend: "local",
		BackupMetaDBPath:     filepath.Join(dir, "backup_meta.db"),
	}
	meta, err := OpenMetaStore(cfg.BackupMetaDBPath)
	if err != nil {
		t.Fatal(err)
	}
	defer meta.Close()

	store := &LocalObjectStore{RootDir: dir}
	svc, err := NewBackupService(cfg, store, meta)
	if err != nil {
		t.Fatal(err)
	}
	mux := newBlobMuxWithBackup(cfg, meta, store, svc)

	user, err := meta.CreateProvisionedUser("hybrid@example.com", "hybrid@example.com", "user", 1024*1024, "")
	if err != nil {
		t.Fatal(err)
	}
	token, _, err := meta.CreateUserToken(user.ID, "Android", []string{"backup"}, 0)
	if err != nil {
		t.Fatal(err)
	}

	// 1. Verify server-info advertises server_managed_keys_enabled
	req := httptest.NewRequest(http.MethodGet, "/backup/v1/server-info", nil)
	req.Header.Set("X-Server-Token", token)
	rr := httptest.NewRecorder()
	mux.ServeHTTP(rr, req)
	if rr.Code != http.StatusOK {
		t.Fatalf("server-info failed: %d %s", rr.Code, rr.Body.String())
	}
	var info map[string]any
	if err := json.Unmarshal(rr.Body.Bytes(), &info); err != nil {
		t.Fatal(err)
	}
	if info["server_managed_keys_enabled"] != true {
		t.Fatalf("expected server_managed_keys_enabled=true, got %v", info["server_managed_keys_enabled"])
	}

	// 2. Save server_managed envelope with a 32-byte BRK
	brkB64 := "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
	putBody := `{"version":0,"key_mode":"server_managed","envelope_json":"{\"version\":1,\"slots\":[]}","server_brk_base64":"` + brkB64 + `"}`
	req = httptest.NewRequest(http.MethodPut, "/backup/v1/envelope", bytes.NewBufferString(putBody))
	req.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, req)
	if rr.Code != http.StatusOK {
		t.Fatalf("put server_managed envelope failed: %d %s", rr.Code, rr.Body.String())
	}

	// 3. GET returns key_mode=server_managed and matching server_brk_base64
	req = httptest.NewRequest(http.MethodGet, "/backup/v1/envelope", nil)
	req.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, req)
	if rr.Code != http.StatusOK {
		t.Fatalf("get envelope failed: %d %s", rr.Code, rr.Body.String())
	}
	var envResp map[string]any
	if err := json.Unmarshal(rr.Body.Bytes(), &envResp); err != nil {
		t.Fatal(err)
	}
	if envResp["key_mode"] != "server_managed" || envResp["server_brk_base64"] != brkB64 {
		t.Fatalf("unexpected server_managed envelope response: %v", envResp)
	}

	// 4. Switch to passphrase mode -> server key must be deleted
	putBody = `{"version":1,"key_mode":"passphrase","envelope_json":"{\"version\":1,\"slots\":[{\"slotId\":\"recovery\"}]}"}`
	req = httptest.NewRequest(http.MethodPut, "/backup/v1/envelope", bytes.NewBufferString(putBody))
	req.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, req)
	if rr.Code != http.StatusOK {
		t.Fatalf("switch to passphrase failed: %d %s", rr.Code, rr.Body.String())
	}

	req = httptest.NewRequest(http.MethodGet, "/backup/v1/envelope", nil)
	req.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, req)
	envResp = map[string]any{}
	if err := json.Unmarshal(rr.Body.Bytes(), &envResp); err != nil {
		t.Fatal(err)
	}
	if envResp["key_mode"] != "passphrase" {
		t.Fatalf("expected key_mode=passphrase, got %v", envResp["key_mode"])
	}
	if _, hasBrk := envResp["server_brk_base64"]; hasBrk {
		t.Fatalf("expected server_brk_base64 to be omitted in passphrase mode")
	}
	if _, err := meta.GetServerWrappedKey(user.ID); err != ErrNotFound {
		t.Fatalf("expected server wrapped key to be deleted, got err=%v", err)
	}

	// 5. Wrong version returns 409 Conflict
	putBody = `{"version":1,"key_mode":"server_managed","envelope_json":"{}","server_brk_base64":"` + brkB64 + `"}`
	req = httptest.NewRequest(http.MethodPut, "/backup/v1/envelope", bytes.NewBufferString(putBody))
	req.Header.Set("Authorization", "Bearer "+token)
	rr = httptest.NewRecorder()
	mux.ServeHTTP(rr, req)
	if rr.Code != http.StatusConflict {
		t.Fatalf("expected 409 on stale version, got %d", rr.Code)
	}
}

func TestListSnapshotsPagination(t *testing.T) {
	dir := t.TempDir()
	meta, err := OpenMetaStore(filepath.Join(dir, "meta.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer meta.Close()

	user, err := meta.CreateProvisionedUser("pager@example.com", "pager@example.com", "user", 10*1024*1024, "")
	if err != nil {
		t.Fatal(err)
	}
	token, err := meta.CreateSession(user.ID, "sess", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	sess := &SessionRecord{UserID: user.ID}

	svc := &BackupService{meta: meta}
	for i := 1; i <= 5; i++ {
		if _, err := meta.CommitSnapshot(SnapshotRecord{
			ID:           fmt.Sprintf("snap_%d", i),
			UserID:       user.ID,
			Kind:         "full",
			MessageCount: i * 10,
		}, nil); err != nil {
			t.Fatal(err)
		}
	}

	req := httptest.NewRequest(http.MethodGet, "/backup/v1/snapshots?page=2&page_size=2", nil)
	req.Header.Set("Authorization", "Bearer "+token)
	rr := httptest.NewRecorder()
	svc.handleListSnapshots(rr, req, sess)
	if rr.Code != http.StatusOK {
		t.Fatalf("expected 200, got %d: %s", rr.Code, rr.Body.String())
	}
	var resp struct {
		Snapshots  []SnapshotRecord `json:"snapshots"`
		Total      int              `json:"total"`
		Page       int              `json:"page"`
		PageSize   int              `json:"page_size"`
		TotalPages int              `json:"total_pages"`
		HasMore    bool             `json:"has_more"`
	}
	if err := json.Unmarshal(rr.Body.Bytes(), &resp); err != nil {
		t.Fatal(err)
	}
	if resp.Total != 5 || resp.Page != 2 || resp.PageSize != 2 || resp.TotalPages != 3 || !resp.HasMore || len(resp.Snapshots) != 2 {
		t.Fatalf("unexpected pagination response: %+v", resp)
	}
	// Newest-first by ID tie-breaker (same second CreatedAt): snap_5, snap_4 | snap_3, snap_2 | snap_1
	if resp.Snapshots[0].ID != "snap_3" || resp.Snapshots[1].ID != "snap_2" {
		t.Fatalf("expected [snap_3 snap_2], got [%s %s]", resp.Snapshots[0].ID, resp.Snapshots[1].ID)
	}

	// Out-of-range page clamps to last page
	req = httptest.NewRequest(http.MethodGet, "/backup/v1/snapshots?page=99&page_size=2", nil)
	rr = httptest.NewRecorder()
	svc.handleListSnapshots(rr, req, sess)
	if err := json.Unmarshal(rr.Body.Bytes(), &resp); err != nil {
		t.Fatal(err)
	}
	if resp.Page != 3 || resp.HasMore || len(resp.Snapshots) != 1 || resp.Snapshots[0].ID != "snap_1" {
		t.Fatalf("unexpected clamped page response: %+v", resp)
	}
}


