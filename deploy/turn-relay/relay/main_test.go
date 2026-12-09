package main

import (
	"bufio"
	"crypto/rand"
	"encoding/binary"
	"encoding/json"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func dialTestWS(t *testing.T, serverURL, path, peerID, token string) (net.Conn, *bufio.Reader) {
	t.Helper()
	addr := strings.TrimPrefix(serverURL, "http://")
	conn, err := net.DialTimeout("tcp", addr, 2*time.Second)
	if err != nil {
		t.Fatalf("dial failed: %v", err)
	}
	req := "GET " + path + " HTTP/1.1\r\n" +
		"Host: " + addr + "\r\n" +
		"Upgrade: websocket\r\n" +
		"Connection: Upgrade\r\n" +
		"Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
		"Sec-WebSocket-Version: 13\r\n"
	if peerID != "" {
		req += "X-ZopHop-Peer-Id: " + peerID + "\r\n"
	}
	if token != "" {
		req += "Authorization: Bearer " + token + "\r\n"
	}
	req += "\r\n"
	if _, err := conn.Write([]byte(req)); err != nil {
		_ = conn.Close()
		t.Fatalf("write upgrade failed: %v", err)
	}
	br := bufio.NewReader(conn)
	resp, err := http.ReadResponse(br, nil)
	if err != nil {
		_ = conn.Close()
		t.Fatalf("read upgrade response failed: %v", err)
	}
	if resp.StatusCode != http.StatusSwitchingProtocols {
		_ = conn.Close()
		t.Fatalf("expected 101, got %d", resp.StatusCode)
	}
	return conn, br
}

func writeClientMaskedText(t *testing.T, conn net.Conn, text string) {
	t.Helper()
	payload := []byte(text)
	var mask [4]byte
	_, _ = rand.Read(mask[:])
	header := []byte{0x80 | opText}
	n := len(payload)
	switch {
	case n < 126:
		header = append(header, 0x80|byte(n))
	default:
		header = append(header, 0x80|126, byte(n>>8), byte(n))
	}
	header = append(header, mask[:]...)
	masked := make([]byte, len(payload))
	for i := range payload {
		masked[i] = payload[i] ^ mask[i%4]
	}
	if _, err := conn.Write(append(header, masked...)); err != nil {
		t.Fatalf("write client frame failed: %v", err)
	}
}

func readServerText(t *testing.T, br *bufio.Reader, conn net.Conn) RelayFrame {
	t.Helper()
	_ = conn.SetReadDeadline(time.Now().Add(2 * time.Second))
	for {
		_, opcode, payload, err := readWSFrame(br, 1048576)
		if err != nil {
			t.Fatalf("read frame failed: %v", err)
		}
		if opcode == opPing {
			continue
		}
		if opcode != opText {
			t.Fatalf("expected text frame, got opcode %d", opcode)
		}
		var f RelayFrame
		if err := json.Unmarshal(payload, &f); err != nil {
			t.Fatalf("unmarshal relay frame failed: %v", err)
		}
		return f
	}
}

func TestRelayLiveDeliveryAndOfflineQueueFlush(t *testing.T) {
	cfg := Config{
		ListenAddr:      ":0",
		RelayPath:       "/p2p/v1/relay",
		AuthToken:       "secret-token",
		MaxFrameBytes:   1048576,
		QueueMaxPerPeer: 8,
		QueueMaxGlobal:  64,
		QueueTTL:        30 * time.Second,
		MaxPeers:        100,
		PingInterval:    20 * time.Second,
		ReadTimeout:     60 * time.Second,
		WriteTimeout:    5 * time.Second,
	}
	hub := NewHub(cfg)
	srv := httptest.NewServer(newRelayMux(cfg, hub))
	defer srv.Close()

	// Unauthorized peer check
	resp, err := http.Get(srv.URL + "/p2p/v1/relay")
	if err != nil {
		t.Fatalf("http get failed: %v", err)
	}
	_ = resp.Body.Close()
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("expected 401 without token, got %d", resp.StatusCode)
	}

	// Peer A connects
	connA, brA := dialTestWS(t, srv.URL, cfg.RelayPath, "peerA", "secret-token")
	defer connA.Close()

	// Peer A sends to offline peerB -> queued
	env1 := `{"messageId":"m1","senderPeerId":"peerA","targetPeerId":"peerB","topic":"zophop.chat.call","encryptedBody":"enc:1","isEncrypted":true}`
	deliver1, _ := json.Marshal(RelayFrame{Type: "deliver", Envelope: json.RawMessage(env1)})
	writeClientMaskedText(t, connA, string(deliver1))
	ack1 := readServerText(t, brA, connA)
	if ack1.Type != "ack" || ack1.AckMessageID != "m1" || ack1.Status != "queued" {
		t.Fatalf("unexpected ack1: %+v", ack1)
	}

	// Peer B connects -> immediately receives queued m1
	connB, brB := dialTestWS(t, srv.URL, cfg.RelayPath, "peerB", "secret-token")
	defer connB.Close()
	delivered1 := readServerText(t, brB, connB)
	if delivered1.Type != "deliver" || !strings.Contains(string(delivered1.Envelope), `"m1"`) {
		t.Fatalf("expected queued envelope m1, got: %+v", delivered1)
	}

	// Peer A sends m2 while peerB is online -> delivered_live
	env2 := `{"messageId":"m2","senderPeerId":"peerA","targetPeerId":"peerB","topic":"chat","encryptedBody":"enc:2","isEncrypted":true}`
	deliver2, _ := json.Marshal(RelayFrame{Type: "deliver", Envelope: json.RawMessage(env2)})
	writeClientMaskedText(t, connA, string(deliver2))
	ack2 := readServerText(t, brA, connA)
	if ack2.Type != "ack" || ack2.AckMessageID != "m2" || ack2.Status != "delivered_live" {
		t.Fatalf("unexpected ack2: %+v", ack2)
	}
	delivered2 := readServerText(t, brB, connB)
	if delivered2.Type != "deliver" || !strings.Contains(string(delivered2.Envelope), `"m2"`) {
		t.Fatalf("expected live envelope m2, got: %+v", delivered2)
	}

	// Verify /healthz reports 2 connected peers and 0 queued envelopes
	hResp, err := http.Get(srv.URL + "/healthz")
	if err != nil {
		t.Fatalf("healthz failed: %v", err)
	}
	defer hResp.Body.Close()
	var stats struct {
		ConnectedPeers  int `json:"connectedPeers"`
		QueuedEnvelopes int `json:"queuedEnvelopes"`
	}
	if err := json.NewDecoder(hResp.Body).Decode(&stats); err != nil {
		t.Fatalf("decode healthz failed: %v", err)
	}
	if stats.ConnectedPeers != 2 || stats.QueuedEnvelopes != 0 {
		t.Fatalf("unexpected stats: %+v", stats)
	}
	_ = binary.BigEndian
}

func TestRelayRejectsEmptyTokenByDefault(t *testing.T) {
	cfg := Config{
		ListenAddr:      ":0",
		RelayPath:       "/p2p/v1/relay",
		AuthToken:       "",
		MaxFrameBytes:   1048576,
		QueueMaxPerPeer: 8,
		QueueMaxGlobal:  64,
		QueueTTL:        30 * time.Second,
		MaxPeers:        100,
		PingInterval:    20 * time.Second,
		ReadTimeout:     60 * time.Second,
		WriteTimeout:    5 * time.Second,
	}
	hub := NewHub(cfg)
	srv := httptest.NewServer(newRelayMux(cfg, hub))
	defer srv.Close()

	resp, err := http.Get(srv.URL + "/p2p/v1/relay")
	if err != nil {
		t.Fatalf("http get failed: %v", err)
	}
	_ = resp.Body.Close()
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("expected 401 when AuthToken is empty without opt-in, got %d", resp.StatusCode)
	}

	cfg.AllowUnauthenticated = true
	srvUnauth := httptest.NewServer(newRelayMux(cfg, hub))
	defer srvUnauth.Close()
	conn, _ := dialTestWS(t, srvUnauth.URL, cfg.RelayPath, "peerA", "")
	_ = conn.Close()
}
