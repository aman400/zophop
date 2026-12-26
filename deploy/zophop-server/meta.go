package main

import (
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"sort"
	"strings"
	"time"

	"github.com/go-webauthn/webauthn/webauthn"
	"go.etcd.io/bbolt"
)

var (
	bktUsers         = []byte("users")
	bktUserHandles   = []byte("users_by_handle")
	bktUserEmails    = []byte("users_by_email")
	bktUserTokens    = []byte("user_tokens")
	bktUserTokenByID = []byte("user_tokens_by_id")
	bktPasskeys      = []byte("passkeys")
	bktEnvelopes     = []byte("envelopes")
	bktServerKeys    = []byte("server_keys")
	bktSnapshots     = []byte("snapshots")
	bktObjects       = []byte("objects")
	bktSessions      = []byte("sessions")
	bktWASessions    = []byte("webauthn_sessions")
	bktEmailOTPs     = []byte("email_otps")
	bktLinkedDevices  = []byte("linked_devices")
	bktAuditLogs      = []byte("audit_logs")
	bktPasswordResets = []byte("password_resets")
)

var (
	ErrUserExists      = errors.New("user already exists")
	ErrNotFound        = errors.New("not found")
	ErrQuotaExceeded   = errors.New("user storage quota exceeded")
	ErrVersionConflict = errors.New("envelope version conflict")
	ErrTokenInvalid    = errors.New("invalid or revoked token")
	ErrUserSuspended   = errors.New("user account suspended")
)

type UserRecord struct {
	ID            string `json:"id"`
	Handle        string `json:"handle"`
	RecoveryEmail string `json:"recovery_email,omitempty"`
	EmailVerified bool   `json:"email_verified"`
	Role          string `json:"role,omitempty"`   // "user" or "admin"
	Status        string `json:"status,omitempty"` // "active" or "suspended"
	PasswordHash  string `json:"password_hash,omitempty"`
	QuotaBytes    int64  `json:"quota_bytes"`
	UsedBytes     int64  `json:"used_bytes"`
	CreatedAt     int64  `json:"created_at"`
	LastActiveAt  int64  `json:"last_active_at,omitempty"`
}

type UserTokenRecord struct {
	ID         string   `json:"id"`
	UserID     string   `json:"user_id"`
	TokenHash  string   `json:"token_hash,omitempty"`
	Prefix     string   `json:"prefix"`
	Label      string   `json:"label"`
	Scopes     []string `json:"scopes"` // e.g. ["blob", "backup"]
	CreatedAt  int64    `json:"created_at"`
	LastUsedAt int64    `json:"last_used_at,omitempty"`
	ExpiresAt  int64    `json:"expires_at,omitempty"`
	RevokedAt  int64    `json:"revoked_at,omitempty"`
}

type LinkedDeviceRecord struct {
	DeviceID        string `json:"device_id"`
	UserID          string `json:"user_id"`
	DeviceName      string `json:"device_name"`
	Platform        string `json:"platform"`
	SpkiFingerprint string `json:"spki_fingerprint,omitempty"`
	TokenID         string `json:"token_id,omitempty"`
	AppVersion      string `json:"app_version,omitempty"`
	LastSeenAt      int64  `json:"last_seen_at"`
	RevokedAt       int64  `json:"revoked_at,omitempty"`
}

type AuditLogRecord struct {
	ID           string `json:"id"`
	ActorType    string `json:"actor_type"` // "admin", "user", "system"
	ActorID      string `json:"actor_id"`
	Action       string `json:"action"`
	TargetUserID string `json:"target_user_id,omitempty"`
	IP           string `json:"ip,omitempty"`
	Detail       string `json:"detail,omitempty"`
	CreatedAt    int64  `json:"created_at"`
}

func (u *UserRecord) WebAuthnID() []byte                         { return []byte(u.ID) }
func (u *UserRecord) WebAuthnName() string                       { return u.Handle }
func (u *UserRecord) WebAuthnDisplayName() string                { return u.Handle }
func (u *UserRecord) WebAuthnCredentials() []webauthn.Credential { return nil }

type PasskeyRecord struct {
	CredentialIDBase64 string              `json:"credential_id"`
	UserID             string              `json:"user_id"`
	Label              string              `json:"label"`
	HasPRF             bool                `json:"has_prf"`
	CreatedAt          int64               `json:"created_at"`
	Credential         webauthn.Credential `json:"credential"`
}

const (
	KeyModePassphrase    = "passphrase"
	KeyModeServerManaged = "server_managed"
)

type EnvelopeRecord struct {
	UserID       string `json:"user_id"`
	Version      int    `json:"version"`
	KeyMode      string `json:"key_mode,omitempty"`
	EnvelopeJSON string `json:"envelope_json"`
	UpdatedAt    int64  `json:"updated_at"`
}

type SnapshotRecord struct {
	ID                string   `json:"id"`
	UserID            string   `json:"user_id"`
	Kind              string   `json:"kind"` // "full", "chats", "config"
	ManifestObjectKey string   `json:"manifest_object_key"`
	ObjectKeys        []string `json:"object_keys"`
	ChatBytes         int64    `json:"chat_bytes"`
	MediaBytes        int64    `json:"media_bytes"`
	MessageCount      int      `json:"message_count"`
	MediaCount        int      `json:"media_count"`
	CreatedAt         int64    `json:"created_at"`
}

type ObjectMetaRecord struct {
	UserID    string `json:"user_id"`
	ObjectKey string `json:"object_key"`
	Kind      string `json:"kind"` // "manifest", "config", "chats", "media"
	SizeBytes int64  `json:"size_bytes"`
	RefCount  int    `json:"ref_count"`
	CreatedAt int64  `json:"created_at"`
}

type SessionRecord struct {
	Token      string `json:"token"`
	UserID     string `json:"user_id"`
	Scope      string `json:"scope"` // "full", "recover", "admin", "account"
	ExpiresAt  int64  `json:"expires_at"`
	TTLSeconds int64  `json:"ttl_seconds,omitempty"`
}

type WebAuthnChallengeRecord struct {
	Token     string               `json:"token"`
	UserID    string               `json:"user_id,omitempty"`
	Handle    string               `json:"handle,omitempty"`
	Session   webauthn.SessionData `json:"session"`
	ExpiresAt int64                `json:"expires_at"`
}

type EmailOTPRecord struct {
	UserID    string `json:"user_id"`
	Email     string `json:"email"`
	Code      string `json:"code"`
	Purpose   string `json:"purpose"` // "verify" or "recover"
	ExpiresAt int64  `json:"expires_at"`
}

type PasswordResetRecord struct {
	TokenHash string `json:"token_hash"`
	UserID    string `json:"user_id"`
	ExpiresAt int64  `json:"expires_at"`
	UsedAt    int64  `json:"used_at,omitempty"`
}

type MetaStore struct {
	db *bbolt.DB
}

func OpenMetaStore(path string) (*MetaStore, error) {
	db, err := bbolt.Open(path, 0600, &bbolt.Options{Timeout: 2 * time.Second})
	if err != nil {
		return nil, err
	}
	err = db.Update(func(tx *bbolt.Tx) error {
		for _, b := range [][]byte{
			bktUsers, bktUserHandles, bktUserEmails, bktUserTokens, bktUserTokenByID,
			bktPasskeys, bktEnvelopes, bktServerKeys, bktSnapshots, bktObjects, bktSessions,
			bktWASessions, bktEmailOTPs, bktLinkedDevices, bktAuditLogs, bktPasswordResets,
		} {
			if _, err := tx.CreateBucketIfNotExists(b); err != nil {
				return err
			}
		}
		return nil
	})
	if err != nil {
		_ = db.Close()
		return nil, err
	}
	return &MetaStore{db: db}, nil
}

func (m *MetaStore) Close() error { return m.db.Close() }

func randomHex(nBytes int) string {
	b := make([]byte, nBytes)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

func (m *MetaStore) CreateUserWithPasskey(handle string, quotaBytes int64, cred webauthn.Credential, label string, hasPRF bool, envelopeJSON string) (*UserRecord, error) {
	normHandle := strings.ToLower(strings.TrimSpace(handle))
	if normHandle == "" {
		return nil, fmt.Errorf("handle is required")
	}
	var user *UserRecord
	err := m.db.Update(func(tx *bbolt.Tx) error {
		if tx.Bucket(bktUserHandles).Get([]byte(normHandle)) != nil {
			return ErrUserExists
		}
		now := time.Now().Unix()
		user = &UserRecord{
			ID:         randomHex(16),
			Handle:     normHandle,
			QuotaBytes: quotaBytes,
			UsedBytes:  0,
			CreatedAt:  now,
		}
		ub, _ := json.Marshal(user)
		if err := tx.Bucket(bktUsers).Put([]byte(user.ID), ub); err != nil {
			return err
		}
		if err := tx.Bucket(bktUserHandles).Put([]byte(normHandle), []byte(user.ID)); err != nil {
			return err
		}
		credIDB64 := base64.RawURLEncoding.EncodeToString(cred.ID)
		pk := PasskeyRecord{
			CredentialIDBase64: credIDB64,
			UserID:             user.ID,
			Label:              label,
			HasPRF:             hasPRF,
			CreatedAt:          now,
			Credential:         cred,
		}
		pkBytes, _ := json.Marshal(pk)
		if err := tx.Bucket(bktPasskeys).Put([]byte(user.ID+":"+credIDB64), pkBytes); err != nil {
			return err
		}
		if strings.TrimSpace(envelopeJSON) != "" {
			env := EnvelopeRecord{
				UserID:       user.ID,
				Version:      1,
				EnvelopeJSON: envelopeJSON,
				UpdatedAt:    now,
			}
			eb, _ := json.Marshal(env)
			if err := tx.Bucket(bktEnvelopes).Put([]byte(user.ID), eb); err != nil {
				return err
			}
		}
		return nil
	})
	return user, err
}

func (m *MetaStore) GetUserByHandle(handle string) (*UserRecord, error) {
	norm := strings.ToLower(strings.TrimSpace(handle))
	var user UserRecord
	err := m.db.View(func(tx *bbolt.Tx) error {
		uid := tx.Bucket(bktUserHandles).Get([]byte(norm))
		if uid == nil {
			return ErrNotFound
		}
		raw := tx.Bucket(bktUsers).Get(uid)
		if raw == nil {
			return ErrNotFound
		}
		return json.Unmarshal(raw, &user)
	})
	if err != nil {
		return nil, err
	}
	return &user, nil
}

func (m *MetaStore) GetUserByID(userID string) (*UserRecord, error) {
	var user UserRecord
	err := m.db.View(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktUsers).Get([]byte(userID))
		if raw == nil {
			return ErrNotFound
		}
		return json.Unmarshal(raw, &user)
	})
	if err != nil {
		return nil, err
	}
	return &user, nil
}

func (m *MetaStore) SetUserQuota(handle string, quotaBytes int64) error {
	norm := strings.ToLower(strings.TrimSpace(handle))
	return m.db.Update(func(tx *bbolt.Tx) error {
		uid := tx.Bucket(bktUserHandles).Get([]byte(norm))
		if uid == nil {
			return ErrNotFound
		}
		var user UserRecord
		if err := json.Unmarshal(tx.Bucket(bktUsers).Get(uid), &user); err != nil {
			return err
		}
		user.QuotaBytes = quotaBytes
		ub, _ := json.Marshal(user)
		return tx.Bucket(bktUsers).Put(uid, ub)
	})
}

func (m *MetaStore) ListPasskeys(userID string) ([]PasskeyRecord, error) {
	var out []PasskeyRecord
	prefix := []byte(userID + ":")
	err := m.db.View(func(tx *bbolt.Tx) error {
		c := tx.Bucket(bktPasskeys).Cursor()
		for k, v := c.Seek(prefix); k != nil && strings.HasPrefix(string(k), string(prefix)); k, v = c.Next() {
			var pk PasskeyRecord
			if err := json.Unmarshal(v, &pk); err == nil {
				out = append(out, pk)
			}
		}
		return nil
	})
	return out, err
}

func (m *MetaStore) AddPasskey(userID string, cred webauthn.Credential, label string, hasPRF bool) error {
	return m.db.Update(func(tx *bbolt.Tx) error {
		credIDB64 := base64.RawURLEncoding.EncodeToString(cred.ID)
		pk := PasskeyRecord{
			CredentialIDBase64: credIDB64,
			UserID:             userID,
			Label:              label,
			HasPRF:             hasPRF,
			CreatedAt:          time.Now().Unix(),
			Credential:         cred,
		}
		pkBytes, _ := json.Marshal(pk)
		return tx.Bucket(bktPasskeys).Put([]byte(userID+":"+credIDB64), pkBytes)
	})
}

func (m *MetaStore) DeletePasskey(userID, credIDB64 string) error {
	return m.db.Update(func(tx *bbolt.Tx) error {
		key := []byte(userID + ":" + credIDB64)
		if tx.Bucket(bktPasskeys).Get(key) == nil {
			return ErrNotFound
		}
		return tx.Bucket(bktPasskeys).Delete(key)
	})
}

func (m *MetaStore) UpdatePasskeyCredential(userID string, cred webauthn.Credential) error {
	return m.db.Update(func(tx *bbolt.Tx) error {
		credIDB64 := base64.RawURLEncoding.EncodeToString(cred.ID)
		key := []byte(userID + ":" + credIDB64)
		raw := tx.Bucket(bktPasskeys).Get(key)
		if raw == nil {
			return ErrNotFound
		}
		var pk PasskeyRecord
		if err := json.Unmarshal(raw, &pk); err != nil {
			return err
		}
		pk.Credential = cred
		b, _ := json.Marshal(pk)
		return tx.Bucket(bktPasskeys).Put(key, b)
	})
}

func (m *MetaStore) SaveChallenge(rec WebAuthnChallengeRecord) error {
	return m.db.Update(func(tx *bbolt.Tx) error {
		b, _ := json.Marshal(rec)
		return tx.Bucket(bktWASessions).Put([]byte(rec.Token), b)
	})
}

func (m *MetaStore) TakeChallenge(token string) (*WebAuthnChallengeRecord, error) {
	var rec WebAuthnChallengeRecord
	err := m.db.Update(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktWASessions).Get([]byte(token))
		if raw == nil {
			return ErrNotFound
		}
		_ = tx.Bucket(bktWASessions).Delete([]byte(token))
		return json.Unmarshal(raw, &rec)
	})
	if err != nil {
		return nil, err
	}
	if time.Now().Unix() > rec.ExpiresAt {
		return nil, ErrNotFound
	}
	return &rec, nil
}

func (m *MetaStore) CreateSession(userID, scope string, ttl time.Duration) (string, error) {
	token := randomHex(24)
	rec := SessionRecord{
		Token:      token,
		UserID:     userID,
		Scope:      scope,
		ExpiresAt:  time.Now().Add(ttl).Unix(),
		TTLSeconds: int64(ttl.Seconds()),
	}
	err := m.db.Update(func(tx *bbolt.Tx) error {
		b, _ := json.Marshal(rec)
		return tx.Bucket(bktSessions).Put([]byte(token), b)
	})
	return token, err
}

func (m *MetaStore) ExtendSession(token string, ttl time.Duration) error {
	if strings.TrimSpace(token) == "" {
		return ErrNotFound
	}
	return m.db.Update(func(tx *bbolt.Tx) error {
		bkt := tx.Bucket(bktSessions)
		raw := bkt.Get([]byte(token))
		if raw == nil {
			return ErrNotFound
		}
		var rec SessionRecord
		if err := json.Unmarshal(raw, &rec); err != nil {
			return err
		}
		if time.Now().Unix() > rec.ExpiresAt {
			_ = bkt.Delete([]byte(token))
			return ErrNotFound
		}
		rec.ExpiresAt = time.Now().Add(ttl).Unix()
		rec.TTLSeconds = int64(ttl.Seconds())
		b, _ := json.Marshal(rec)
		return bkt.Put([]byte(token), b)
	})
}

func (m *MetaStore) DeleteSession(token string) error {
	if strings.TrimSpace(token) == "" {
		return nil
	}
	return m.db.Update(func(tx *bbolt.Tx) error {
		return tx.Bucket(bktSessions).Delete([]byte(token))
	})
}

func (m *MetaStore) GetSession(token string) (*SessionRecord, error) {
	var rec SessionRecord
	err := m.db.View(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktSessions).Get([]byte(token))
		if raw == nil {
			return ErrNotFound
		}
		return json.Unmarshal(raw, &rec)
	})
	if err != nil {
		return nil, err
	}
	if time.Now().Unix() > rec.ExpiresAt {
		return nil, ErrNotFound
	}
	return &rec, nil
}

func (m *MetaStore) GetEnvelope(userID string) (*EnvelopeRecord, error) {
	var env EnvelopeRecord
	err := m.db.View(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktEnvelopes).Get([]byte(userID))
		if raw == nil {
			return ErrNotFound
		}
		return json.Unmarshal(raw, &env)
	})
	if err != nil {
		return nil, err
	}
	return &env, nil
}

func (m *MetaStore) PutEnvelope(userID, envelopeJSON string, expectedVersion int) (*EnvelopeRecord, error) {
	return m.PutEnvelopeWithMode(userID, KeyModePassphrase, envelopeJSON, expectedVersion, nil)
}

func (m *MetaStore) PutEnvelopeWithMode(
	userID string,
	keyMode string,
	envelopeJSON string,
	expectedVersion int,
	wrappedServerKey []byte,
) (*EnvelopeRecord, error) {
	if keyMode != KeyModeServerManaged {
		keyMode = KeyModePassphrase
	}
	var updated EnvelopeRecord
	err := m.db.Update(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktEnvelopes).Get([]byte(userID))
		currentVer := 0
		if raw != nil {
			var cur EnvelopeRecord
			if err := json.Unmarshal(raw, &cur); err == nil {
				currentVer = cur.Version
			}
		}
		if expectedVersion > 0 && currentVer != expectedVersion {
			return ErrVersionConflict
		}
		updated = EnvelopeRecord{
			UserID:       userID,
			Version:      currentVer + 1,
			KeyMode:      keyMode,
			EnvelopeJSON: envelopeJSON,
			UpdatedAt:    time.Now().Unix(),
		}
		if keyMode == KeyModeServerManaged {
			if err := tx.Bucket(bktServerKeys).Put([]byte(userID), wrappedServerKey); err != nil {
				return err
			}
		} else {
			_ = tx.Bucket(bktServerKeys).Delete([]byte(userID))
		}
		b, _ := json.Marshal(updated)
		return tx.Bucket(bktEnvelopes).Put([]byte(userID), b)
	})
	return &updated, err
}

func (m *MetaStore) GetServerWrappedKey(userID string) ([]byte, error) {
	var out []byte
	err := m.db.View(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktServerKeys).Get([]byte(userID))
		if raw == nil {
			return ErrNotFound
		}
		out = append([]byte(nil), raw...)
		return nil
	})
	if err != nil {
		return nil, err
	}
	return out, nil
}

func (m *MetaStore) SaveEmailOTP(rec EmailOTPRecord) error {
	return m.db.Update(func(tx *bbolt.Tx) error {
		b, _ := json.Marshal(rec)
		return tx.Bucket(bktEmailOTPs).Put([]byte(rec.UserID+":"+rec.Purpose), b)
	})
}

func (m *MetaStore) VerifyEmailOTP(userID, purpose, code string) (*EmailOTPRecord, error) {
	var rec EmailOTPRecord
	err := m.db.Update(func(tx *bbolt.Tx) error {
		key := []byte(userID + ":" + purpose)
		raw := tx.Bucket(bktEmailOTPs).Get(key)
		if raw == nil {
			return ErrNotFound
		}
		if err := json.Unmarshal(raw, &rec); err != nil {
			return err
		}
		if time.Now().Unix() > rec.ExpiresAt || rec.Code != strings.TrimSpace(code) {
			return ErrNotFound
		}
		return tx.Bucket(bktEmailOTPs).Delete(key)
	})
	if err != nil {
		return nil, err
	}
	return &rec, nil
}

func (m *MetaStore) SetUserRecoveryEmail(userID, email string, verified bool) error {
	return m.db.Update(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktUsers).Get([]byte(userID))
		if raw == nil {
			return ErrNotFound
		}
		var user UserRecord
		if err := json.Unmarshal(raw, &user); err != nil {
			return err
		}
		user.RecoveryEmail = strings.TrimSpace(email)
		user.EmailVerified = verified
		b, _ := json.Marshal(user)
		return tx.Bucket(bktUsers).Put([]byte(userID), b)
	})
}

func (m *MetaStore) CheckQuotaAvailable(userID string, additionalBytes int64) error {
	if additionalBytes <= 0 {
		return nil
	}
	return m.db.View(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktUsers).Get([]byte(userID))
		if raw == nil {
			return ErrNotFound
		}
		var user UserRecord
		if err := json.Unmarshal(raw, &user); err != nil {
			return err
		}
		if user.QuotaBytes > 0 && user.UsedBytes+additionalBytes > user.QuotaBytes {
			return ErrQuotaExceeded
		}
		return nil
	})
}

func (m *MetaStore) HasObject(userID, objectKey string) bool {
	found := false
	_ = m.db.View(func(tx *bbolt.Tx) error {
		found = tx.Bucket(bktObjects).Get([]byte(userID+":"+objectKey)) != nil
		return nil
	})
	return found
}

type CommitObjectInput struct {
	ObjectKey string `json:"object_key"`
	Kind      string `json:"kind"`
	SizeBytes int64  `json:"size_bytes"`
}

func (m *MetaStore) CommitSnapshot(snap SnapshotRecord, objs []CommitObjectInput) (*SnapshotRecord, error) {
	err := m.db.Update(func(tx *bbolt.Tx) error {
		rawUser := tx.Bucket(bktUsers).Get([]byte(snap.UserID))
		if rawUser == nil {
			return ErrNotFound
		}
		var user UserRecord
		if err := json.Unmarshal(rawUser, &user); err != nil {
			return err
		}

		var deltaBytes int64
		now := time.Now().Unix()
		for _, obj := range objs {
			objKey := []byte(snap.UserID + ":" + obj.ObjectKey)
			rawObj := tx.Bucket(bktObjects).Get(objKey)
			if rawObj == nil {
				deltaBytes += obj.SizeBytes
				rec := ObjectMetaRecord{
					UserID:    snap.UserID,
					ObjectKey: obj.ObjectKey,
					Kind:      obj.Kind,
					SizeBytes: obj.SizeBytes,
					RefCount:  1,
					CreatedAt: now,
				}
				b, _ := json.Marshal(rec)
				if err := tx.Bucket(bktObjects).Put(objKey, b); err != nil {
					return err
				}
			} else {
				var rec ObjectMetaRecord
				if err := json.Unmarshal(rawObj, &rec); err != nil {
					return err
				}
				rec.RefCount++
				b, _ := json.Marshal(rec)
				if err := tx.Bucket(bktObjects).Put(objKey, b); err != nil {
					return err
				}
			}
		}

		if user.QuotaBytes > 0 && user.UsedBytes+deltaBytes > user.QuotaBytes {
			return ErrQuotaExceeded
		}
		user.UsedBytes += deltaBytes
		ub, _ := json.Marshal(user)
		if err := tx.Bucket(bktUsers).Put([]byte(user.ID), ub); err != nil {
			return err
		}

		if snap.ID == "" {
			snap.ID = randomHex(12)
		}
		snap.CreatedAt = now
		sb, _ := json.Marshal(snap)
		return tx.Bucket(bktSnapshots).Put([]byte(snap.UserID+":"+snap.ID), sb)
	})
	if err != nil {
		return nil, err
	}
	return &snap, nil
}

func (m *MetaStore) ListSnapshots(userID string) ([]SnapshotRecord, error) {
	var out []SnapshotRecord
	prefix := []byte(userID + ":")
	err := m.db.View(func(tx *bbolt.Tx) error {
		c := tx.Bucket(bktSnapshots).Cursor()
		for k, v := c.Seek(prefix); k != nil && strings.HasPrefix(string(k), string(prefix)); k, v = c.Next() {
			var s SnapshotRecord
			if err := json.Unmarshal(v, &s); err == nil {
				out = append(out, s)
			}
		}
		return nil
	})
	return out, err
}

func (m *MetaStore) DeleteSnapshot(userID, snapshotID string) ([]string, error) {
	var unreferencedKeys []string
	err := m.db.Update(func(tx *bbolt.Tx) error {
		sKey := []byte(userID + ":" + snapshotID)
		rawSnap := tx.Bucket(bktSnapshots).Get(sKey)
		if rawSnap == nil {
			return ErrNotFound
		}
		var snap SnapshotRecord
		if err := json.Unmarshal(rawSnap, &snap); err != nil {
			return err
		}
		if err := tx.Bucket(bktSnapshots).Delete(sKey); err != nil {
			return err
		}

		rawUser := tx.Bucket(bktUsers).Get([]byte(userID))
		var user UserRecord
		if rawUser != nil {
			_ = json.Unmarshal(rawUser, &user)
		}

		for _, objKey := range snap.ObjectKeys {
			ok := []byte(userID + ":" + objKey)
			rawObj := tx.Bucket(bktObjects).Get(ok)
			if rawObj == nil {
				continue
			}
			var rec ObjectMetaRecord
			if err := json.Unmarshal(rawObj, &rec); err != nil {
				continue
			}
			rec.RefCount--
			if rec.RefCount <= 0 {
				_ = tx.Bucket(bktObjects).Delete(ok)
				unreferencedKeys = append(unreferencedKeys, rec.ObjectKey)
				user.UsedBytes -= rec.SizeBytes
				if user.UsedBytes < 0 {
					user.UsedBytes = 0
				}
			} else {
				b, _ := json.Marshal(rec)
				_ = tx.Bucket(bktObjects).Put(ok, b)
			}
		}

		if rawUser != nil {
			ub, _ := json.Marshal(user)
			_ = tx.Bucket(bktUsers).Put([]byte(userID), ub)
		}
		return nil
	})
	return unreferencedKeys, err
}

func sha256Hex(raw string) string {
	sum := sha256.Sum256([]byte(raw))
	return hex.EncodeToString(sum[:])
}

func (m *MetaStore) CreateProvisionedUser(email, handle, role string, quotaBytes int64, passwordHash string) (*UserRecord, error) {
	normEmail := strings.ToLower(strings.TrimSpace(email))
	normHandle := strings.ToLower(strings.TrimSpace(handle))
	if normHandle == "" {
		normHandle = normEmail
	}
	if normEmail == "" || normHandle == "" {
		return nil, fmt.Errorf("email is required")
	}
	if role != "admin" {
		role = "user"
	}
	var user *UserRecord
	err := m.db.Update(func(tx *bbolt.Tx) error {
		if tx.Bucket(bktUserHandles).Get([]byte(normHandle)) != nil {
			return ErrUserExists
		}
		if tx.Bucket(bktUserEmails).Get([]byte(normEmail)) != nil {
			return ErrUserExists
		}
		now := time.Now().Unix()
		user = &UserRecord{
			ID:            randomHex(16),
			Handle:        normHandle,
			RecoveryEmail: normEmail,
			EmailVerified: true,
			Role:          role,
			Status:        "active",
			PasswordHash:  passwordHash,
			QuotaBytes:    quotaBytes,
			UsedBytes:     0,
			CreatedAt:     now,
		}
		ub, _ := json.Marshal(user)
		if err := tx.Bucket(bktUsers).Put([]byte(user.ID), ub); err != nil {
			return err
		}
		if err := tx.Bucket(bktUserHandles).Put([]byte(normHandle), []byte(user.ID)); err != nil {
			return err
		}
		return tx.Bucket(bktUserEmails).Put([]byte(normEmail), []byte(user.ID))
	})
	return user, err
}

func (m *MetaStore) GetUserByEmail(email string) (*UserRecord, error) {
	norm := strings.ToLower(strings.TrimSpace(email))
	var user UserRecord
	err := m.db.View(func(tx *bbolt.Tx) error {
		uid := tx.Bucket(bktUserEmails).Get([]byte(norm))
		if uid == nil {
			// Fallback scan for legacy records with RecoveryEmail set
			c := tx.Bucket(bktUsers).Cursor()
			for k, v := c.First(); k != nil; k, v = c.Next() {
				var u UserRecord
				if json.Unmarshal(v, &u) == nil && strings.EqualFold(u.RecoveryEmail, norm) {
					user = u
					return nil
				}
			}
			return ErrNotFound
		}
		raw := tx.Bucket(bktUsers).Get(uid)
		if raw == nil {
			return ErrNotFound
		}
		return json.Unmarshal(raw, &user)
	})
	if err != nil {
		return nil, err
	}
	return &user, nil
}

func (m *MetaStore) ListUsers() ([]UserRecord, error) {
	var out []UserRecord
	err := m.db.View(func(tx *bbolt.Tx) error {
		c := tx.Bucket(bktUsers).Cursor()
		for k, v := c.First(); k != nil; k, v = c.Next() {
			var u UserRecord
			if err := json.Unmarshal(v, &u); err == nil {
				u.PasswordHash = ""
				if u.Role == "" {
					u.Role = "user"
				}
				if u.Status == "" {
					u.Status = "active"
				}
				out = append(out, u)
			}
		}
		return nil
	})
	sort.Slice(out, func(i, j int) bool { return out[i].CreatedAt > out[j].CreatedAt })
	return out, err
}

func (m *MetaStore) UpdateUserAdmin(userID string, quotaBytes *int64, status *string, role *string, recoveryEmail *string, passwordHash *string) (*UserRecord, error) {
	var user UserRecord
	err := m.db.Update(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktUsers).Get([]byte(userID))
		if raw == nil {
			return ErrNotFound
		}
		if err := json.Unmarshal(raw, &user); err != nil {
			return err
		}
		if quotaBytes != nil && *quotaBytes >= 0 {
			user.QuotaBytes = *quotaBytes
		}
		if status != nil && (*status == "active" || *status == "suspended") {
			user.Status = *status
		}
		if role != nil && (*role == "user" || *role == "admin") {
			user.Role = *role
		}
		if recoveryEmail != nil {
			newEmail := strings.ToLower(strings.TrimSpace(*recoveryEmail))
			if newEmail != "" && newEmail != strings.ToLower(user.RecoveryEmail) {
				if existing := tx.Bucket(bktUserEmails).Get([]byte(newEmail)); existing != nil && string(existing) != user.ID {
					return ErrUserExists
				}
				if user.RecoveryEmail != "" {
					_ = tx.Bucket(bktUserEmails).Delete([]byte(strings.ToLower(user.RecoveryEmail)))
				}
				_ = tx.Bucket(bktUserEmails).Put([]byte(newEmail), []byte(user.ID))
				user.RecoveryEmail = newEmail
				user.EmailVerified = true
			}
		}
		if passwordHash != nil && *passwordHash != "" {
			user.PasswordHash = *passwordHash
		}
		ub, _ := json.Marshal(user)
		return tx.Bucket(bktUsers).Put([]byte(user.ID), ub)
	})
	if err != nil {
		return nil, err
	}
	user.PasswordHash = ""
	return &user, nil
}

func (m *MetaStore) DeleteUser(userID string) ([]string, error) {
	var objectKeys []string
	err := m.db.Update(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktUsers).Get([]byte(userID))
		if raw == nil {
			return ErrNotFound
		}
		var user UserRecord
		if err := json.Unmarshal(raw, &user); err == nil {
			_ = tx.Bucket(bktUserHandles).Delete([]byte(strings.ToLower(user.Handle)))
			if user.RecoveryEmail != "" {
				_ = tx.Bucket(bktUserEmails).Delete([]byte(strings.ToLower(user.RecoveryEmail)))
			}
		}
		_ = tx.Bucket(bktUsers).Delete([]byte(userID))
		_ = tx.Bucket(bktEnvelopes).Delete([]byte(userID))
		_ = tx.Bucket(bktServerKeys).Delete([]byte(userID))

		deletePrefixed := func(bucketName []byte) {
			b := tx.Bucket(bucketName)
			c := b.Cursor()
			prefix := userID + ":"
			var keys [][]byte
			for k, _ := c.Seek([]byte(prefix)); k != nil && strings.HasPrefix(string(k), prefix); k, _ = c.Next() {
				keys = append(keys, append([]byte(nil), k...))
			}
			for _, k := range keys {
				_ = b.Delete(k)
			}
		}
		deletePrefixed(bktPasskeys)
		deletePrefixed(bktSnapshots)
		deletePrefixed(bktLinkedDevices)

		// Delete user tokens
		tidBucket := tx.Bucket(bktUserTokenByID)
		cTok := tidBucket.Cursor()
		prefix := userID + ":"
		var tokKeys, tokHashes [][]byte
		for k, v := cTok.Seek([]byte(prefix)); k != nil && strings.HasPrefix(string(k), prefix); k, v = cTok.Next() {
			tokKeys = append(tokKeys, append([]byte(nil), k...))
			tokHashes = append(tokHashes, append([]byte(nil), v...))
		}
		for i := range tokKeys {
			_ = tx.Bucket(bktUserTokens).Delete(tokHashes[i])
			_ = tidBucket.Delete(tokKeys[i])
		}

		// Collect object keys and delete object metadata
		objBucket := tx.Bucket(bktObjects)
		cObj := objBucket.Cursor()
		var objKeys [][]byte
		for k, v := cObj.Seek([]byte(prefix)); k != nil && strings.HasPrefix(string(k), prefix); k, v = cObj.Next() {
			var rec ObjectMetaRecord
			if json.Unmarshal(v, &rec) == nil && rec.ObjectKey != "" {
				objectKeys = append(objectKeys, rec.ObjectKey)
			}
			objKeys = append(objKeys, append([]byte(nil), k...))
		}
		for _, k := range objKeys {
			_ = objBucket.Delete(k)
		}

		// Delete active sessions for user
		sessBucket := tx.Bucket(bktSessions)
		cs := sessBucket.Cursor()
		var sessKeys [][]byte
		for k, v := cs.First(); k != nil; k, v = cs.Next() {
			var s SessionRecord
			if json.Unmarshal(v, &s) == nil && s.UserID == userID {
				sessKeys = append(sessKeys, append([]byte(nil), k...))
			}
		}
		for _, k := range sessKeys {
			_ = sessBucket.Delete(k)
		}
		return nil
	})
	return objectKeys, err
}

func (m *MetaStore) BindPasskeyToExistingUser(userID string, cred webauthn.Credential, label string, hasPRF bool, envelopeJSON string) (*UserRecord, error) {
	var user UserRecord
	err := m.db.Update(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktUsers).Get([]byte(userID))
		if raw == nil {
			return ErrNotFound
		}
		if err := json.Unmarshal(raw, &user); err != nil {
			return err
		}
		if user.Status == "suspended" {
			return ErrUserSuspended
		}
		// Prevent overwriting an already-enrolled account's envelope via register endpoint
		if tx.Bucket(bktEnvelopes).Get([]byte(userID)) != nil {
			return ErrUserExists
		}
		now := time.Now().Unix()
		credIDB64 := base64.RawURLEncoding.EncodeToString(cred.ID)
		pk := PasskeyRecord{
			CredentialIDBase64: credIDB64,
			UserID:             userID,
			Label:              label,
			HasPRF:             hasPRF,
			CreatedAt:          now,
			Credential:         cred,
		}
		pkBytes, _ := json.Marshal(pk)
		if err := tx.Bucket(bktPasskeys).Put([]byte(userID+":"+credIDB64), pkBytes); err != nil {
			return err
		}
		if strings.TrimSpace(envelopeJSON) != "" {
			env := EnvelopeRecord{
				UserID:       userID,
				Version:      1,
				EnvelopeJSON: envelopeJSON,
				UpdatedAt:    now,
			}
			eb, _ := json.Marshal(env)
			if err := tx.Bucket(bktEnvelopes).Put([]byte(userID), eb); err != nil {
				return err
			}
		}
		user.LastActiveAt = now
		ub, _ := json.Marshal(user)
		return tx.Bucket(bktUsers).Put([]byte(userID), ub)
	})
	if err != nil {
		return nil, err
	}
	return &user, nil
}

func (m *MetaStore) CreateUserToken(userID, label string, scopes []string, expiresAt int64) (string, *UserTokenRecord, error) {
	if len(scopes) == 0 {
		scopes = []string{"blob", "backup"}
	}
	plaintext := "zph_u_" + randomHex(24)
	hash := sha256Hex(plaintext)
	rec := &UserTokenRecord{
		ID:        randomHex(10),
		UserID:    userID,
		TokenHash: hash,
		Prefix:    plaintext[:12],
		Label:     strings.TrimSpace(label),
		Scopes:    scopes,
		CreatedAt: time.Now().Unix(),
		ExpiresAt: expiresAt,
	}
	err := m.db.Update(func(tx *bbolt.Tx) error {
		if tx.Bucket(bktUsers).Get([]byte(userID)) == nil {
			return ErrNotFound
		}
		b, _ := json.Marshal(rec)
		if err := tx.Bucket(bktUserTokens).Put([]byte(hash), b); err != nil {
			return err
		}
		return tx.Bucket(bktUserTokenByID).Put([]byte(userID+":"+rec.ID), []byte(hash))
	})
	if err != nil {
		return "", nil, err
	}
	rec.TokenHash = ""
	return plaintext, rec, nil
}

func (m *MetaStore) AuthenticateUserToken(plaintext, requiredScope string) (*UserTokenRecord, *UserRecord, error) {
	if strings.TrimSpace(plaintext) == "" {
		return nil, nil, ErrTokenInvalid
	}
	hash := sha256Hex(strings.TrimSpace(plaintext))
	var tok UserTokenRecord
	var user UserRecord
	now := time.Now().Unix()
	err := m.db.View(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktUserTokens).Get([]byte(hash))
		if raw == nil {
			return ErrTokenInvalid
		}
		if err := json.Unmarshal(raw, &tok); err != nil {
			return ErrTokenInvalid
		}
		if tok.RevokedAt > 0 || (tok.ExpiresAt > 0 && now > tok.ExpiresAt) {
			return ErrTokenInvalid
		}
		if requiredScope != "" {
			hasScope := false
			for _, s := range tok.Scopes {
				if s == requiredScope || s == "*" {
					hasScope = true
					break
				}
			}
			if !hasScope {
				return ErrTokenInvalid
			}
		}
		uRaw := tx.Bucket(bktUsers).Get([]byte(tok.UserID))
		if uRaw == nil {
			return ErrTokenInvalid
		}
		if err := json.Unmarshal(uRaw, &user); err != nil {
			return ErrTokenInvalid
		}
		if user.Status == "suspended" {
			return ErrUserSuspended
		}
		return nil
	})
	if err != nil {
		return nil, nil, err
	}
	if now-tok.LastUsedAt >= 300 {
		_ = m.db.Update(func(tx *bbolt.Tx) error {
			raw := tx.Bucket(bktUserTokens).Get([]byte(hash))
			if raw == nil {
				return nil
			}
			var t UserTokenRecord
			if json.Unmarshal(raw, &t) == nil {
				t.LastUsedAt = now
				b, _ := json.Marshal(t)
				_ = tx.Bucket(bktUserTokens).Put([]byte(hash), b)
			}
			return nil
		})
	}
	tok.TokenHash = ""
	user.PasswordHash = ""
	return &tok, &user, nil
}

func (m *MetaStore) ListUserTokens(userID string) ([]UserTokenRecord, error) {
	var out []UserTokenRecord
	prefix := userID + ":"
	err := m.db.View(func(tx *bbolt.Tx) error {
		c := tx.Bucket(bktUserTokenByID).Cursor()
		for k, hash := c.Seek([]byte(prefix)); k != nil && strings.HasPrefix(string(k), prefix); k, hash = c.Next() {
			raw := tx.Bucket(bktUserTokens).Get(hash)
			if raw == nil {
				continue
			}
			var t UserTokenRecord
			if json.Unmarshal(raw, &t) == nil {
				t.TokenHash = ""
				out = append(out, t)
			}
		}
		return nil
	})
	sort.Slice(out, func(i, j int) bool { return out[i].CreatedAt > out[j].CreatedAt })
	return out, err
}

func (m *MetaStore) RevokeUserToken(userID, tokenID string) error {
	return m.db.Update(func(tx *bbolt.Tx) error {
		hash := tx.Bucket(bktUserTokenByID).Get([]byte(userID + ":" + tokenID))
		if hash == nil {
			return ErrNotFound
		}
		raw := tx.Bucket(bktUserTokens).Get(hash)
		if raw == nil {
			return ErrNotFound
		}
		var t UserTokenRecord
		if err := json.Unmarshal(raw, &t); err != nil {
			return err
		}
		t.RevokedAt = time.Now().Unix()
		b, _ := json.Marshal(t)
		return tx.Bucket(bktUserTokens).Put(hash, b)
	})
}

func (m *MetaStore) UpsertLinkedDevice(rec LinkedDeviceRecord) error {
	if strings.TrimSpace(rec.DeviceID) == "" || strings.TrimSpace(rec.UserID) == "" {
		return fmt.Errorf("device_id and user_id are required")
	}
	rec.LastSeenAt = time.Now().Unix()
	return m.db.Update(func(tx *bbolt.Tx) error {
		key := []byte(rec.UserID + ":" + rec.DeviceID)
		if existingRaw := tx.Bucket(bktLinkedDevices).Get(key); existingRaw != nil {
			var prev LinkedDeviceRecord
			if json.Unmarshal(existingRaw, &prev) == nil && prev.RevokedAt > 0 {
				return ErrTokenInvalid
			}
		}
		b, _ := json.Marshal(rec)
		return tx.Bucket(bktLinkedDevices).Put(key, b)
	})
}

func (m *MetaStore) ListLinkedDevices(userID string) ([]LinkedDeviceRecord, error) {
	var out []LinkedDeviceRecord
	prefix := userID + ":"
	err := m.db.View(func(tx *bbolt.Tx) error {
		c := tx.Bucket(bktLinkedDevices).Cursor()
		for k, v := c.Seek([]byte(prefix)); k != nil && strings.HasPrefix(string(k), prefix); k, v = c.Next() {
			var d LinkedDeviceRecord
			if json.Unmarshal(v, &d) == nil {
				out = append(out, d)
			}
		}
		return nil
	})
	sort.Slice(out, func(i, j int) bool { return out[i].LastSeenAt > out[j].LastSeenAt })
	return out, err
}

func (m *MetaStore) RevokeLinkedDevice(userID, deviceID string) error {
	return m.db.Update(func(tx *bbolt.Tx) error {
		key := []byte(userID + ":" + deviceID)
		raw := tx.Bucket(bktLinkedDevices).Get(key)
		if raw == nil {
			return ErrNotFound
		}
		var d LinkedDeviceRecord
		if err := json.Unmarshal(raw, &d); err != nil {
			return err
		}
		now := time.Now().Unix()
		d.RevokedAt = now
		b, _ := json.Marshal(d)
		if err := tx.Bucket(bktLinkedDevices).Put(key, b); err != nil {
			return err
		}
		if d.TokenID != "" {
			if hash := tx.Bucket(bktUserTokenByID).Get([]byte(userID + ":" + d.TokenID)); hash != nil {
				if tRaw := tx.Bucket(bktUserTokens).Get(hash); tRaw != nil {
					var t UserTokenRecord
					if json.Unmarshal(tRaw, &t) == nil {
						t.RevokedAt = now
						tb, _ := json.Marshal(t)
						_ = tx.Bucket(bktUserTokens).Put(hash, tb)
					}
				}
			}
		}
		return nil
	})
}

func (m *MetaStore) AppendAuditLog(rec AuditLogRecord) {
	if rec.ID == "" {
		rec.ID = randomHex(6)
	}
	if rec.CreatedAt == 0 {
		rec.CreatedAt = time.Now().Unix()
	}
	key := fmt.Sprintf("%020d:%s", time.Now().UnixNano(), rec.ID)
	_ = m.db.Update(func(tx *bbolt.Tx) error {
		b, _ := json.Marshal(rec)
		return tx.Bucket(bktAuditLogs).Put([]byte(key), b)
	})
}

func (m *MetaStore) ListAuditLogs(limit int) ([]AuditLogRecord, error) {
	if limit <= 0 || limit > 500 {
		limit = 100
	}
	var out []AuditLogRecord
	err := m.db.View(func(tx *bbolt.Tx) error {
		c := tx.Bucket(bktAuditLogs).Cursor()
		for k, v := c.Last(); k != nil && len(out) < limit; k, v = c.Prev() {
			var r AuditLogRecord
			if json.Unmarshal(v, &r) == nil {
				out = append(out, r)
			}
		}
		return nil
	})
	return out, err
}

func (m *MetaStore) CountTotalStorageUsed() (totalUsers int, totalUsed int64, totalQuota int64, activeTokens int) {
	_ = m.db.View(func(tx *bbolt.Tx) error {
		cu := tx.Bucket(bktUsers).Cursor()
		for k, v := cu.First(); k != nil; k, v = cu.Next() {
			var u UserRecord
			if json.Unmarshal(v, &u) == nil {
				totalUsers++
				totalUsed += u.UsedBytes
				totalQuota += u.QuotaBytes
			}
		}
		now := time.Now().Unix()
		ct := tx.Bucket(bktUserTokens).Cursor()
		for k, v := ct.First(); k != nil; k, v = ct.Next() {
			var t UserTokenRecord
			if json.Unmarshal(v, &t) == nil && t.RevokedAt == 0 && (t.ExpiresAt == 0 || t.ExpiresAt > now) {
				activeTokens++
			}
		}
		return nil
	})
	return
}

func (m *MetaStore) CreatePasswordResetToken(userID string, ttl time.Duration) (string, error) {
	if ttl <= 0 {
		ttl = 24 * time.Hour
	}
	plaintext := "zph_pr_" + randomHex(24)
	hash := sha256Hex(plaintext)
	rec := PasswordResetRecord{
		TokenHash: hash,
		UserID:    userID,
		ExpiresAt: time.Now().Add(ttl).Unix(),
	}
	err := m.db.Update(func(tx *bbolt.Tx) error {
		if tx.Bucket(bktUsers).Get([]byte(userID)) == nil {
			return ErrNotFound
		}
		b, _ := json.Marshal(rec)
		return tx.Bucket(bktPasswordResets).Put([]byte(hash), b)
	})
	if err != nil {
		return "", err
	}
	return plaintext, nil
}

func (m *MetaStore) ValidatePasswordResetToken(plaintext string) (*UserRecord, error) {
	if strings.TrimSpace(plaintext) == "" {
		return nil, ErrTokenInvalid
	}
	hash := sha256Hex(strings.TrimSpace(plaintext))
	var user UserRecord
	now := time.Now().Unix()
	err := m.db.View(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktPasswordResets).Get([]byte(hash))
		if raw == nil {
			return ErrTokenInvalid
		}
		var rec PasswordResetRecord
		if err := json.Unmarshal(raw, &rec); err != nil {
			return ErrTokenInvalid
		}
		if rec.UsedAt > 0 || now > rec.ExpiresAt {
			return ErrTokenInvalid
		}
		uRaw := tx.Bucket(bktUsers).Get([]byte(rec.UserID))
		if uRaw == nil {
			return ErrNotFound
		}
		if err := json.Unmarshal(uRaw, &user); err != nil {
			return ErrNotFound
		}
		if user.Status == "suspended" {
			return ErrUserSuspended
		}
		return nil
	})
	if err != nil {
		return nil, err
	}
	user.PasswordHash = ""
	return &user, nil
}

func (m *MetaStore) ConsumePasswordResetToken(plaintext, newPasswordHash string) (*UserRecord, error) {
	if strings.TrimSpace(plaintext) == "" || strings.TrimSpace(newPasswordHash) == "" {
		return nil, ErrTokenInvalid
	}
	hash := sha256Hex(strings.TrimSpace(plaintext))
	var user UserRecord
	now := time.Now().Unix()
	err := m.db.Update(func(tx *bbolt.Tx) error {
		raw := tx.Bucket(bktPasswordResets).Get([]byte(hash))
		if raw == nil {
			return ErrTokenInvalid
		}
		var rec PasswordResetRecord
		if err := json.Unmarshal(raw, &rec); err != nil {
			return ErrTokenInvalid
		}
		if rec.UsedAt > 0 || now > rec.ExpiresAt {
			return ErrTokenInvalid
		}
		uRaw := tx.Bucket(bktUsers).Get([]byte(rec.UserID))
		if uRaw == nil {
			return ErrNotFound
		}
		if err := json.Unmarshal(uRaw, &user); err != nil {
			return ErrNotFound
		}
		if user.Status == "suspended" {
			return ErrUserSuspended
		}
		user.PasswordHash = newPasswordHash
		ub, _ := json.Marshal(user)
		if err := tx.Bucket(bktUsers).Put([]byte(user.ID), ub); err != nil {
			return err
		}
		rec.UsedAt = now
		rb, _ := json.Marshal(rec)
		return tx.Bucket(bktPasswordResets).Put([]byte(hash), rb)
	})
	if err != nil {
		return nil, err
	}
	user.PasswordHash = ""
	return &user, nil
}
