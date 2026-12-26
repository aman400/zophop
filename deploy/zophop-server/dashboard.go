package main

import (
	"crypto/subtle"
	"embed"
	"encoding/json"
	"errors"
	"fmt"
	"html/template"
	"io/fs"
	"log"
	"net/http"
	"net/url"
	"strings"
	"time"

	"golang.org/x/crypto/bcrypt"
)

//go:embed web/*.tmpl web/assets/*.svg
var webTemplatesFS embed.FS

const (
	dashCookieName         = "zophop_dash_session"
	defaultDashSessionTTL  = 24 * time.Hour
	rememberDashSessionTTL = 30 * 24 * time.Hour
)

func dashSessionTTL(remember bool) time.Duration {
	if remember {
		return rememberDashSessionTTL
	}
	return defaultDashSessionTTL
}

type DashboardService struct {
	cfg       blobConfig
	meta      *MetaStore
	store     ObjectStore
	backupSvc *BackupService
	tmpl      *template.Template
}

func NewDashboardService(cfg blobConfig, meta *MetaStore, store ObjectStore, backupSvc *BackupService) *DashboardService {
	funcMap := template.FuncMap{
		"formatBytes": formatBytesHuman,
		"formatTime": func(ts int64) string {
			if ts <= 0 {
				return "—"
			}
			return time.Unix(ts, 0).UTC().Format("2006-01-02 15:04 UTC")
		},
		"pct": func(used, quota int64) int64 {
			if quota <= 0 {
				return 0
			}
			p := (used * 100) / quota
			if p > 100 {
				return 100
			}
			return p
		},
	}
	tmpl := template.Must(template.New("").Funcs(funcMap).ParseFS(webTemplatesFS, "web/*.tmpl"))
	return &DashboardService{
		cfg:       cfg,
		meta:      meta,
		store:     store,
		backupSvc: backupSvc,
		tmpl:      tmpl,
	}
}

func formatBytesHuman(b int64) string {
	if b < 1024 {
		return fmt.Sprintf("%d B", b)
	}
	const unit = 1024
	div, exp := int64(unit), 0
	for n := b / unit; n >= unit; n /= unit {
		div *= unit
		exp++
	}
	return fmt.Sprintf("%.1f %ciB", float64(b)/float64(div), "KMGTPE"[exp])
}

func ensureAdminUser(meta *MetaStore, defaultQuota int64, email, passwordHash string) error {
	normEmail := strings.ToLower(strings.TrimSpace(email))
	if normEmail == "" {
		return fmt.Errorf("admin email is required")
	}
	if existing, err := meta.GetUserByEmail(normEmail); err == nil {
		role := "admin"
		status := "active"
		_, err = meta.UpdateUserAdmin(existing.ID, nil, &status, &role, nil, &passwordHash)
		return err
	}
	_, err := meta.CreateProvisionedUser(normEmail, normEmail, "admin", defaultQuota, passwordHash)
	return err
}

func bootstrapAdminFromEnv(meta *MetaStore, cfg blobConfig) error {
	if cfg.AdminEmail == "" {
		return nil
	}
	normEmail := strings.ToLower(strings.TrimSpace(cfg.AdminEmail))
	if existing, err := meta.GetUserByEmail(normEmail); err == nil && existing != nil {
		// Never overwrite an existing admin's password, status, or role on restart.
		// Use the explicit `-create-admin` CLI flag to reset admin credentials.
		return nil
	}
	if cfg.AdminPassword == "password" {
		log.Printf("[SECURITY WARN] ADMIN_PASSWORD is set to the weak default 'password'; change it immediately")
	}
	hash := cfg.AdminPasswordHash
	if hash == "" && cfg.AdminPassword != "" {
		h, err := bcrypt.GenerateFromPassword([]byte(cfg.AdminPassword), bcrypt.DefaultCost)
		if err != nil {
			return err
		}
		hash = string(h)
	}
	if hash == "" {
		return fmt.Errorf("ADMIN_EMAIL set without ADMIN_PASSWORD or ADMIN_PASSWORD_HASH")
	}
	_, err := meta.CreateProvisionedUser(normEmail, normEmail, "admin", cfg.DefaultUserQuotaBytes, hash)
	return err
}

func (d *DashboardService) RegisterRoutes(mux *http.ServeMux) {
	if sub, err := fs.Sub(webTemplatesFS, "web/assets"); err == nil {
		mux.Handle("/assets/", http.StripPrefix("/assets/", http.FileServer(http.FS(sub))))
	}
	mux.HandleFunc("/", d.handleRoot)
	mux.HandleFunc("/admin", d.handleAdminPage)
	mux.HandleFunc("/account", d.handleAccountPage)
	mux.HandleFunc("/reset-password", d.handleResetPasswordPage)

	// Admin API
	mux.HandleFunc("/api/admin/v1/login", d.handleAdminLogin)
	mux.HandleFunc("/api/admin/v1/logout", d.handleDashLogout)
	mux.HandleFunc("/api/admin/v1/overview", d.requireAdminSession(d.handleAdminOverview))
	mux.HandleFunc("/api/admin/v1/users", d.requireAdminSession(d.handleAdminUsers))
	mux.HandleFunc("/api/admin/v1/users/", d.requireAdminSession(d.handleAdminUserSubroutes))
	mux.HandleFunc("/api/admin/v1/audit-logs", d.requireAdminSession(d.handleAdminAuditLogs))

	// User Self-Service API
	mux.HandleFunc("/api/account/v1/auth/password", d.handleUserPasswordLogin)
	mux.HandleFunc("/api/account/v1/auth/email/begin", d.handleUserEmailLoginBegin)
	mux.HandleFunc("/api/account/v1/auth/email/finish", d.handleUserEmailLoginFinish)
	mux.HandleFunc("/api/account/v1/password/reset", d.handleUserPasswordReset)
	mux.HandleFunc("/api/account/v1/password/change", d.requireUserSession(d.handleUserPasswordChange))
	mux.HandleFunc("/api/account/v1/logout", d.handleDashLogout)
	mux.HandleFunc("/api/account/v1/me", d.requireUserSession(d.handleUserMe))
	mux.HandleFunc("/api/account/v1/tokens", d.requireUserSession(d.handleUserTokens))
	mux.HandleFunc("/api/account/v1/tokens/", d.requireUserSession(d.handleUserTokenDelete))
	mux.HandleFunc("/api/account/v1/devices/", d.requireUserSession(d.handleUserDeviceDelete))
	mux.HandleFunc("/api/account/v1/snapshots/", d.requireUserSession(d.handleUserSnapshotDelete))
}

func (d *DashboardService) sessionFromCookie(r *http.Request) (*SessionRecord, *UserRecord, string) {
	c, err := r.Cookie(dashCookieName)
	if err != nil || strings.TrimSpace(c.Value) == "" {
		return nil, nil, ""
	}
	sess, err := d.meta.GetSession(c.Value)
	if err != nil {
		return nil, nil, ""
	}
	user, err := d.meta.GetUserByID(sess.UserID)
	if err != nil || user.Status == "suspended" {
		return nil, nil, ""
	}
	user.PasswordHash = ""
	csrf := sha256Hex(sess.Token)[:24]
	return sess, user, csrf
}

func (d *DashboardService) renewSessionIfNeeded(w http.ResponseWriter, r *http.Request, sess *SessionRecord) {
	if sess == nil {
		return
	}
	ttl := defaultDashSessionTTL
	if sess.TTLSeconds > 0 {
		ttl = time.Duration(sess.TTLSeconds) * time.Second
	}
	remaining := time.Until(time.Unix(sess.ExpiresAt, 0))
	if remaining <= 0 || remaining >= ttl/2 {
		return
	}
	if err := d.meta.ExtendSession(sess.Token, ttl); err == nil {
		sess.ExpiresAt = time.Now().Add(ttl).Unix()
		d.setSessionCookie(w, r, sess.Token, ttl)
	}
}

func (d *DashboardService) isHTTPSRequest(r *http.Request) bool {
	return r.TLS != nil || strings.EqualFold(r.Header.Get("X-Forwarded-Proto"), "https")
}

func (d *DashboardService) setSessionCookie(w http.ResponseWriter, r *http.Request, token string, ttl time.Duration) {
	http.SetCookie(w, &http.Cookie{
		Name:     dashCookieName,
		Value:    token,
		Path:     "/",
		Expires:  time.Now().Add(ttl),
		MaxAge:   int(ttl.Seconds()),
		HttpOnly: true,
		SameSite: http.SameSiteLaxMode,
		Secure:   d.isHTTPSRequest(r),
	})
}

func (d *DashboardService) clearSessionCookie(w http.ResponseWriter, r *http.Request) {
	http.SetCookie(w, &http.Cookie{
		Name:     dashCookieName,
		Value:    "",
		Path:     "/",
		Expires:  time.Unix(0, 0),
		MaxAge:   -1,
		HttpOnly: true,
		SameSite: http.SameSiteLaxMode,
		Secure:   d.isHTTPSRequest(r),
	})
}

func (d *DashboardService) verifyCSRF(r *http.Request, expected string) bool {
	if r.Method == http.MethodGet || r.Method == http.MethodHead {
		return true
	}
	actual := strings.TrimSpace(r.Header.Get("X-CSRF-Token"))
	return len(actual) == len(expected) && subtle.ConstantTimeCompare([]byte(actual), []byte(expected)) == 1
}

func (d *DashboardService) requireAdminSession(next func(http.ResponseWriter, *http.Request, *UserRecord)) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		sess, user, csrf := d.sessionFromCookie(r)
		if user == nil || user.Role != "admin" {
			http.Error(w, "Admin authentication required", http.StatusUnauthorized)
			return
		}
		if !d.verifyCSRF(r, csrf) {
			http.Error(w, "Invalid CSRF token", http.StatusForbidden)
			return
		}
		d.renewSessionIfNeeded(w, r, sess)
		next(w, r, user)
	}
}

func (d *DashboardService) requireUserSession(next func(http.ResponseWriter, *http.Request, *UserRecord)) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		sess, user, csrf := d.sessionFromCookie(r)
		if user == nil {
			http.Error(w, "Authentication required", http.StatusUnauthorized)
			return
		}
		if !d.verifyCSRF(r, csrf) {
			http.Error(w, "Invalid CSRF token", http.StatusForbidden)
			return
		}
		d.renewSessionIfNeeded(w, r, sess)
		next(w, r, user)
	}
}

func (d *DashboardService) handleRoot(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path != "/" {
		http.NotFound(w, r)
		return
	}
	sess, user, _ := d.sessionFromCookie(r)
	if user != nil {
		d.renewSessionIfNeeded(w, r, sess)
	}
	if user != nil && user.Role == "admin" {
		http.Redirect(w, r, "/admin", http.StatusFound)
		return
	}
	http.Redirect(w, r, "/account", http.StatusFound)
}

func (d *DashboardService) handleAdminPage(w http.ResponseWriter, r *http.Request) {
	sess, user, csrf := d.sessionFromCookie(r)
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	if user == nil || user.Role != "admin" {
		_ = d.tmpl.ExecuteTemplate(w, "login.tmpl", map[string]any{
			"Mode":        "admin",
			"Title":       "ZopHop Server Admin",
			"SMTPEnabled": d.cfg.SMTPHost != "",
		})
		return
	}
	d.renewSessionIfNeeded(w, r, sess)
	_ = d.tmpl.ExecuteTemplate(w, "admin.tmpl", map[string]any{
		"User":         user,
		"CSRFToken":    csrf,
		"ServerURL":    d.serverBaseURL(r),
		"SMTPEnabled":  d.cfg.SMTPHost != "",
		"Backend":      d.store.BackendName(),
		"DefaultQuota": d.cfg.DefaultUserQuotaBytes,
	})
}

func (d *DashboardService) handleAccountPage(w http.ResponseWriter, r *http.Request) {
	sess, user, csrf := d.sessionFromCookie(r)
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	if user == nil {
		_ = d.tmpl.ExecuteTemplate(w, "login.tmpl", map[string]any{
			"Mode":        "user",
			"Title":       "ZopHop Account Portal",
			"SMTPEnabled": d.cfg.SMTPHost != "",
		})
		return
	}
	d.renewSessionIfNeeded(w, r, sess)
	_ = d.tmpl.ExecuteTemplate(w, "account.tmpl", map[string]any{
		"User":      user,
		"CSRFToken": csrf,
		"ServerURL": d.serverBaseURL(r),
	})
}

func (d *DashboardService) serverBaseURL(r *http.Request) string {
	if d.cfg.BackupRPID != "" && d.cfg.BackupRPID != "localhost" {
		return "https://" + d.cfg.BackupRPID
	}
	scheme := "http"
	if r.TLS != nil || strings.EqualFold(r.Header.Get("X-Forwarded-Proto"), "https") {
		scheme = "https"
	}
	return scheme + "://" + r.Host
}

func (d *DashboardService) handleAdminLogin(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		Email    string `json:"email"`
		Password string `json:"password"`
		Remember bool   `json:"remember"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	if !globalRateLimiter.Allow("admin-login:"+clientIP(r)+":"+strings.ToLower(strings.TrimSpace(req.Email)), 10, 5*time.Minute) {
		http.Error(w, "Too many login attempts; try again later", http.StatusTooManyRequests)
		return
	}
	user, err := d.meta.GetUserByEmail(req.Email)
	if err != nil || user.Role != "admin" || user.Status == "suspended" || user.PasswordHash == "" {
		d.meta.AppendAuditLog(AuditLogRecord{
			ActorType: "system",
			ActorID:   strings.ToLower(strings.TrimSpace(req.Email)),
			Action:    "admin.login.failed",
			IP:        clientIP(r),
		})
		http.Error(w, "Invalid credentials", http.StatusUnauthorized)
		return
	}
	if err := bcrypt.CompareHashAndPassword([]byte(user.PasswordHash), []byte(req.Password)); err != nil {
		d.meta.AppendAuditLog(AuditLogRecord{
			ActorType:    "system",
			ActorID:      user.ID,
			Action:       "admin.login.failed",
			TargetUserID: user.ID,
			IP:           clientIP(r),
		})
		http.Error(w, "Invalid credentials", http.StatusUnauthorized)
		return
	}
	ttl := dashSessionTTL(req.Remember)
	tok, err := d.meta.CreateSession(user.ID, "admin", ttl)
	if err != nil {
		http.Error(w, "Failed to create session", http.StatusInternalServerError)
		return
	}
	d.setSessionCookie(w, r, tok, ttl)
	d.meta.AppendAuditLog(AuditLogRecord{
		ActorType:    "admin",
		ActorID:      user.ID,
		Action:       "admin.login",
		TargetUserID: user.ID,
		IP:           clientIP(r),
	})
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (d *DashboardService) handleDashLogout(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if sess, user, csrf := d.sessionFromCookie(r); user != nil {
		if !d.verifyCSRF(r, csrf) {
			http.Error(w, "Invalid CSRF token", http.StatusForbidden)
			return
		}
		_ = d.meta.DeleteSession(sess.Token)
	}
	d.clearSessionCookie(w, r)
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (d *DashboardService) handleAdminOverview(w http.ResponseWriter, r *http.Request, _ *UserRecord) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	totalUsers, totalUsed, totalQuota, activeTokens := d.meta.CountTotalStorageUsed()
	logs, _ := d.meta.ListAuditLogs(20)
	writeJSON(w, http.StatusOK, map[string]any{
		"total_users":    totalUsers,
		"total_used":     totalUsed,
		"total_quota":    totalQuota,
		"active_tokens":  activeTokens,
		"backend":        d.store.BackendName(),
		"smtp_enabled":   d.cfg.SMTPHost != "",
		"audit_logs":     logs,
	})
}

func (d *DashboardService) handleAdminUsers(w http.ResponseWriter, r *http.Request, admin *UserRecord) {
	switch r.Method {
	case http.MethodGet:
		users, err := d.meta.ListUsers()
		if err != nil {
			http.Error(w, "Failed to list users", http.StatusInternalServerError)
			return
		}
		type userSummary struct {
			UserRecord
			TokenCount  int `json:"token_count"`
			DeviceCount int `json:"device_count"`
		}
		out := make([]userSummary, 0, len(users))
		for _, u := range users {
			toks, _ := d.meta.ListUserTokens(u.ID)
			devs, _ := d.meta.ListLinkedDevices(u.ID)
			activeToks := 0
			for _, t := range toks {
				if t.RevokedAt == 0 {
					activeToks++
				}
			}
			activeDevs := 0
			for _, dv := range devs {
				if dv.RevokedAt == 0 {
					activeDevs++
				}
			}
			out = append(out, userSummary{
				UserRecord:  u,
				TokenCount:  activeToks,
				DeviceCount: activeDevs,
			})
		}
		writeJSON(w, http.StatusOK, map[string]any{"users": out})

	case http.MethodPost:
		var req struct {
			Email          string `json:"email"`
			Handle         string `json:"handle"`
			Role           string `json:"role"`
			QuotaBytes     *int64 `json:"quota_bytes"`
			GenerateToken  bool   `json:"generate_token"`
			TokenLabel     string `json:"token_label"`
			SendInviteMail bool   `json:"send_invite_email"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			http.Error(w, "Invalid JSON", http.StatusBadRequest)
			return
		}
		quota := d.cfg.DefaultUserQuotaBytes
		if req.QuotaBytes != nil && *req.QuotaBytes >= 0 {
			quota = *req.QuotaBytes
		}
		user, err := d.meta.CreateProvisionedUser(req.Email, req.Handle, req.Role, quota, "")
		if err != nil {
			if errors.Is(err, ErrUserExists) {
				http.Error(w, "User with that email or handle already exists", http.StatusConflict)
				return
			}
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		var plaintextToken, enrollURI string
		var tokRec *UserTokenRecord
		if req.GenerateToken {
			lbl := strings.TrimSpace(req.TokenLabel)
			if lbl == "" {
				lbl = "Primary Device"
			}
			plaintextToken, tokRec, err = d.meta.CreateUserToken(user.ID, lbl, []string{"blob", "backup"}, 0)
			if err == nil {
				base := d.serverBaseURL(r)
				enrollURI = fmt.Sprintf("zophop://server-setup?url=%s&token=%s&handle=%s",
					url.QueryEscape(base), url.QueryEscape(plaintextToken), url.QueryEscape(user.Handle))
			}
		}
		if req.SendInviteMail && d.cfg.SMTPHost != "" {
			body := fmt.Sprintf("Your ZopHop Server account (%s) has been created.\n\nServer URL: %s\n", user.RecoveryEmail, d.serverBaseURL(r))
			if resetTok, err := d.meta.CreatePasswordResetToken(user.ID, 24*time.Hour); err == nil {
				resetURL := fmt.Sprintf("%s/reset-password?token=%s", d.serverBaseURL(r), url.QueryEscape(resetTok))
				body += fmt.Sprintf("Set Your Account Password (valid 24h): %s\n", resetURL)
			}
			if plaintextToken != "" {
				body += fmt.Sprintf("Device Token (%s): %s\nQuick Setup Link: %s\n", tokRec.Label, plaintextToken, enrollURI)
			}
			body += "\nYou can sign in to the Account Portal at " + d.serverBaseURL(r) + "/account using your password or email."
			_ = sendRecoveryEmail(d.cfg, user.RecoveryEmail, "Welcome to ZopHop Server", body)
		}
		d.meta.AppendAuditLog(AuditLogRecord{
			ActorType:    "admin",
			ActorID:      admin.ID,
			Action:       "user.create",
			TargetUserID: user.ID,
			IP:           clientIP(r),
			Detail:       user.RecoveryEmail,
		})
		writeJSON(w, http.StatusCreated, map[string]any{
			"user":            user,
			"token":           tokRec,
			"plaintext_token": plaintextToken,
			"enroll_uri":      enrollURI,
		})

	default:
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
	}
}

func (d *DashboardService) handleAdminUserSubroutes(w http.ResponseWriter, r *http.Request, admin *UserRecord) {
	rest := strings.TrimPrefix(r.URL.Path, "/api/admin/v1/users/")
	parts := strings.Split(strings.Trim(rest, "/"), "/")
	if len(parts) == 0 || parts[0] == "" {
		http.Error(w, "Missing user ID", http.StatusBadRequest)
		return
	}
	userID := parts[0]

	if len(parts) == 1 {
		switch r.Method {
		case http.MethodGet:
			user, err := d.meta.GetUserByID(userID)
			if err != nil {
				http.Error(w, "User not found", http.StatusNotFound)
				return
			}
			user.PasswordHash = ""
			tokens, _ := d.meta.ListUserTokens(userID)
			snapshots, _ := d.meta.ListSnapshots(userID)
			devices, _ := d.meta.ListLinkedDevices(userID)
			writeJSON(w, http.StatusOK, map[string]any{
				"user":      user,
				"tokens":    tokens,
				"snapshots": snapshots,
				"devices":   devices,
			})
		case http.MethodPatch:
			var req struct {
				QuotaBytes    *int64  `json:"quota_bytes"`
				Status        *string `json:"status"`
				Role          *string `json:"role"`
				RecoveryEmail *string `json:"recovery_email"`
			}
			if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&req); err != nil {
				http.Error(w, "Invalid JSON", http.StatusBadRequest)
				return
			}
			if userID == admin.ID {
				if req.Status != nil && *req.Status == "suspended" {
					http.Error(w, "Cannot suspend your own active admin account", http.StatusBadRequest)
					return
				}
				if req.Role != nil && *req.Role != "admin" {
					http.Error(w, "Cannot demote your own active admin account", http.StatusBadRequest)
					return
				}
			}
			u, err := d.meta.UpdateUserAdmin(userID, req.QuotaBytes, req.Status, req.Role, req.RecoveryEmail, nil)
			if err != nil {
				http.Error(w, err.Error(), http.StatusBadRequest)
				return
			}
			d.meta.AppendAuditLog(AuditLogRecord{
				ActorType:    "admin",
				ActorID:      admin.ID,
				Action:       "user.update",
				TargetUserID: userID,
				IP:           clientIP(r),
			})
			writeJSON(w, http.StatusOK, map[string]any{"user": u})
		case http.MethodDelete:
			if userID == admin.ID {
				http.Error(w, "Cannot delete your own active admin account", http.StatusBadRequest)
				return
			}
			keys, err := d.meta.DeleteUser(userID)
			if err != nil {
				http.Error(w, "User not found", http.StatusNotFound)
				return
			}
			for _, k := range keys {
				_ = d.store.DeleteObject(r.Context(), k)
			}
			d.meta.AppendAuditLog(AuditLogRecord{
				ActorType:    "admin",
				ActorID:      admin.ID,
				Action:       "user.delete",
				TargetUserID: userID,
				IP:           clientIP(r),
				Detail:       fmt.Sprintf("reclaimed %d objects", len(keys)),
			})
			writeJSON(w, http.StatusOK, map[string]any{"deleted": true})
		default:
			http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		}
		return
	}

	sub := parts[1]
	switch sub {
	case "tokens":
		if len(parts) == 2 && r.Method == http.MethodPost {
			var req struct {
				Label         string   `json:"label"`
				Scopes        []string `json:"scopes"`
				ExpiresInDays int64    `json:"expires_in_days"`
			}
			if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&req); err != nil {
				http.Error(w, "Invalid JSON", http.StatusBadRequest)
				return
			}
			var exp int64
			if req.ExpiresInDays > 0 {
				exp = time.Now().Add(time.Duration(req.ExpiresInDays) * 24 * time.Hour).Unix()
			}
			plain, tok, err := d.meta.CreateUserToken(userID, req.Label, req.Scopes, exp)
			if err != nil {
				http.Error(w, err.Error(), http.StatusBadRequest)
				return
			}
			user, _ := d.meta.GetUserByID(userID)
			handle := userID
			if user != nil {
				handle = user.Handle
			}
			enrollURI := fmt.Sprintf("zophop://server-setup?url=%s&token=%s&handle=%s",
				url.QueryEscape(d.serverBaseURL(r)), url.QueryEscape(plain), url.QueryEscape(handle))
			d.meta.AppendAuditLog(AuditLogRecord{
				ActorType:    "admin",
				ActorID:      admin.ID,
				Action:       "token.create",
				TargetUserID: userID,
				IP:           clientIP(r),
				Detail:       tok.Label,
			})
			writeJSON(w, http.StatusCreated, map[string]any{
				"token":           tok,
				"plaintext_token": plain,
				"enroll_uri":      enrollURI,
			})
			return
		}
		if len(parts) == 3 && r.Method == http.MethodDelete {
			if err := d.meta.RevokeUserToken(userID, parts[2]); err != nil {
				http.Error(w, "Token not found", http.StatusNotFound)
				return
			}
			d.meta.AppendAuditLog(AuditLogRecord{
				ActorType:    "admin",
				ActorID:      admin.ID,
				Action:       "token.revoke",
				TargetUserID: userID,
				IP:           clientIP(r),
				Detail:       parts[2],
			})
			writeJSON(w, http.StatusOK, map[string]any{"revoked": true})
			return
		}
	case "snapshots":
		if len(parts) == 3 && r.Method == http.MethodDelete {
			keys, err := d.meta.DeleteSnapshot(userID, parts[2])
			if err != nil {
				http.Error(w, "Snapshot not found", http.StatusNotFound)
				return
			}
			for _, k := range keys {
				_ = d.store.DeleteObject(r.Context(), k)
			}
			d.meta.AppendAuditLog(AuditLogRecord{
				ActorType:    "admin",
				ActorID:      admin.ID,
				Action:       "snapshot.delete",
				TargetUserID: userID,
				IP:           clientIP(r),
				Detail:       parts[2],
			})
			writeJSON(w, http.StatusOK, map[string]any{"deleted": true, "reclaimed": len(keys)})
			return
		}
	case "devices":
		if len(parts) == 3 && r.Method == http.MethodDelete {
			if err := d.meta.RevokeLinkedDevice(userID, parts[2]); err != nil {
				http.Error(w, "Device not found", http.StatusNotFound)
				return
			}
			d.meta.AppendAuditLog(AuditLogRecord{
				ActorType:    "admin",
				ActorID:      admin.ID,
				Action:       "device.revoke",
				TargetUserID: userID,
				IP:           clientIP(r),
				Detail:       parts[2],
			})
			writeJSON(w, http.StatusOK, map[string]any{"revoked": true})
			return
		}
	case "password-reset":
		if len(parts) == 2 && r.Method == http.MethodPost {
			user, err := d.meta.GetUserByID(userID)
			if err != nil {
				http.Error(w, "User not found", http.StatusNotFound)
				return
			}
			resetTok, err := d.meta.CreatePasswordResetToken(user.ID, 24*time.Hour)
			if err != nil {
				http.Error(w, "Failed to generate reset token", http.StatusInternalServerError)
				return
			}
			resetURL := fmt.Sprintf("%s/reset-password?token=%s", d.serverBaseURL(r), url.QueryEscape(resetTok))
			emailSent := false
			if d.cfg.SMTPHost != "" && user.RecoveryEmail != "" {
				body := fmt.Sprintf("An administrator sent you a password setup/reset link for ZopHop Server (%s).\n\nSet your password (valid 24 hours):\n%s\n\nAfter setting your password, you can sign in at %s/account.", user.RecoveryEmail, resetURL, d.serverBaseURL(r))
				if err := sendRecoveryEmail(d.cfg, user.RecoveryEmail, "ZopHop Server Password Setup / Reset", body); err == nil {
					emailSent = true
				}
			}
			d.meta.AppendAuditLog(AuditLogRecord{
				ActorType:    "admin",
				ActorID:      admin.ID,
				Action:       "user.password_reset.send",
				TargetUserID: user.ID,
				IP:           clientIP(r),
				Detail:       fmt.Sprintf("email_sent=%v", emailSent),
			})
			writeJSON(w, http.StatusOK, map[string]any{
				"reset_url":  resetURL,
				"email_sent": emailSent,
				"email":      user.RecoveryEmail,
			})
			return
		}
	}
	http.Error(w, "Not found", http.StatusNotFound)
}

func (d *DashboardService) handleAdminAuditLogs(w http.ResponseWriter, r *http.Request, _ *UserRecord) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	logs, err := d.meta.ListAuditLogs(200)
	if err != nil {
		http.Error(w, "Failed to read audit logs", http.StatusInternalServerError)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"logs": logs})
}

func (d *DashboardService) handleUserEmailLoginBegin(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if d.cfg.SMTPHost == "" {
		http.Error(w, "SMTP is not configured on this server", http.StatusNotImplemented)
		return
	}
	var req struct {
		Email string `json:"email"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	if !globalRateLimiter.Allow("acct-otp-begin:"+clientIP(r)+":"+strings.ToLower(strings.TrimSpace(req.Email)), 5, 10*time.Minute) {
		http.Error(w, "Too many requests; try again later", http.StatusTooManyRequests)
		return
	}
	user, err := d.meta.GetUserByEmail(req.Email)
	if err != nil || user.Status == "suspended" {
		// Return 200 to avoid leaking whether an email exists
		writeJSON(w, http.StatusOK, map[string]any{"sent": true})
		return
	}
	code, err := generateOTPCode()
	if err != nil {
		http.Error(w, "Internal error", http.StatusInternalServerError)
		return
	}
	if err := sendRecoveryEmail(d.cfg, user.RecoveryEmail, "ZopHop Account Sign-In Code", "Your sign-in verification code is: "+code); err != nil {
		log.Printf("[SMTP ERROR] account login OTP failed user=%s: %v", user.ID, err)
		http.Error(w, "Failed to send email", http.StatusBadGateway)
		return
	}
	_ = d.meta.SaveEmailOTP(EmailOTPRecord{
		UserID:    user.ID,
		Email:     user.RecoveryEmail,
		Code:      code,
		Purpose:   "account_login",
		ExpiresAt: time.Now().Add(10 * time.Minute).Unix(),
	})
	writeJSON(w, http.StatusOK, map[string]any{"sent": true})
}

func (d *DashboardService) handleUserEmailLoginFinish(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		Email    string `json:"email"`
		Code     string `json:"code"`
		Remember bool   `json:"remember"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	user, err := d.meta.GetUserByEmail(req.Email)
	if err != nil || user.Status == "suspended" {
		http.Error(w, "Invalid code", http.StatusUnauthorized)
		return
	}
	if _, err := d.meta.VerifyEmailOTP(user.ID, "account_login", req.Code); err != nil {
		http.Error(w, "Invalid or expired code", http.StatusUnauthorized)
		return
	}
	ttl := dashSessionTTL(req.Remember)
	tok, err := d.meta.CreateSession(user.ID, "account", ttl)
	if err != nil {
		http.Error(w, "Failed to create session", http.StatusInternalServerError)
		return
	}
	d.setSessionCookie(w, r, tok, ttl)
	d.meta.AppendAuditLog(AuditLogRecord{
		ActorType:    "user",
		ActorID:      user.ID,
		Action:       "account.login.email",
		TargetUserID: user.ID,
		IP:           clientIP(r),
	})
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (d *DashboardService) handleUserMe(w http.ResponseWriter, r *http.Request, user *UserRecord) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	tokens, _ := d.meta.ListUserTokens(user.ID)
	snapshots, _ := d.meta.ListSnapshots(user.ID)
	devices, _ := d.meta.ListLinkedDevices(user.ID)
	writeJSON(w, http.StatusOK, map[string]any{
		"user":      user,
		"tokens":    tokens,
		"snapshots": snapshots,
		"devices":   devices,
	})
}

func (d *DashboardService) handleUserTokens(w http.ResponseWriter, r *http.Request, user *UserRecord) {
	switch r.Method {
	case http.MethodGet:
		tokens, _ := d.meta.ListUserTokens(user.ID)
		writeJSON(w, http.StatusOK, map[string]any{"tokens": tokens})
	case http.MethodPost:
		var req struct {
			Label         string   `json:"label"`
			Scopes        []string `json:"scopes"`
			ExpiresInDays int64    `json:"expires_in_days"`
		}
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&req); err != nil {
			http.Error(w, "Invalid JSON", http.StatusBadRequest)
			return
		}
		allowedScopes := make([]string, 0, len(req.Scopes))
		for _, sc := range req.Scopes {
			clean := strings.ToLower(strings.TrimSpace(sc))
			if clean == "" {
				continue
			}
			if clean != "blob" && clean != "backup" {
				http.Error(w, "Invalid token scope; allowed: blob, backup", http.StatusBadRequest)
				return
			}
			allowedScopes = append(allowedScopes, clean)
		}
		if len(allowedScopes) == 0 {
			allowedScopes = []string{"blob", "backup"}
		}
		var exp int64
		if req.ExpiresInDays > 0 {
			exp = time.Now().Add(time.Duration(req.ExpiresInDays) * 24 * time.Hour).Unix()
		}
		plain, tok, err := d.meta.CreateUserToken(user.ID, req.Label, allowedScopes, exp)
		if err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		enrollURI := fmt.Sprintf("zophop://server-setup?url=%s&token=%s&handle=%s",
			url.QueryEscape(d.serverBaseURL(r)), url.QueryEscape(plain), url.QueryEscape(user.Handle))
		d.meta.AppendAuditLog(AuditLogRecord{
			ActorType:    "user",
			ActorID:      user.ID,
			Action:       "token.create",
			TargetUserID: user.ID,
			IP:           clientIP(r),
			Detail:       tok.Label,
		})
		writeJSON(w, http.StatusCreated, map[string]any{
			"token":           tok,
			"plaintext_token": plain,
			"enroll_uri":      enrollURI,
		})
	default:
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
	}
}

func (d *DashboardService) handleUserTokenDelete(w http.ResponseWriter, r *http.Request, user *UserRecord) {
	if r.Method != http.MethodDelete {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	id := strings.TrimPrefix(r.URL.Path, "/api/account/v1/tokens/")
	if err := d.meta.RevokeUserToken(user.ID, id); err != nil {
		http.Error(w, "Not found", http.StatusNotFound)
		return
	}
	d.meta.AppendAuditLog(AuditLogRecord{
		ActorType:    "user",
		ActorID:      user.ID,
		Action:       "token.revoke",
		TargetUserID: user.ID,
		IP:           clientIP(r),
		Detail:       id,
	})
	writeJSON(w, http.StatusOK, map[string]any{"revoked": true})
}

func (d *DashboardService) handleUserDeviceDelete(w http.ResponseWriter, r *http.Request, user *UserRecord) {
	if r.Method != http.MethodDelete {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	id := strings.TrimPrefix(r.URL.Path, "/api/account/v1/devices/")
	if err := d.meta.RevokeLinkedDevice(user.ID, id); err != nil {
		http.Error(w, "Not found", http.StatusNotFound)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"revoked": true})
}

func (d *DashboardService) handleUserSnapshotDelete(w http.ResponseWriter, r *http.Request, user *UserRecord) {
	if r.Method != http.MethodDelete {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	id := strings.TrimPrefix(r.URL.Path, "/api/account/v1/snapshots/")
	keys, err := d.meta.DeleteSnapshot(user.ID, id)
	if err != nil {
		http.Error(w, "Not found", http.StatusNotFound)
		return
	}
	for _, k := range keys {
		_ = d.store.DeleteObject(r.Context(), k)
	}
	writeJSON(w, http.StatusOK, map[string]any{"deleted": true, "reclaimed": len(keys)})
}

func (d *DashboardService) handleResetPasswordPage(w http.ResponseWriter, r *http.Request) {
	token := strings.TrimSpace(r.URL.Query().Get("token"))
	user, err := d.meta.ValidatePasswordResetToken(token)
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	email := ""
	valid := err == nil && user != nil
	if user != nil {
		email = user.RecoveryEmail
	}
	_ = d.tmpl.ExecuteTemplate(w, "reset_password.tmpl", map[string]any{
		"Token": token,
		"Valid": valid,
		"Email": email,
	})
}

func (d *DashboardService) handleUserPasswordReset(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		Token    string `json:"token"`
		Password string `json:"password"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	if !globalRateLimiter.Allow("pwd-reset:"+clientIP(r), 10, 10*time.Minute) {
		http.Error(w, "Too many attempts; try again later", http.StatusTooManyRequests)
		return
	}
	if len(req.Password) < 8 {
		http.Error(w, "Password must be at least 8 characters", http.StatusBadRequest)
		return
	}
	hashBytes, err := bcrypt.GenerateFromPassword([]byte(req.Password), bcrypt.DefaultCost)
	if err != nil {
		http.Error(w, "Failed to hash password", http.StatusInternalServerError)
		return
	}
	user, err := d.meta.ConsumePasswordResetToken(req.Token, string(hashBytes))
	if err != nil {
		http.Error(w, "Invalid or expired reset link", http.StatusBadRequest)
		return
	}
	ttl := defaultDashSessionTTL
	sessTok, err := d.meta.CreateSession(user.ID, "account", ttl)
	if err == nil {
		d.setSessionCookie(w, r, sessTok, ttl)
	}
	d.meta.AppendAuditLog(AuditLogRecord{
		ActorType:    "user",
		ActorID:      user.ID,
		Action:       "account.password.reset",
		TargetUserID: user.ID,
		IP:           clientIP(r),
	})
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (d *DashboardService) handleUserPasswordChange(w http.ResponseWriter, r *http.Request, user *UserRecord) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		CurrentPassword string `json:"current_password"`
		Password        string `json:"password"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	if user.PasswordHash != "" {
		if req.CurrentPassword == "" || bcrypt.CompareHashAndPassword([]byte(user.PasswordHash), []byte(req.CurrentPassword)) != nil {
			http.Error(w, "Current password is incorrect", http.StatusUnauthorized)
			return
		}
	}
	if len(req.Password) < 8 {
		http.Error(w, "Password must be at least 8 characters", http.StatusBadRequest)
		return
	}
	hashBytes, err := bcrypt.GenerateFromPassword([]byte(req.Password), bcrypt.DefaultCost)
	if err != nil {
		http.Error(w, "Failed to hash password", http.StatusInternalServerError)
		return
	}
	hashStr := string(hashBytes)
	if _, err := d.meta.UpdateUserAdmin(user.ID, nil, nil, nil, nil, &hashStr); err != nil {
		http.Error(w, "Failed to update password", http.StatusInternalServerError)
		return
	}
	// Mint a fresh session for the current browser after revoking old sessions.
	ttl := defaultDashSessionTTL
	if newTok, err := d.meta.CreateSession(user.ID, "account", ttl); err == nil {
		d.setSessionCookie(w, r, newTok, ttl)
	}
	d.meta.AppendAuditLog(AuditLogRecord{
		ActorType:    "user",
		ActorID:      user.ID,
		Action:       "account.password.change",
		TargetUserID: user.ID,
		IP:           clientIP(r),
	})
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (d *DashboardService) handleUserPasswordLogin(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		Email    string `json:"email"`
		Password string `json:"password"`
		Remember bool   `json:"remember"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	if !globalRateLimiter.Allow("admin-login:"+clientIP(r)+":"+strings.ToLower(strings.TrimSpace(req.Email)), 10, 5*time.Minute) {
		http.Error(w, "Too many login attempts; try again later", http.StatusTooManyRequests)
		return
	}
	user, err := d.meta.GetUserByEmail(req.Email)
	if err != nil {
		user, err = d.meta.GetUserByHandle(req.Email)
	}
	if err != nil || user.Status == "suspended" || user.PasswordHash == "" {
		http.Error(w, "Invalid email or password", http.StatusUnauthorized)
		return
	}
	if err := bcrypt.CompareHashAndPassword([]byte(user.PasswordHash), []byte(req.Password)); err != nil {
		http.Error(w, "Invalid email or password", http.StatusUnauthorized)
		return
	}
	ttl := dashSessionTTL(req.Remember)
	tok, err := d.meta.CreateSession(user.ID, "account", ttl)
	if err != nil {
		http.Error(w, "Failed to create session", http.StatusInternalServerError)
		return
	}
	d.setSessionCookie(w, r, tok, ttl)
	d.meta.AppendAuditLog(AuditLogRecord{
		ActorType:    "user",
		ActorID:      user.ID,
		Action:       "account.login.password",
		TargetUserID: user.ID,
		IP:           clientIP(r),
	})
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}
