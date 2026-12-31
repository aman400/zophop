# ZopHop Self-Hosted STUN/TURN & WSS Signaling Relay Server

This directory provides a lightweight **Docker Compose** setup for running:
- **`coturn`** as a private **STUN/TURN/TURNS media relay server** for ZopHop P2P audio and video calls,
- **`wss-relay`** as a tiny zero-knowledge **E2EE WebSocket signaling relay** (`/p2p/v1/relay`) behind Caddy for off-LAN / CGNAT call & chat signaling without Tailscale or 3rd-party push apps (runs the unified `zophop` binary in stateless `read_only` relay-only mode),
- **`zophop-server`** (`deploy/zophop-server/`) behind Caddy — modular ZopHop Server with feature toggles (`BLOB_ENABLED`, `BACKUP_ENABLED`, `RELAY_ENABLED`) for resumable encrypted P2P file transfers and zero-knowledge **Cloud & Chat Backups** (per-user tokens, S3/MinIO presigned URLs, per-user quotas, SMTP email recovery),
- **`minio`** as the default self-hosted S3-compatible object store for backups (or point `S3_ENDPOINT`/`S3_BUCKET` at AWS S3, Cloudflare R2, or Backblaze B2), and
- **`caddy`** + **`cert-sync`** for automatic Let's Encrypt TLS provisioning and `coturn` certificate renewal restarts.

It is tuned specifically for **1 GB RAM / 1 vCPU** servers (7 containers in `docker-compose.yml` including optional `ntfy`, with explicit `mem_limit` caps totaling `624 MB` and rotated logs).

---

## How It Works

1. **`caddy`** binds `80/tcp` and `443/tcp` to automatically obtain and renew a Let's Encrypt TLS certificate for `TURN_DOMAIN`, and reverse-proxies `wss://TURN_DOMAIN/p2p/v1/relay` to `wss-relay:8080`.
2. **`cert-sync`** (`docker:cli` + `crond`) copies `fullchain.pem` and `privkey.pem` with readable permissions into an internal Docker volume (`turn_certs`) as soon as Caddy issues the certificate, restarts `coturn` via `/var/run/docker.sock`, and checks on a cron schedule (`CERT_SYNC_CRON`, default every 6 hours) for renewals.
3. **`coturn`** serves:
   - `stun:` / `turn:` on `3478` (UDP & TCP)
   - `turns:` (TURN over TLS) on `5349` (TCP)
   - Relayed RTP media on `49152–49251` (UDP)
4. **`wss-relay`** (unified `FROM scratch` Go binary in stateless `read_only` relay-only mode, `~4–8 MB` RSS) blindly routes AES-256-GCM encrypted & HMAC-signed [`P2pEnvelope`](../../plugins/p2p/src/main/java/dev/zophop/plugin/p2p/P2pModels.kt) frames between paired peers by `targetPeerId`, with a short-TTL (`120s`) in-memory buffer for peers momentarily switching networks.

*(If you also want out-of-band Doze wake alerts when a peer app was force-stopped, you can optionally link any existing `ntfy` or `Gotify` delivery node from the Workflows tab in **Settings → P2P Voice Calls → Call Wake Ping Relay**.)*

---

## Prerequisites

- Linux VPS with **≥ 1 GB RAM / 1 vCPU** (Ubuntu / Debian recommended)
- Docker Engine + Docker Compose v2 (`docker compose version`)
- DNS `A` (and optional `AAAA`) record pointing `turn.yourdomain.com` to your VPS public IP (must **not** be proxied through Cloudflare orange-cloud, because Let's Encrypt + STUN/TURN require direct VPS IP reachability)

### Recommended 1 GB VPS Swap Safety Net

```bash
sudo fallocate -l 1G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

---

## Step 1: Open Firewall & Cloud Security Group Ports

Open these ports in **both** your cloud provider's Security Group/Firewall and your host firewall (`ufw`):

| Port / Protocol | Service | Purpose |
| :--- | :--- | :--- |
| `80/tcp`, `443/tcp` | `caddy` | Let's Encrypt ACME HTTP-01 / TLS-ALPN-01 cert issuance & renewal |
| `3478/udp`, `3478/tcp` | `coturn` | STUN & TURN control/relay |
| `5349/tcp` | `coturn` | `turns:` (TURN over TLS) |
| `49152–49251/udp` | `coturn` | WebRTC relayed RTP media range (`min-port`/`max-port`) |

Example `ufw` commands:

```bash
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw allow 3478/tcp
sudo ufw allow 3478/udp
sudo ufw allow 5349/tcp
sudo ufw allow 49152:49251/udp
```

---

## Step 2: Configure `.env` and `turnserver.conf`

From this directory (`deploy/`):

```bash
cp .env.example .env
cp turnserver.conf.example turnserver.conf
```

1. **Edit `.env`:**
   ```ini
   TURN_DOMAIN=turn.yourdomain.com
   NTFY_DOMAIN=ntfy.yourdomain.com
   ZOPHOP_DOMAIN=server.yourdomain.com
   ACME_EMAIL=admin@yourdomain.com
   RELAY_AUTH_TOKEN=your-random-shared-secret
   ADMIN_EMAIL=admin@yourdomain.com
   ADMIN_PASSWORD=your-strong-admin-password

   # Modular ZopHop Server feature toggles
   BLOB_ENABLED=true
   BACKUP_ENABLED=true

   # Bundled MinIO S3 credentials (required; defaults are rejected on startup)
   S3_BUCKET=zophop-backups
   S3_ACCESS_KEY_ID=your-random-s3-access-key
   S3_SECRET_ACCESS_KEY=your-random-s3-secret-key
   ```
   *(Generate tokens with `openssl rand -hex 24`. Leaving `RELAY_AUTH_TOKEN` blank allows unauthenticated WebSocket relay registration. Per-user ZopHop Server tokens are provisioned from the Admin Dashboard (`/admin`) or Account Portal (`/account`), replacing global static tokens.)*
2. **Edit `turnserver.conf`:**
   - Set `realm` to match `TURN_DOMAIN` (`realm=turn.yourdomain.com`).
   - Change `user=zophop:CHANGE_THIS_TO_A_STRONG_PASSWORD` to a strong password.
   - **Uncomment `external-ip=YOUR_PUBLIC_IP`**: Because `coturn` runs behind Docker `ports:` bridge NAT, `external-ip` ensures ICE `relay` candidates advertise your VPS public IP instead of the container's `172.x.x.x` bridge IP.

> **1 GB RAM tip for Docker `ports:` ranges:** By default, Docker spawns a `docker-proxy` process per mapped port. Keeping the relay range narrow (`49152–49251`, 100 ports) keeps overhead small; for zero `docker-proxy` RAM overhead, set `"userland-proxy": false` in `/etc/docker/daemon.json` and restart Docker.

---

## Step 3: Start & Monitor

`wss-relay` (stateless relay-only mode) and `zophop-server` both use the unified `ghcr.io/aman400/zophop:latest` prebuilt multi-arch image (`linux/amd64` & `linux/arm64`) published to GitHub Packages on every release tag, so no Go toolchain or image build is needed on your 1 GB VPS:

```bash
docker compose pull
docker compose up -d
docker compose ps
docker compose logs -f --tail=50
```

To upgrade to a newer release later:

```bash
docker compose pull && docker compose up -d
```

*(If your GHCR package visibility is set to Private in GitHub Packages, authenticate once on your VPS with `echo "<PAT>" | docker login ghcr.io -u <github-user> --password-stdin` before pulling.)*

`coturn` automatically waits for `cert-sync` to report `healthy` after Caddy finishes obtaining your Let's Encrypt certificate (usually 5–15 seconds on first boot).

Check memory usage:

```bash
docker stats --no-stream
```

### Automatic Certificate Renewal & Restart
`cert-sync` runs `crond` on `CERT_SYNC_CRON` (default `"0 */6 * * *"`, configurable in `.env`) to check Caddy's certificate directory. Whenever Caddy issues or renews the certificate, `cert-sync` atomically copies `fullchain.pem` and `privkey.pem` into `/turn-certs` (mounted at `/certs` inside `coturn`) and runs `docker restart coturn` over `/var/run/docker.sock`—no host `crontab` setup is needed, and `coturn` is never restarted unless the certificate actually changed.

---

## Step 4: Configure ZopHop on Your Devices

Open **Settings → P2P Voice Calls (STUN/TURN & Wake)** on each ZopHop device:

1. Toggle **P2P Voice Calls (STUN/TURN & Wake)** **ON**.
2. **STUN Servers (comma-separated):**
   ```text
   stun:turn.yourdomain.com:3478
   ```
   *(You can also list multiple comma-separated STUN servers, e.g. `stun:turn.yourdomain.com:3478,stun:stun.l.google.com:19302`.)*
3. **Optional TURN Relay URI:**
   ```text
   turn:turn.yourdomain.com:3478?transport=udp,turn:turn.yourdomain.com:3478?transport=tcp,turns:turn.yourdomain.com:5349?transport=tcp
   ```
4. **TURN Username:** `zophop`
5. **TURN Password:** the password configured in `turnserver.conf`
6. **Force TURN Relay:**
   - Leave **OFF** for best call quality and minimal VPS bandwidth/CPU load (ZopHop tries Direct LAN → VPN → STUN first and falls back to TURN/TURNS only when needed).
   - Turn **ON** to force all call audio and video media through your VPS and mask peer IP addresses.
7. Tap **Apply STUN/TURN Config**.

### Optional: Enable the WSS Signaling Relay
Open **Settings → WSS Signaling Relay** on each ZopHop device to reach peers across cellular CGNAT without Tailscale or 3rd-party push apps:

1. Toggle **WSS Signaling Relay** **ON**.
2. **Relay URL:**
   ```text
   wss://turn.yourdomain.com/p2p/v1/relay
   ```
3. **Relay Auth Token:** enter `RELAY_AUTH_TOKEN` from `.env` (leave blank if you did not set one).
4. Tap **Apply Relay Config** — the card status will change to **Connected**.

### Optional: Enable Self-Hosted Push Notifications (`ntfy`) for Call Wake Pings
To ensure calls ring reliably even when devices are in aggressive Android Doze mode, the stack includes a self-hosted **`ntfy`** push notification server (`https://ntfy.yourdomain.com`).

1. **Generate an Access Token on your VPS**:
   ```bash
   docker exec -it ntfy ntfy user add zophop
   docker exec -it ntfy ntfy access zophop zophop-calls rw
   docker exec -it ntfy ntfy token add zophop
   ```
   *(Copy the generated token string).*
2. **Configure in ZopHop**:
   - Go to **Workflows → + Add Node → ntfy**:
     - **Server URL:** `https://ntfy.yourdomain.com`
     - **Topic:** `zophop-calls`
     - **Access Token:** (paste the token from Step 1).
   - Go to **Settings → Call Wake Ping Relay (Optional)** and select your `ntfy` node.

### Optional: Configure ZopHop Apps Using Server Credentials
1. Open **Vault → Add Credential → ZopHop Server (`BLOB_AUTH`)** on each Android or Desktop ZopHop device.
2. **ZopHop Server URL:** `https://server.yourdomain.com`
3. **Server Token:** enter `ZOPHOP_SERVER_TOKEN` from `.env`.
4. Save the credential:
   - **Large File Transfers (>1.5 MiB)**: ZopHop automatically uses this credential whenever an offline peer requires server fallback (and streams directly over WebRTC DataChannel whenever the peer is online).
   - **Cloud & Chat Backups (Android & Desktop)**: Open **Settings → Backup & Data Management → Cloud & Chat Backup**, choose your saved **ZopHop Server** credential, connect & unlock using your server token, choose **Easy Restore (Server-Managed)** or **Zero-Knowledge (Passphrase + Recovery Key)**, and optionally verify your Recovery Email via SMTP OTP.

---

## Step 5: Verification & Troubleshooting

### Verify STUN, TURN, and TURNS Candidates
1. Open the WebRTC Trickle ICE sample (`https://webrtc.github.io/samples/src/content/peerconnection/trickle-ice/`).
2. Test both `turn:turn.yourdomain.com:3478?transport=udp` and `turns:turn.yourdomain.com:5349?transport=tcp` with your username and password, then click **Gather candidates**.
3. Confirm you see both `srflx` (STUN) and `relay` (TURN/TURNS) candidates with your VPS public IP.

### Common Issues
- **`cert-sync` stays `starting` / `caddy` fails ACME challenge:**
  - Verify DNS `A` record for `TURN_DOMAIN` points directly to your VPS IP and ports `80` and `443` are open in both cloud Security Group and `ufw`.
  - Check `docker compose logs caddy`.
- **Only `host`/`srflx` candidates appear, no `relay`:**
  - Verify your cloud Security Group and `ufw` allow `3478/udp`, `3478/tcp`, `5349/tcp`, and `49152-49251/udp`.
  - Make sure `external-ip=YOUR_PUBLIC_IP` is uncommented in `turnserver.conf` and restart with `docker compose restart coturn`.
- **`error 401` / Unauthorized in `coturn` logs:**
  - Ensure `realm` has no URI scheme (`turn.yourdomain.com`, not `turn:turn.yourdomain.com`) and your username/password in ZopHop match `user=` in `turnserver.conf`.

---

## ZopHop Server: Detailed Setup (Backups, S3 & Feature Toggles)

`zophop-server` (`deploy/zophop-server/`) is a modular Go service whose features can be enabled or disabled independently via `.env`:
- **`BLOB_ENABLED=true|false`**: Resumable encrypted blob relay for >1.5 MiB P2P offline file transfers (`/upload*`, `/download/*`, `/blob/v1/*`) with 7-day TTL cleanup.
- **`BLOB_STORAGE_BACKEND=auto|local|s3`**: Storage backend for ephemeral blobs (`auto` uses `local` `./blob_data` for bundled `http://minio:9000` on a 1 GB VPS, and automatically switches to presigned `s3` direct uploads/downloads when an external or separate MinIO/S3 `S3_ENDPOINT` is configured; set `s3` or `local` to override).
- **`BACKUP_ENABLED=true|false`**: Zero-knowledge encrypted chat & media backup API (`/backup/v1/*`) with per-user tokens, S3/MinIO presigning, and per-user quotas.

### 1. DNS, TLS & Admin Bootstrap
1. Point a DNS `A` (and optional `AAAA`) record for `ZOPHOP_DOMAIN` (e.g. `server.yourdomain.com`) to your VPS IP.
2. In `.env`, set `ZOPHOP_DOMAIN=server.yourdomain.com`, `ADMIN_EMAIL`, and a strong `ADMIN_PASSWORD` (or `ADMIN_PASSWORD_HASH`).
   - Provision user accounts and per-user device tokens from `/admin` (or `/account` for end users).
   - `BACKUP_RP_ID` (defaults to `ZOPHOP_DOMAIN`) is used when building dashboard, password-reset, and `zophop://server-setup` URLs.
3. Verify the server is healthy:
   ```bash
   curl -s https://server.yourdomain.com/health
   ```

### 2. S3 Storage: Bundled MinIO (Default) vs. External S3
By default, `docker-compose.yml` starts `minio` (auto-creating `S3_BUCKET` on startup) and Caddy proxies only presigned `GET`/`HEAD`/`PUT` requests under `https://$ZOPHOP_DOMAIN/$S3_BUCKET/*` directly to MinIO.

To use an external S3-compatible provider (AWS S3, Cloudflare R2, Backblaze B2, Wasabi), update `.env`:
```ini
BACKUP_STORAGE_BACKEND=s3
S3_ENDPOINT=https://<provider-endpoint>
S3_PUBLIC_ENDPOINT=https://<provider-endpoint>
S3_REGION=us-east-1
S3_BUCKET=zophop-backups
S3_ACCESS_KEY_ID=<your-access-key>
S3_SECRET_ACCESS_KEY=<your-secret-key>
S3_FORCE_PATH_STYLE=true
```
*(You can also disable the local `minio` container if using external S3, or set `BACKUP_STORAGE_BACKEND=local` to store backups directly in `./blob_data` without S3.)*

#### Required IAM / Bucket Permissions
Grant the configured S3 access key minimal permissions scoped to `arn:aws:s3:::<S3_BUCKET>` and `arn:aws:s3:::<S3_BUCKET>/*`:
- `s3:PutObject`
- `s3:GetObject`
- `s3:DeleteObject`
- `s3:ListBucket`
- `s3:AbortMultipartUpload`
- `s3:ListMultipartUploadParts`

### 4. Optional SMTP Email Recovery
To let users verify a recovery email and receive 6-digit OTPs for account portal sign-in and password reset:
```ini
SMTP_HOST=smtp.example.com
SMTP_PORT=587
SMTP_USER=backup@yourdomain.com
SMTP_PASS=your-smtp-password
SMTP_FROM=ZopHop Backup <backup@yourdomain.com>
```

### 5. Per-User Quotas
- Set the default per-user quota in `.env` via `BACKUP_DEFAULT_USER_QUOTA_BYTES` (default `10737418240` = 10 GiB).
- Adjust an individual user's quota at any time:
  ```bash
  docker exec zophop-server /zophop-server -set-quota alice:21474836480
  ```

---

## Reverse Proxy (Caddy & Traefik)

Run everything with `docker compose up -d`, or start only the servers you need:
- **Calls only (STUN/TURN + Relay):** `docker compose up -d caddy cert-sync coturn wss-relay`
- **Backups & Large Files only:** `docker compose up -d caddy zophop-server minio`
- **Push Wake Pings only:** `docker compose up -d caddy ntfy`
- **Single-Instance (Relay + ZopHop Server together):** Set `RELAY_ENABLED=true` and `RELAY_AUTH_TOKEN` in `.env`, skip `wss-relay`, and run `docker compose up -d caddy zophop-server minio`. `zophop-server:8081` serves `wss://$ZOPHOP_DOMAIN/p2p/v1/relay` on the same domain & port (no separate relay router needed).

### Option A: Built-in Caddy (Recommended)
Caddy is included by default (`deploy/conf/Caddyfile`) and handles Let's Encrypt HTTPS automatically:
- `TURN_DOMAIN` → `wss-relay:8080` (`/p2p/v1/relay`)
- `NTFY_DOMAIN` → `ntfy:80`
- `ZOPHOP_DOMAIN` → `zophop-server:8081` (and presigned `/{S3_BUCKET}/*` requests → `minio:9000`)

`cert-sync` automatically copies Caddy's certificates for `coturn` (port `5349`).

### Option B: Traefik
If you already run Traefik on an external Docker network (e.g. `proxy`), add a `docker-compose.traefik.yml` override to disable Caddy and route via labels:

```yaml
networks:
  proxy:
    external: true

services:
  caddy:
    profiles: ["disabled"]

  wss-relay:
    networks: [default, proxy]
    labels:
      - "traefik.enable=true"
      - "traefik.docker.network=proxy"
      - "traefik.http.routers.zophop-relay.rule=Host(`${TURN_DOMAIN}`) && PathPrefix(`/p2p/v1/relay`)"
      - "traefik.http.routers.zophop-relay.tls.certresolver=letsencrypt"
      - "traefik.http.services.zophop-relay.loadbalancer.server.port=8080"

  ntfy:
    networks: [default, proxy]
    labels:
      - "traefik.enable=true"
      - "traefik.docker.network=proxy"
      - "traefik.http.routers.zophop-ntfy.rule=Host(`${NTFY_DOMAIN}`)"
      - "traefik.http.routers.zophop-ntfy.tls.certresolver=letsencrypt"
      - "traefik.http.services.zophop-ntfy.loadbalancer.server.port=80"

  zophop-server:
    networks: [default, proxy]
    labels:
      - "traefik.enable=true"
      - "traefik.docker.network=proxy"
      - "traefik.http.routers.zophop-server.rule=Host(`${ZOPHOP_DOMAIN}`)"
      - "traefik.http.routers.zophop-server.tls.certresolver=letsencrypt"
      - "traefik.http.routers.zophop-server.priority=10"
      - "traefik.http.services.zophop-server.loadbalancer.server.port=8081"

  minio:
    networks: [default, proxy]
    labels:
      - "traefik.enable=true"
      - "traefik.docker.network=proxy"
      - "traefik.http.routers.zophop-s3.rule=Host(`${ZOPHOP_DOMAIN}`) && PathPrefix(`/${S3_BUCKET:-zophop-backups}/`) && Method(`GET`,`HEAD`,`PUT`) && QueryRegexp(`X-Amz-Signature`, `.+`)"
      - "traefik.http.routers.zophop-s3.tls.certresolver=letsencrypt"
      - "traefik.http.routers.zophop-s3.priority=20"
      - "traefik.http.services.zophop-s3.loadbalancer.server.port=9000"
```

Start with:
```bash
docker compose -f docker-compose.yml -f docker-compose.traefik.yml up -d
```

*Tip: If you need `turns:` (port `5349`) with Traefik, use `ldez/traefik-certs-dumper` to export certs from `acme.json` into `turn_certs`.*


