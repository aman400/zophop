package main

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"math/big"
	"net/http"
	"net/smtp"
	"os"
	"path/filepath"
	"strings"
	"time"

	"golang.org/x/crypto/bcrypt"
)

type BackupService struct {
	cfg       blobConfig
	store     ObjectStore
	meta      *MetaStore
	masterKey []byte
}

func loadOrCreateBackupMasterKey(cfg blobConfig) ([]byte, error) {
	if raw := strings.TrimSpace(cfg.BackupMasterKey); raw != "" {
		if b, err := base64.StdEncoding.DecodeString(raw); err == nil && len(b) == 32 {
			return b, nil
		}
		if b, err := hex.DecodeString(raw); err == nil && len(b) == 32 {
			return b, nil
		}
		sum := sha256.Sum256([]byte(raw))
		return sum[:], nil
	}
	keyDir := cfg.DataDir
	if keyDir == "" {
		keyDir = filepath.Dir(cfg.BackupMetaDBPath)
	}
	if keyDir == "" {
		keyDir = "."
	}
	keyPath := filepath.Join(keyDir, ".backup_master_key")
	if existing, err := os.ReadFile(keyPath); err == nil {
		trimmed := strings.TrimSpace(string(existing))
		if b, err := base64.StdEncoding.DecodeString(trimmed); err == nil && len(b) == 32 {
			return b, nil
		}
		if len(existing) == 32 {
			return existing, nil
		}
		return nil, fmt.Errorf("invalid backup master key in %s", keyPath)
	}
	key := make([]byte, 32)
	if _, err := rand.Read(key); err != nil {
		return nil, err
	}
	if err := os.MkdirAll(keyDir, 0700); err != nil {
		return nil, err
	}
	if err := os.WriteFile(keyPath, []byte(base64.StdEncoding.EncodeToString(key)), 0600); err != nil {
		return nil, err
	}
	log.Printf("[backup] generated server master key at %s (set BACKUP_MASTER_KEY to manage externally)", keyPath)
	return key, nil
}

func (b *BackupService) encryptServerBrk(userID string, brk []byte) ([]byte, error) {
	block, err := aes.NewCipher(b.masterKey)
	if err != nil {
		return nil, err
	}
	gcm, err := cipher.NewGCM(block)
	if err != nil {
		return nil, err
	}
	nonce := make([]byte, gcm.NonceSize())
	if _, err := rand.Read(nonce); err != nil {
		return nil, err
	}
	aad := []byte("zophop-srv-brk-v1:" + userID)
	ct := gcm.Seal(nil, nonce, brk, aad)
	return append(nonce, ct...), nil
}

func (b *BackupService) decryptServerBrk(userID string, packed []byte) ([]byte, error) {
	block, err := aes.NewCipher(b.masterKey)
	if err != nil {
		return nil, err
	}
	gcm, err := cipher.NewGCM(block)
	if err != nil {
		return nil, err
	}
	ns := gcm.NonceSize()
	if len(packed) <= ns {
		return nil, errors.New("corrupt wrapped server key")
	}
	aad := []byte("zophop-srv-brk-v1:" + userID)
	return gcm.Open(nil, packed[:ns], packed[ns:], aad)
}

func NewBackupService(cfg blobConfig, store ObjectStore, meta *MetaStore) (*BackupService, error) {
	masterKey, err := loadOrCreateBackupMasterKey(cfg)
	if err != nil {
		return nil, err
	}
	return &BackupService{
		cfg:       cfg,
		store:     store,
		meta:      meta,
		masterKey: masterKey,
	}, nil
}

func (b *BackupService) RegisterRoutes(mux *http.ServeMux) {
	mux.HandleFunc("/backup/v1/server-info", b.handleServerInfo)
	mux.HandleFunc("/backup/v1/auth/password", b.handlePasswordLogin)
	mux.HandleFunc("/backup/v1/auth/recover/email/set", b.requireAuth(b.handleSetRecoveryEmail))
	mux.HandleFunc("/backup/v1/auth/recover/email/verify", b.requireAuth(b.handleVerifyRecoveryEmail))
	mux.HandleFunc("/backup/v1/auth/recover/email/begin", b.handleRecoverEmailBegin)
	mux.HandleFunc("/backup/v1/auth/recover/email/finish", b.handleRecoverEmailFinish)

	mux.HandleFunc("/backup/v1/envelope", b.requireAuth(b.handleEnvelope))
	mux.HandleFunc("/backup/v1/objects/presign-put", b.requireAuth(b.handlePresignPut))
	mux.HandleFunc("/backup/v1/objects/presign-get", b.requireAuth(b.handlePresignGet))
	mux.HandleFunc("/backup/v1/objects/raw/", b.requireAuth(b.handleRawObject))
	mux.HandleFunc("/backup/v1/snapshots/commit", b.requireAuth(b.handleCommitSnapshot))
	mux.HandleFunc("/backup/v1/snapshots", b.requireAuth(b.handleListSnapshots))
	mux.HandleFunc("/backup/v1/snapshots/", b.requireAuth(b.handleDeleteSnapshot))
	mux.HandleFunc("/backup/v1/usage", b.requireAuth(b.handleUsage))
	mux.HandleFunc("/backup/v1/devices/heartbeat", b.handleDeviceHeartbeat)
}

func (b *BackupService) authenticateBackupToken(r *http.Request) (*UserTokenRecord, *UserRecord, bool) {
	token := strings.TrimSpace(r.Header.Get("X-Server-Token"))
	if token == "" {
		auth := strings.TrimSpace(r.Header.Get("Authorization"))
		if strings.HasPrefix(auth, "Server ") {
			token = strings.TrimSpace(strings.TrimPrefix(auth, "Server "))
		} else if strings.HasPrefix(auth, "Bearer ") {
			token = strings.TrimSpace(strings.TrimPrefix(auth, "Bearer "))
		}
	}
	if token == "" {
		return nil, nil, false
	}
	tok, user, err := b.meta.AuthenticateUserToken(token, "backup")
	if err != nil {
		return nil, nil, false
	}
	return tok, user, true
}

func (b *BackupService) requireAuth(next func(w http.ResponseWriter, r *http.Request, session *SessionRecord)) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		auth := strings.TrimSpace(r.Header.Get("Authorization"))
		if strings.HasPrefix(auth, "Bearer ") {
			token := strings.TrimSpace(strings.TrimPrefix(auth, "Bearer "))
			if sess, err := b.meta.GetSession(token); err == nil {
				next(w, r, sess)
				return
			}
			if tok, user, err := b.meta.AuthenticateUserToken(token, "backup"); err == nil {
				next(w, r, &SessionRecord{Token: tok.ID, UserID: user.ID, Scope: "full"})
				return
			}
		}
		if tok, user, ok := b.authenticateBackupToken(r); ok {
			next(w, r, &SessionRecord{Token: tok.ID, UserID: user.ID, Scope: "full"})
			return
		}
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
	}
}

func writeJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

func (b *BackupService) handleServerInfo(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	_, user, ok := b.authenticateBackupToken(r)
	if !ok {
		http.Error(w, "Invalid or revoked user token", http.StatusUnauthorized)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"storage_backend":             b.store.BackendName(),
		"default_user_quota_bytes":    b.cfg.DefaultUserQuotaBytes,
		"smtp_recovery_enabled":       b.cfg.SMTPHost != "",
		"server_managed_keys_enabled": true,
		"user_id":                     user.ID,
		"handle":                      user.Handle,
		"email":                       user.RecoveryEmail,
		"quota_bytes":                 user.QuotaBytes,
		"used_bytes":                  user.UsedBytes,
	})
}

func (b *BackupService) handlePasswordLogin(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	_, user, ok := b.authenticateBackupToken(r)
	if !ok {
		http.Error(w, "Invalid or revoked user token", http.StatusUnauthorized)
		return
	}
	var req struct {
		Password string `json:"password"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	if user.PasswordHash == "" || bcrypt.CompareHashAndPassword([]byte(user.PasswordHash), []byte(req.Password)) != nil {
		http.Error(w, "Invalid password", http.StatusUnauthorized)
		return
	}
	sessionToken, err := b.meta.CreateSession(user.ID, "full", 24*time.Hour)
	if err != nil {
		http.Error(w, "Failed to create session", http.StatusInternalServerError)
		return
	}
	b.meta.AppendAuditLog(AuditLogRecord{
		ActorType:    "user",
		ActorID:      user.ID,
		Action:       "backup.login.password",
		TargetUserID: user.ID,
		IP:           clientIP(r),
	})
	writeJSON(w, http.StatusOK, map[string]any{
		"user_id":       user.ID,
		"handle":        user.Handle,
		"session_token": sessionToken,
		"quota_bytes":   user.QuotaBytes,
	})
}

func generateOTPCode() string {
	n, err := rand.Int(rand.Reader, big.NewInt(1000000))
	if err != nil {
		return "000000"
	}
	return fmt.Sprintf("%06d", n.Int64())
}

func sendRecoveryEmail(cfg blobConfig, toEmail, subject, body string) error {
	if cfg.SMTPHost == "" {
		return fmt.Errorf("SMTP is not configured on this server")
	}
	port := cfg.SMTPPort
	if port == "" {
		port = "587"
	}
	from := cfg.SMTPFrom
	if from == "" {
		from = cfg.SMTPUser
	}
	msg := fmt.Sprintf("From: %s\r\nTo: %s\r\nSubject: %s\r\n\r\n%s\r\n", from, toEmail, subject, body)
	var auth smtp.Auth
	if cfg.SMTPUser != "" {
		auth = smtp.PlainAuth("", cfg.SMTPUser, cfg.SMTPPass, cfg.SMTPHost)
	}
	return smtp.SendMail(cfg.SMTPHost+":"+port, auth, from, []string{toEmail}, []byte(msg))
}

func (b *BackupService) handleSetRecoveryEmail(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		Email string `json:"email"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil || !strings.Contains(req.Email, "@") {
		http.Error(w, "Valid email required", http.StatusBadRequest)
		return
	}
	code := generateOTPCode()
	if err := sendRecoveryEmail(b.cfg, req.Email, "ZopHop Backup Recovery Verification", "Your verification code is: "+code); err != nil {
		http.Error(w, "Failed to send email: "+err.Error(), http.StatusBadGateway)
		return
	}
	_ = b.meta.SetUserRecoveryEmail(sess.UserID, req.Email, false)
	_ = b.meta.SaveEmailOTP(EmailOTPRecord{
		UserID:    sess.UserID,
		Email:     strings.TrimSpace(req.Email),
		Code:      code,
		Purpose:   "verify",
		ExpiresAt: time.Now().Add(10 * time.Minute).Unix(),
	})
	writeJSON(w, http.StatusOK, map[string]any{"sent": true})
}

func (b *BackupService) handleVerifyRecoveryEmail(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		Code string `json:"code"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	rec, err := b.meta.VerifyEmailOTP(sess.UserID, "verify", req.Code)
	if err != nil {
		http.Error(w, "Invalid or expired code", http.StatusBadRequest)
		return
	}
	_ = b.meta.SetUserRecoveryEmail(sess.UserID, rec.Email, true)
	writeJSON(w, http.StatusOK, map[string]any{"verified": true})
}

func (b *BackupService) handleRecoverEmailBegin(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	_, tokenUser, ok := b.authenticateBackupToken(r)
	if !ok {
		http.Error(w, "Invalid or revoked user token", http.StatusUnauthorized)
		return
	}
	var req struct {
		Handle string `json:"handle"`
	}
	_ = json.NewDecoder(r.Body).Decode(&req)
	user := tokenUser
	if strings.TrimSpace(req.Handle) != "" && !strings.EqualFold(strings.TrimSpace(req.Handle), tokenUser.Handle) && !strings.EqualFold(strings.TrimSpace(req.Handle), tokenUser.RecoveryEmail) {
		http.Error(w, "Token does not match requested account", http.StatusForbidden)
		return
	}
	if !user.EmailVerified || user.RecoveryEmail == "" {
		http.Error(w, "No verified recovery email for account", http.StatusNotFound)
		return
	}
	code := generateOTPCode()
	if err := sendRecoveryEmail(b.cfg, user.RecoveryEmail, "ZopHop Account Recovery Code", "Your account recovery code is: "+code); err != nil {
		http.Error(w, "Failed to send recovery email", http.StatusBadGateway)
		return
	}
	_ = b.meta.SaveEmailOTP(EmailOTPRecord{
		UserID:    user.ID,
		Email:     user.RecoveryEmail,
		Code:      code,
		Purpose:   "recover",
		ExpiresAt: time.Now().Add(10 * time.Minute).Unix(),
	})
	writeJSON(w, http.StatusOK, map[string]any{"sent": true})
}

func (b *BackupService) handleRecoverEmailFinish(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	_, user, ok := b.authenticateBackupToken(r)
	if !ok {
		http.Error(w, "Invalid or revoked user token", http.StatusUnauthorized)
		return
	}
	var req struct {
		Handle string `json:"handle"`
		Code   string `json:"code"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	if strings.TrimSpace(req.Handle) != "" && !strings.EqualFold(strings.TrimSpace(req.Handle), user.Handle) && !strings.EqualFold(strings.TrimSpace(req.Handle), user.RecoveryEmail) {
		http.Error(w, "Token does not match requested account", http.StatusForbidden)
		return
	}
	if _, err := b.meta.VerifyEmailOTP(user.ID, "recover", req.Code); err != nil {
		http.Error(w, "Invalid or expired recovery code", http.StatusUnauthorized)
		return
	}
	sessionToken, err := b.meta.CreateSession(user.ID, "full", 30*time.Minute)
	if err != nil {
		http.Error(w, "Failed to create session", http.StatusInternalServerError)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"user_id":       user.ID,
		"session_token": sessionToken,
	})
}

func (b *BackupService) handleEnvelope(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	switch r.Method {
	case http.MethodGet:
		env, err := b.meta.GetEnvelope(sess.UserID)
		if err != nil {
			http.Error(w, "Envelope not found", http.StatusNotFound)
			return
		}
		keyMode := strings.TrimSpace(env.KeyMode)
		if keyMode == "" {
			keyMode = KeyModePassphrase
		}
		resp := map[string]any{
			"user_id":       env.UserID,
			"version":       env.Version,
			"key_mode":      keyMode,
			"envelope_json": env.EnvelopeJSON,
			"updated_at":    env.UpdatedAt,
		}
		if keyMode == KeyModeServerManaged {
			wrapped, err := b.meta.GetServerWrappedKey(sess.UserID)
			if err != nil {
				http.Error(w, "Server-managed key not found", http.StatusInternalServerError)
				return
			}
			brk, err := b.decryptServerBrk(sess.UserID, wrapped)
			if err != nil {
				http.Error(w, "Failed to decrypt server-managed key", http.StatusInternalServerError)
				return
			}
			resp["server_brk_base64"] = base64.StdEncoding.EncodeToString(brk)
			for i := range brk {
				brk[i] = 0
			}
		}
		writeJSON(w, http.StatusOK, resp)
	case http.MethodPut:
		var req struct {
			Version         int    `json:"version"`
			KeyMode         string `json:"key_mode"`
			EnvelopeJSON    string `json:"envelope_json"`
			ServerBrkBase64 string `json:"server_brk_base64"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			http.Error(w, "Invalid JSON", http.StatusBadRequest)
			return
		}
		keyMode := strings.TrimSpace(strings.ToLower(req.KeyMode))
		if keyMode == "" {
			keyMode = KeyModePassphrase
		}
		if keyMode != KeyModePassphrase && keyMode != KeyModeServerManaged {
			http.Error(w, "Invalid key_mode", http.StatusBadRequest)
			return
		}
		var wrapped []byte
		if keyMode == KeyModeServerManaged {
			brk, err := base64.StdEncoding.DecodeString(strings.TrimSpace(req.ServerBrkBase64))
			if err != nil || len(brk) != 32 {
				http.Error(w, "server_brk_base64 must decode to 32 bytes for server_managed mode", http.StatusBadRequest)
				return
			}
			wrapped, err = b.encryptServerBrk(sess.UserID, brk)
			for i := range brk {
				brk[i] = 0
			}
			if err != nil {
				http.Error(w, "Failed to protect server-managed key", http.StatusInternalServerError)
				return
			}
		}
		updated, err := b.meta.PutEnvelopeWithMode(sess.UserID, keyMode, req.EnvelopeJSON, req.Version, wrapped)
		if err != nil {
			if errors.Is(err, ErrVersionConflict) {
				http.Error(w, "Envelope version conflict", http.StatusConflict)
			} else {
				http.Error(w, "Failed to save envelope", http.StatusInternalServerError)
			}
			return
		}
		log.Printf("[backup] envelope updated user=%s version=%d mode=%s", sess.UserID, updated.Version, updated.KeyMode)
		writeJSON(w, http.StatusOK, updated)
	default:
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
	}
}

func userObjectKey(userID, relKey string) (string, error) {
	clean, err := sanitizeObjectKey(relKey)
	if err != nil {
		return "", err
	}
	return filepath.ToSlash(filepath.Join("backups", userID, clean)), nil
}

func (b *BackupService) handlePresignPut(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		Objects []struct {
			Key       string `json:"key"`
			SizeBytes int64  `json:"size_bytes"`
		} `json:"objects"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}

	var neededBytes int64
	type putTarget struct {
		Key        string `json:"key"`
		URL        string `json:"url"`
		UseRawPath bool   `json:"use_raw_path"`
	}
	existing := []string{}
	targets := []putTarget{}

	for _, item := range req.Objects {
		fullKey, err := userObjectKey(sess.UserID, item.Key)
		if err != nil {
			http.Error(w, "Invalid object key", http.StatusBadRequest)
			return
		}
		if b.meta.HasObject(sess.UserID, fullKey) {
			if ok, _, _ := b.store.HeadObject(r.Context(), fullKey); ok {
				existing = append(existing, item.Key)
				continue
			}
		}
		neededBytes += item.SizeBytes
	}

	if err := b.meta.CheckQuotaAvailable(sess.UserID, neededBytes); err != nil {
		http.Error(w, "Quota exceeded", http.StatusInsufficientStorage)
		return
	}

	existingSet := make(map[string]bool, len(existing))
	for _, k := range existing {
		existingSet[k] = true
	}

	for _, item := range req.Objects {
		if existingSet[item.Key] {
			continue
		}
		fullKey, _ := userObjectKey(sess.UserID, item.Key)
		url, supported, err := b.store.PresignPut(r.Context(), fullKey, 15*time.Minute)
		if err != nil {
			http.Error(w, "Failed to presign upload", http.StatusInternalServerError)
			return
		}
		if supported {
			targets = append(targets, putTarget{Key: item.Key, URL: url, UseRawPath: false})
		} else {
			targets = append(targets, putTarget{
				Key:        item.Key,
				URL:        "/backup/v1/objects/raw/" + strings.TrimPrefix(item.Key, "/"),
				UseRawPath: true,
			})
		}
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"existing_keys": existing,
		"upload_urls":   targets,
	})
}

func (b *BackupService) handlePresignGet(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		Keys []string `json:"keys"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	type getTarget struct {
		Key        string `json:"key"`
		URL        string `json:"url"`
		UseRawPath bool   `json:"use_raw_path"`
	}
	targets := make([]getTarget, 0, len(req.Keys))
	for _, k := range req.Keys {
		fullKey, err := userObjectKey(sess.UserID, k)
		if err != nil {
			http.Error(w, "Invalid object key", http.StatusBadRequest)
			return
		}
		url, supported, err := b.store.PresignGet(r.Context(), fullKey, 15*time.Minute)
		if err != nil {
			http.Error(w, "Failed to presign download", http.StatusInternalServerError)
			return
		}
		if supported {
			targets = append(targets, getTarget{Key: k, URL: url, UseRawPath: false})
		} else {
			targets = append(targets, getTarget{
				Key:        k,
				URL:        "/backup/v1/objects/raw/" + strings.TrimPrefix(k, "/"),
				UseRawPath: true,
			})
		}
	}
	writeJSON(w, http.StatusOK, map[string]any{"download_urls": targets})
}

func (b *BackupService) handleRawObject(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	relKey := strings.TrimPrefix(r.URL.Path, "/backup/v1/objects/raw/")
	fullKey, err := userObjectKey(sess.UserID, relKey)
	if err != nil {
		http.Error(w, "Invalid object key", http.StatusBadRequest)
		return
	}
	switch r.Method {
	case http.MethodPut:
		if err := b.meta.CheckQuotaAvailable(sess.UserID, r.ContentLength); err != nil {
			http.Error(w, "Quota exceeded", http.StatusInsufficientStorage)
			return
		}
		if err := b.store.PutObject(r.Context(), fullKey, r.Body, r.ContentLength); err != nil {
			http.Error(w, "Failed to store object", http.StatusInternalServerError)
			return
		}
		writeJSON(w, http.StatusOK, map[string]any{"ok": true})
	case http.MethodGet:
		rc, size, err := b.store.GetObject(r.Context(), fullKey)
		if err != nil {
			http.Error(w, "Not found", http.StatusNotFound)
			return
		}
		defer rc.Close()
		if size > 0 {
			w.Header().Set("Content-Length", fmt.Sprintf("%d", size))
		}
		w.Header().Set("Content-Type", "application/octet-stream")
		_, _ = io.Copy(w, rc)
	default:
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
	}
}

func (b *BackupService) handleCommitSnapshot(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		ID                string              `json:"id"`
		Kind              string              `json:"kind"`
		ManifestObjectKey string              `json:"manifest_object_key"`
		Objects           []CommitObjectInput `json:"objects"`
		ChatBytes         int64               `json:"chat_bytes"`
		MediaBytes        int64               `json:"media_bytes"`
		MessageCount      int                 `json:"message_count"`
		MediaCount        int                 `json:"media_count"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}

	fullManifestKey, err := userObjectKey(sess.UserID, req.ManifestObjectKey)
	if err != nil {
		http.Error(w, "Invalid manifest key", http.StatusBadRequest)
		return
	}
	fullObjs := make([]CommitObjectInput, 0, len(req.Objects))
	objKeys := make([]string, 0, len(req.Objects))
	for _, o := range req.Objects {
		fk, err := userObjectKey(sess.UserID, o.ObjectKey)
		if err != nil {
			http.Error(w, "Invalid object key", http.StatusBadRequest)
			return
		}
		fullObjs = append(fullObjs, CommitObjectInput{ObjectKey: fk, Kind: o.Kind, SizeBytes: o.SizeBytes})
		objKeys = append(objKeys, fk)
	}

	snap, err := b.meta.CommitSnapshot(SnapshotRecord{
		ID:                req.ID,
		UserID:            sess.UserID,
		Kind:              req.Kind,
		ManifestObjectKey: fullManifestKey,
		ObjectKeys:        objKeys,
		ChatBytes:         req.ChatBytes,
		MediaBytes:        req.MediaBytes,
		MessageCount:      req.MessageCount,
		MediaCount:        req.MediaCount,
	}, fullObjs)
	if err != nil {
		log.Printf("[BACKUP ERROR] Commit snapshot failed user=%s kind=%s: %v", sess.UserID, req.Kind, err)
		if errors.Is(err, ErrQuotaExceeded) {
			http.Error(w, "Quota exceeded", http.StatusInsufficientStorage)
		} else {
			http.Error(w, "Failed to commit snapshot", http.StatusInternalServerError)
		}
		return
	}
	log.Printf("[BACKUP] Committed snapshot=%s user=%s kind=%s msgs=%d media=%d", snap.ID, sess.UserID, snap.Kind, snap.MessageCount, snap.MediaCount)
	writeJSON(w, http.StatusOK, snap)
}

func (b *BackupService) handleListSnapshots(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	snaps, err := b.meta.ListSnapshots(sess.UserID)
	if err != nil {
		http.Error(w, "Internal error", http.StatusInternalServerError)
		return
	}
	if len(snaps) == 0 {
		writeJSON(w, http.StatusOK, map[string]any{"snapshots": []any{}})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"snapshots": snaps})
}

func (b *BackupService) handleDeleteSnapshot(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	if r.Method != http.MethodDelete {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	snapID := strings.TrimPrefix(r.URL.Path, "/backup/v1/snapshots/")
	if snapID == "" {
		http.Error(w, "Missing snapshot id", http.StatusBadRequest)
		return
	}
	unrefKeys, err := b.meta.DeleteSnapshot(sess.UserID, snapID)
	if err != nil {
		http.Error(w, "Not found", http.StatusNotFound)
		return
	}
	for _, k := range unrefKeys {
		_ = b.store.DeleteObject(r.Context(), k)
	}
	log.Printf("[BACKUP] Deleted snapshot=%s user=%s reclaimed=%d", snapID, sess.UserID, len(unrefKeys))
	writeJSON(w, http.StatusOK, map[string]any{
		"deleted":              true,
		"reclaimed_object_cnt": len(unrefKeys),
	})
}

func (b *BackupService) handleUsage(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	user, err := b.meta.GetUserByID(sess.UserID)
	if err != nil {
		http.Error(w, "Not found", http.StatusNotFound)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"user_id":     user.ID,
		"handle":      user.Handle,
		"quota_bytes": user.QuotaBytes,
		"used_bytes":  user.UsedBytes,
	})
}

func (b *BackupService) handleDeviceHeartbeat(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPut && r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var userID, tokenID string
	if tok, user, ok := b.authenticateBackupToken(r); ok {
		userID = user.ID
		tokenID = tok.ID
	} else {
		auth := strings.TrimSpace(r.Header.Get("Authorization"))
		if strings.HasPrefix(auth, "Bearer ") {
			if sess, err := b.meta.GetSession(strings.TrimSpace(strings.TrimPrefix(auth, "Bearer "))); err == nil {
				userID = sess.UserID
			}
		}
	}
	if userID == "" {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}
	var req struct {
		DeviceID        string `json:"device_id"`
		DeviceName      string `json:"device_name"`
		Platform        string `json:"platform"`
		SpkiFingerprint string `json:"spki_fingerprint"`
		AppVersion      string `json:"app_version"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	if strings.TrimSpace(req.DeviceID) == "" {
		http.Error(w, "device_id is required", http.StatusBadRequest)
		return
	}
	err := b.meta.UpsertLinkedDevice(LinkedDeviceRecord{
		DeviceID:        strings.TrimSpace(req.DeviceID),
		UserID:          userID,
		DeviceName:      strings.TrimSpace(req.DeviceName),
		Platform:        strings.TrimSpace(req.Platform),
		SpkiFingerprint: strings.TrimSpace(req.SpkiFingerprint),
		TokenID:         tokenID,
		AppVersion:      strings.TrimSpace(req.AppVersion),
	})
	if err != nil {
		if errors.Is(err, ErrTokenInvalid) {
			http.Error(w, "Device was revoked", http.StatusForbidden)
			return
		}
		http.Error(w, "Failed to save device", http.StatusInternalServerError)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func clientIP(r *http.Request) string {
	if xff := strings.TrimSpace(r.Header.Get("X-Forwarded-For")); xff != "" {
		parts := strings.Split(xff, ",")
		return strings.TrimSpace(parts[0])
	}
	if xri := strings.TrimSpace(r.Header.Get("X-Real-IP")); xri != "" {
		return xri
	}
	return r.RemoteAddr
}
