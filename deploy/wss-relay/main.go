package main

import (
	"bufio"
	"bytes"
	"context"
	"crypto/sha1"
	"crypto/subtle"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"os/signal"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"
)

const wsGUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

const (
	opContinuation = 0x0
	opText         = 0x1
	opBinary       = 0x2
	opClose        = 0x8
	opPing         = 0x9
	opPong         = 0xA
)

type Config struct {
	ListenAddr           string
	RelayPath            string
	AuthToken            string
	AllowUnauthenticated bool
	MaxFrameBytes        int
	QueueMaxPerPeer      int
	QueueMaxGlobal       int
	QueueTTL             time.Duration
	MaxPeers             int
	PingInterval         time.Duration
	ReadTimeout          time.Duration
	WriteTimeout         time.Duration
}

func loadConfigFromEnv() Config {
	return Config{
		ListenAddr:           envString("RELAY_LISTEN_ADDR", ":8080"),
		RelayPath:            normalizePath(envString("RELAY_PATH", "/p2p/v1/relay")),
		AuthToken:            strings.TrimSpace(os.Getenv("RELAY_AUTH_TOKEN")),
		AllowUnauthenticated: envBool("RELAY_ALLOW_UNAUTHENTICATED", false),
		MaxFrameBytes:        envInt("RELAY_MAX_FRAME_BYTES", 1048576, 4096, 8*1048576),
		QueueMaxPerPeer:      envInt("RELAY_QUEUE_MAX_PER_PEER", 32, 1, 256),
		QueueMaxGlobal:       envInt("RELAY_QUEUE_MAX_GLOBAL", 1024, 16, 16384),
		QueueTTL:             time.Duration(envInt("RELAY_QUEUE_TTL_SEC", 120, 10, 600)) * time.Second,
		MaxPeers:             envInt("RELAY_MAX_PEERS", 1000, 10, 10000),
		PingInterval:         time.Duration(envInt("RELAY_PING_INTERVAL_SEC", 25, 5, 120)) * time.Second,
		ReadTimeout:          time.Duration(envInt("RELAY_READ_TIMEOUT_SEC", 65, 15, 300)) * time.Second,
		WriteTimeout:         10 * time.Second,
	}
}

func envBool(key string, fallback bool) bool {
	raw := strings.TrimSpace(strings.ToLower(os.Getenv(key)))
	switch raw {
	case "true", "1", "yes":
		return true
	case "false", "0", "no":
		return false
	default:
		return fallback
	}
}

func envString(key, fallback string) string {
	val := strings.TrimSpace(os.Getenv(key))
	if val == "" {
		return fallback
	}
	return val
}

func envInt(key string, fallback, minVal, maxVal int) int {
	raw := strings.TrimSpace(os.Getenv(key))
	if raw == "" {
		return fallback
	}
	parsed, err := strconv.Atoi(raw)
	if err != nil {
		return fallback
	}
	if parsed < minVal {
		return minVal
	}
	if parsed > maxVal {
		return maxVal
	}
	return parsed
}

func normalizePath(path string) string {
	if path == "" {
		return "/p2p/v1/relay"
	}
	if !strings.HasPrefix(path, "/") {
		return "/" + path
	}
	return path
}

func isValidPeerID(peerID string) bool {
	if len(peerID) == 0 || len(peerID) > 64 {
		return false
	}
	for i := 0; i < len(peerID); i++ {
		c := peerID[i]
		isAlpha := (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
		isNum := c >= '0' && c <= '9'
		if !isAlpha && !isNum && c != '-' && c != '_' {
			return false
		}
	}
	return true
}

type RelayFrame struct {
	Type         string          `json:"type"`
	Envelope     json.RawMessage `json:"envelope,omitempty"`
	AckMessageID string          `json:"ackMessageId,omitempty"`
	Status       string          `json:"status,omitempty"`
	Error        string          `json:"error,omitempty"`
	Timestamp    int64           `json:"timestamp,omitempty"`
}

type EnvelopeMeta struct {
	MessageID    string `json:"messageId"`
	SenderPeerID string `json:"senderPeerId"`
	TargetPeerID string `json:"targetPeerId"`
	Topic        string `json:"topic"`
}

type outboundFrame struct {
	opcode  byte
	payload []byte
}

type PeerConn struct {
	peerID string
	conn   net.Conn
	br     *bufio.Reader
	sendCh chan outboundFrame
	closed chan struct{}
	once   sync.Once
}

func (p *PeerConn) enqueue(opcode byte, payload []byte) bool {
	select {
	case <-p.closed:
		return false
	default:
	}
	select {
	case p.sendCh <- outboundFrame{opcode: opcode, payload: payload}:
		return true
	case <-p.closed:
		return false
	default:
		return false
	}
}

func (p *PeerConn) close() {
	p.once.Do(func() {
		close(p.closed)
		_ = p.conn.Close()
	})
}

type queuedEnvelope struct {
	frameBytes []byte
	expiresAt  time.Time
}

type Hub struct {
	cfg        Config
	mu         sync.Mutex
	peers      map[string]*PeerConn
	queues     map[string][]queuedEnvelope
	totalQueue int
}

func NewHub(cfg Config) *Hub {
	return &Hub{
		cfg:    cfg,
		peers:  make(map[string]*PeerConn),
		queues: make(map[string][]queuedEnvelope),
	}
}

func (h *Hub) Stats() (connectedPeers int, queuedEnvelopes int) {
	h.mu.Lock()
	defer h.mu.Unlock()
	h.pruneExpiredLocked(time.Now())
	return len(h.peers), h.totalQueue
}

func (h *Hub) Register(client *PeerConn) (replaced *PeerConn, queued [][]byte, ok bool) {
	h.mu.Lock()
	defer h.mu.Unlock()

	key := strings.ToLower(client.peerID)
	existing, exists := h.peers[key]
	if !exists && len(h.peers) >= h.cfg.MaxPeers {
		return nil, nil, false
	}
	if exists {
		replaced = existing
	}
	h.peers[key] = client

	now := time.Now()
	if q, hasQ := h.queues[key]; hasQ {
		for _, item := range q {
			if now.Before(item.expiresAt) {
				queued = append(queued, item.frameBytes)
			}
		}
		h.totalQueue -= len(q)
		if h.totalQueue < 0 {
			h.totalQueue = 0
		}
		delete(h.queues, key)
	}
	return replaced, queued, true
}

func (h *Hub) Unregister(client *PeerConn) {
	h.mu.Lock()
	defer h.mu.Unlock()
	key := strings.ToLower(client.peerID)
	if current, exists := h.peers[key]; exists && current == client {
		delete(h.peers, key)
	}
}

func (h *Hub) Route(targetPeerID string, rawEnvelope json.RawMessage) (status string) {
	deliverFrame := RelayFrame{
		Type:      "deliver",
		Envelope:  rawEnvelope,
		Timestamp: time.Now().UnixMilli(),
	}
	frameBytes, err := json.Marshal(deliverFrame)
	if err != nil {
		return "error"
	}

	key := strings.ToLower(targetPeerID)

	h.mu.Lock()
	target := h.peers[key]
	if target != nil {
		sent := target.enqueue(opText, frameBytes)
		h.mu.Unlock()
		if sent {
			return "delivered_live"
		}
		// Target send queue full / closing: fall through to short-TTL queue
		h.mu.Lock()
	}

	now := time.Now()
	h.pruneExpiredLocked(now)

	q := h.queues[key]
	if len(q) >= h.cfg.QueueMaxPerPeer {
		q = q[1:]
		h.totalQueue--
	}
	if h.totalQueue >= h.cfg.QueueMaxGlobal {
		h.evictOldestGlobalLocked()
	}
	q = append(q, queuedEnvelope{
		frameBytes: frameBytes,
		expiresAt:  now.Add(h.cfg.QueueTTL),
	})
	h.queues[key] = q
	h.totalQueue++
	h.mu.Unlock()
	return "queued"
}

func (h *Hub) PruneExpired() {
	h.mu.Lock()
	defer h.mu.Unlock()
	h.pruneExpiredLocked(time.Now())
}

func (h *Hub) pruneExpiredLocked(now time.Time) {
	for key, q := range h.queues {
		kept := q[:0]
		for _, item := range q {
			if now.Before(item.expiresAt) {
				kept = append(kept, item)
			} else {
				h.totalQueue--
			}
		}
		if len(kept) == 0 {
			delete(h.queues, key)
		} else {
			h.queues[key] = kept
		}
	}
	if h.totalQueue < 0 {
		h.totalQueue = 0
	}
}

func (h *Hub) evictOldestGlobalLocked() {
	var oldestKey string
	var oldestTime time.Time
	first := true
	for key, q := range h.queues {
		if len(q) == 0 {
			continue
		}
		if first || q[0].expiresAt.Before(oldestTime) {
			oldestKey = key
			oldestTime = q[0].expiresAt
			first = false
		}
	}
	if oldestKey == "" {
		return
	}
	q := h.queues[oldestKey]
	if len(q) <= 1 {
		delete(h.queues, oldestKey)
	} else {
		h.queues[oldestKey] = q[1:]
	}
	h.totalQueue--
	if h.totalQueue < 0 {
		h.totalQueue = 0
	}
}

func (h *Hub) CloseAll() {
	h.mu.Lock()
	conns := make([]*PeerConn, 0, len(h.peers))
	for _, c := range h.peers {
		conns = append(conns, c)
	}
	h.peers = make(map[string]*PeerConn)
	h.mu.Unlock()
	for _, c := range conns {
		c.enqueue(opClose, formatClosePayload(1001, "server shutting down"))
		c.close()
	}
}

func checkAuthToken(r *http.Request, expected string, allowUnauthenticated bool) bool {
	if expected == "" {
		return allowUnauthenticated
	}
	provided := ""
	authHeader := strings.TrimSpace(r.Header.Get("Authorization"))
	if len(authHeader) > 7 && strings.EqualFold(authHeader[:7], "Bearer ") {
		provided = strings.TrimSpace(authHeader[7:])
	}
	if provided == "" {
		provided = strings.TrimSpace(r.Header.Get("X-ZopHop-Relay-Token"))
	}
	return subtle.ConstantTimeCompare([]byte(provided), []byte(expected)) == 1
}

func headerContainsToken(r *http.Request, name, token string) bool {
	for _, val := range r.Header.Values(name) {
		for _, part := range strings.Split(val, ",") {
			if strings.EqualFold(strings.TrimSpace(part), token) {
				return true
			}
		}
	}
	return false
}

func computeWebSocketAccept(key string) string {
	h := sha1.New()
	_, _ = io.WriteString(h, key)
	_, _ = io.WriteString(h, wsGUID)
	return base64.StdEncoding.EncodeToString(h.Sum(nil))
}

func formatClosePayload(code uint16, reason string) []byte {
	if len(reason) > 123 {
		reason = reason[:123]
	}
	buf := make([]byte, 2+len(reason))
	binary.BigEndian.PutUint16(buf[:2], code)
	copy(buf[2:], reason)
	return buf
}

func writeWSFrame(conn net.Conn, opcode byte, payload []byte, writeTimeout time.Duration) error {
	header := make([]byte, 0, 10)
	header = append(header, 0x80|opcode)
	n := len(payload)
	switch {
	case n < 126:
		header = append(header, byte(n))
	case n <= 65535:
		header = append(header, 126, byte(n>>8), byte(n))
	default:
		header = append(header, 127)
		var lenBuf [8]byte
		binary.BigEndian.PutUint64(lenBuf[:], uint64(n))
		header = append(header, lenBuf[:]...)
	}
	if err := conn.SetWriteDeadline(time.Now().Add(writeTimeout)); err != nil {
		return err
	}
	if _, err := conn.Write(header); err != nil {
		return err
	}
	if n > 0 {
		if _, err := conn.Write(payload); err != nil {
			return err
		}
	}
	return nil
}

func readWSFrame(br *bufio.Reader, maxBytes int) (fin bool, opcode byte, payload []byte, err error) {
	var hdr [2]byte
	if _, err = io.ReadFull(br, hdr[:]); err != nil {
		return false, 0, nil, err
	}
	fin = (hdr[0] & 0x80) != 0
	opcode = hdr[0] & 0x0F
	masked := (hdr[1] & 0x80) != 0
	length := uint64(hdr[1] & 0x7F)

	switch length {
	case 126:
		var ext [2]byte
		if _, err = io.ReadFull(br, ext[:]); err != nil {
			return false, 0, nil, err
		}
		length = uint64(binary.BigEndian.Uint16(ext[:]))
	case 127:
		var ext [8]byte
		if _, err = io.ReadFull(br, ext[:]); err != nil {
			return false, 0, nil, err
		}
		length = binary.BigEndian.Uint64(ext[:])
	}

	if opcode >= 0x8 && length > 125 {
		return false, 0, nil, errors.New("control frame too large")
	}
	if length > uint64(maxBytes) {
		return false, 0, nil, fmt.Errorf("frame exceeds limit (%d > %d)", length, maxBytes)
	}

	var maskKey [4]byte
	if masked {
		if _, err = io.ReadFull(br, maskKey[:]); err != nil {
			return false, 0, nil, err
		}
	}

	payload = make([]byte, int(length))
	if length > 0 {
		if _, err = io.ReadFull(br, payload); err != nil {
			return false, 0, nil, err
		}
		if masked {
			for i := range payload {
				payload[i] ^= maskKey[i%4]
			}
		}
	}
	return fin, opcode, payload, nil
}

func sendRelayJSON(client *PeerConn, frame RelayFrame) {
	data, err := json.Marshal(frame)
	if err != nil {
		return
	}
	client.enqueue(opText, data)
}

func handleRelayTextMessage(hub *Hub, client *PeerConn, data []byte) {
	var frame RelayFrame
	if err := json.Unmarshal(data, &frame); err != nil {
		sendRelayJSON(client, RelayFrame{
			Type:      "error",
			Error:     "invalid relay JSON frame",
			Timestamp: time.Now().UnixMilli(),
		})
		return
	}

	switch strings.ToLower(strings.TrimSpace(frame.Type)) {
	case "ping":
		sendRelayJSON(client, RelayFrame{
			Type:      "pong",
			Timestamp: time.Now().UnixMilli(),
		})
	case "ack":
		// Client acknowledged receipt of a delivered envelope.
	case "deliver":
		if len(frame.Envelope) == 0 {
			sendRelayJSON(client, RelayFrame{
				Type:      "error",
				Error:     "missing envelope",
				Timestamp: time.Now().UnixMilli(),
			})
			return
		}
		var meta EnvelopeMeta
		if err := json.Unmarshal(frame.Envelope, &meta); err != nil {
			sendRelayJSON(client, RelayFrame{
				Type:      "error",
				Error:     "invalid envelope JSON",
				Timestamp: time.Now().UnixMilli(),
			})
			return
		}
		if meta.MessageID == "" || !isValidPeerID(meta.TargetPeerID) {
			sendRelayJSON(client, RelayFrame{
				Type:         "error",
				AckMessageID: meta.MessageID,
				Error:        "invalid messageId or targetPeerId",
				Timestamp:    time.Now().UnixMilli(),
			})
			return
		}
		if !strings.EqualFold(strings.TrimSpace(meta.SenderPeerID), client.peerID) {
			sendRelayJSON(client, RelayFrame{
				Type:         "error",
				AckMessageID: meta.MessageID,
				Error:        "senderPeerId mismatch",
				Timestamp:    time.Now().UnixMilli(),
			})
			return
		}

		status := hub.Route(meta.TargetPeerID, frame.Envelope)
		if status == "error" {
			sendRelayJSON(client, RelayFrame{
				Type:         "error",
				AckMessageID: meta.MessageID,
				Error:        "failed to route envelope",
				Timestamp:    time.Now().UnixMilli(),
			})
			return
		}
		sendRelayJSON(client, RelayFrame{
			Type:         "ack",
			AckMessageID: meta.MessageID,
			Status:       status,
			Timestamp:    time.Now().UnixMilli(),
		})
	default:
		sendRelayJSON(client, RelayFrame{
			Type:      "error",
			Error:     "unsupported relay frame type",
			Timestamp: time.Now().UnixMilli(),
		})
	}
}

func serveRelayConnection(hub *Hub, cfg Config, client *PeerConn, queued [][]byte) {
	defer func() {
		hub.Unregister(client)
		client.close()
	}()

	var wg sync.WaitGroup
	wg.Add(1)
	go func() {
		defer wg.Done()
		ticker := time.NewTicker(cfg.PingInterval)
		defer ticker.Stop()
		for {
			select {
			case frame := <-client.sendCh:
				if err := writeWSFrame(client.conn, frame.opcode, frame.payload, cfg.WriteTimeout); err != nil {
					client.close()
					return
				}
			case <-ticker.C:
				if err := writeWSFrame(client.conn, opPing, []byte("keepalive"), cfg.WriteTimeout); err != nil {
					client.close()
					return
				}
			case <-client.closed:
				return
			}
		}
	}()

	for _, rawFrame := range queued {
		client.enqueue(opText, rawFrame)
	}

	var fragBuf bytes.Buffer
	inFragment := false
	for {
		_ = client.conn.SetReadDeadline(time.Now().Add(cfg.ReadTimeout))
		fin, opcode, payload, err := readWSFrame(client.br, cfg.MaxFrameBytes)
		if err != nil {
			break
		}

		switch opcode {
		case opPing:
			client.enqueue(opPong, payload)
		case opPong:
			// Read deadline already refreshed above
		case opClose:
			client.enqueue(opClose, formatClosePayload(1000, "bye"))
			client.close()
			wg.Wait()
			return
		case opText:
			if inFragment {
				fragBuf.Reset()
				inFragment = false
			}
			if fin {
				handleRelayTextMessage(hub, client, payload)
			} else {
				fragBuf.Write(payload)
				inFragment = true
			}
		case opContinuation:
			if !inFragment {
				continue
			}
			if fragBuf.Len()+len(payload) > cfg.MaxFrameBytes {
				fragBuf.Reset()
				inFragment = false
				client.enqueue(opClose, formatClosePayload(1009, "message too big"))
				client.close()
				wg.Wait()
				return
			}
			fragBuf.Write(payload)
			if fin {
				msg := append([]byte(nil), fragBuf.Bytes()...)
				fragBuf.Reset()
				inFragment = false
				handleRelayTextMessage(hub, client, msg)
			}
		case opBinary:
			sendRelayJSON(client, RelayFrame{
				Type:      "error",
				Error:     "binary frames are not supported",
				Timestamp: time.Now().UnixMilli(),
			})
		}
	}

	client.close()
	wg.Wait()
}

func newRelayMux(cfg Config, hub *Hub) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/healthz", func(w http.ResponseWriter, r *http.Request) {
		peers, queued := hub.Stats()
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(http.StatusOK)
		_ = json.NewEncoder(w).Encode(map[string]any{
			"status":          "ok",
			"connectedPeers":  peers,
			"queuedEnvelopes": queued,
		})
	})

	mux.HandleFunc(cfg.RelayPath, func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodGet {
			http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
			return
		}
		if !checkAuthToken(r, cfg.AuthToken, cfg.AllowUnauthenticated) {
			http.Error(w, "unauthorized", http.StatusUnauthorized)
			return
		}
		if !headerContainsToken(r, "Connection", "upgrade") ||
			!strings.EqualFold(strings.TrimSpace(r.Header.Get("Upgrade")), "websocket") {
			http.Error(w, "websocket upgrade required", http.StatusUpgradeRequired)
			return
		}
		wsKey := strings.TrimSpace(r.Header.Get("Sec-WebSocket-Key"))
		if wsKey == "" {
			http.Error(w, "missing Sec-WebSocket-Key", http.StatusBadRequest)
			return
		}

		peerID := strings.TrimSpace(r.Header.Get("X-ZopHop-Peer-Id"))
		if peerID == "" {
			peerID = strings.TrimSpace(r.URL.Query().Get("peerId"))
		}
		if !isValidPeerID(peerID) {
			http.Error(w, "invalid or missing X-ZopHop-Peer-Id", http.StatusBadRequest)
			return
		}

		hj, ok := w.(http.Hijacker)
		if !ok {
			http.Error(w, "hijacking unsupported", http.StatusInternalServerError)
			return
		}
		conn, rw, err := hj.Hijack()
		if err != nil {
			return
		}

		accept := computeWebSocketAccept(wsKey)
		resp := "HTTP/1.1 101 Switching Protocols\r\n" +
			"Upgrade: websocket\r\n" +
			"Connection: Upgrade\r\n" +
			"Sec-WebSocket-Accept: " + accept + "\r\n\r\n"
		_ = conn.SetWriteDeadline(time.Now().Add(cfg.WriteTimeout))
		if _, err := rw.WriteString(resp); err != nil {
			_ = conn.Close()
			return
		}
		if err := rw.Flush(); err != nil {
			_ = conn.Close()
			return
		}

		client := &PeerConn{
			peerID: peerID,
			conn:   conn,
			br:     rw.Reader,
			sendCh: make(chan outboundFrame, 64),
			closed: make(chan struct{}),
		}

		replaced, queued, registered := hub.Register(client)
		if !registered {
			_ = writeWSFrame(conn, opClose, formatClosePayload(1013, "relay capacity reached"), cfg.WriteTimeout)
			client.close()
			return
		}
		if replaced != nil {
			replaced.enqueue(opClose, formatClosePayload(1000, "superseded by new session"))
			replaced.close()
		}

		serveRelayConnection(hub, cfg, client, queued)
	})
	return mux
}

func runHealthcheck(listenAddr string) int {
	host, port, err := net.SplitHostPort(listenAddr)
	if err != nil || port == "" {
		port = "8080"
	}
	if host == "" || host == "0.0.0.0" || host == "::" {
		host = "127.0.0.1"
	}
	client := &http.Client{Timeout: 2 * time.Second}
	resp, err := client.Get("http://" + net.JoinHostPort(host, port) + "/healthz")
	if err != nil {
		return 1
	}
	_ = resp.Body.Close()
	if resp.StatusCode == http.StatusOK {
		return 0
	}
	return 1
}

func main() {
	healthcheckFlag := flag.Bool("healthcheck", false, "run local healthcheck probe and exit")
	allowUnauthFlag := flag.Bool("allow-unauthenticated", false, "explicitly permit running without RELAY_AUTH_TOKEN")
	flag.Parse()

	cfg := loadConfigFromEnv()
	if *allowUnauthFlag {
		cfg.AllowUnauthenticated = true
	}
	if *healthcheckFlag {
		os.Exit(runHealthcheck(cfg.ListenAddr))
	}
	if cfg.AuthToken == "" && !cfg.AllowUnauthenticated {
		log.Fatalf("[wss-relay] Refusing to start with empty RELAY_AUTH_TOKEN (set RELAY_AUTH_TOKEN or pass --allow-unauthenticated / RELAY_ALLOW_UNAUTHENTICATED=true)")
	}

	hub := NewHub(cfg)
	server := &http.Server{
		Addr:              cfg.ListenAddr,
		Handler:           newRelayMux(cfg, hub),
		ReadHeaderTimeout: 10 * time.Second,
	}

	stopCleaner := make(chan struct{})
	go func() {
		ticker := time.NewTicker(30 * time.Second)
		defer ticker.Stop()
		for {
			select {
			case <-ticker.C:
				hub.PruneExpired()
			case <-stopCleaner:
				return
			}
		}
	}()

	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	go func() {
		<-sigCh
		close(stopCleaner)
		hub.CloseAll()
		ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		if err := server.Shutdown(ctx); err != nil {
			_ = server.Close()
		}
	}()

	log.Printf("[wss-relay] Listening on %s (path=%s auth=%v maxFrame=%dB queueTTL=%s)",
		cfg.ListenAddr, cfg.RelayPath, cfg.AuthToken != "", cfg.MaxFrameBytes, cfg.QueueTTL)
	if err := server.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
		log.Fatalf("[wss-relay] Server failed: %v", err)
	}
}
