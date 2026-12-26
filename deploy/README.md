# ZopHop Self-Hosted STUN/TURN & WSS Signaling Relay Server

This directory provides a lightweight **Docker Compose** setup for running:
- **`coturn`** as a private **STUN/TURN/TURNS media relay server** for ZopHop P2P audio and video calls,
- **`wss-relay`** as a tiny zero-knowledge **E2EE WebSocket signaling relay** (`/p2p/v1/relay`) behind Caddy for off-LAN / CGNAT call & chat signaling without Tailscale or 3rd-party push apps,
- **`zophop-server`** (`deploy/zophop-server/`) behind Caddy — modular ZopHop Server with feature toggles (`BLOB_ENABLED`, `BACKUP_ENABLED`) for resumable encrypted P2P file transfers and zero-knowledge **Cloud & Chat Backups** (Passkeys, S3/MinIO presigned URLs, per-user quotas, SMTP email recovery),
- **`minio`** as the default self-hosted S3-compatible object store for backups (or point `S3_ENDPOINT`/`S3_BUCKET` at AWS S3, Cloudflare R2, or Backblaze B2), and
- **`caddy`** + **`cert-sync`** for automatic Let's Encrypt TLS provisioning and `coturn` certificate renewal restarts.

It is tuned specifically for **1 GB RAM / 1 vCPU** servers (steady-state RSS across all 4 containers is typically **~45–70 MB**, capped at `320 MB` combined with rotated logs and a narrow UDP relay port range).

---

## How It Works

1. **`caddy`** binds `80/tcp` and `443/tcp` to automatically obtain and renew a Let's Encrypt TLS certificate for `TURN_DOMAIN`, and reverse-proxies `wss://TURN_DOMAIN/p2p/v1/relay` to `wss-relay:8080`.
2. **`cert-sync`** (`docker:cli` + `crond`) copies `fullchain.pem` and `privkey.pem` with readable permissions into an internal Docker volume (`turn_certs`) as soon as Caddy issues the certificate, restarts `coturn` via `/var/run/docker.sock`, and checks on a cron schedule (`CERT_SYNC_CRON`, default every 6 hours) for renewals.
3. **`coturn`** serves:
   - `stun:` / `turn:` on `3478` (UDP & TCP)
   - `turns:` (TURN over TLS) on `5349` (TCP)
   - Relayed RTP media on `49152–49251` (UDP)
4. **`wss-relay`** (`FROM scratch` Go binary, `~4–8 MB` RSS) blindly routes AES-256-GCM encrypted & HMAC-signed [`P2pEnvelope`](../../plugins/p2p/src/main/java/dev/zophop/plugin/p2p/P2pModels.kt) frames between paired peers by `targetPeerId`, with a short-TTL (`120s`) in-memory buffer for peers momentarily switching networks.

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
   ZOPHOP_SERVER_TOKEN=your-random-zophop-server-secret

   # Modular ZopHop Server feature toggles
   BLOB_ENABLED=true
   BACKUP_ENABLED=true

   # Bundled MinIO S3 credentials (change before first boot)
   S3_BUCKET=zophop-backups
   S3_ACCESS_KEY_ID=zophopminio
   S3_SECRET_ACCESS_KEY=change-me-to-a-strong-minio-password
   ```
   *(Generate tokens with `openssl rand -hex 24`. Leaving `RELAY_AUTH_TOKEN` blank allows unauthenticated WebSocket relay registration; `zophop-server` requires a non-empty `ZOPHOP_SERVER_TOKEN` — or legacy `BLOB_AUTH_TOKEN` — unless `BLOB_ALLOW_UNAUTHENTICATED=true` is explicitly set.)*
2. **Edit `turnserver.conf`:**
   - Set `realm` to match `TURN_DOMAIN` (`realm=turn.yourdomain.com`).
   - Change `user=zophop:CHANGE_THIS_TO_A_STRONG_PASSWORD` to a strong password.
   - **Uncomment `external-ip=YOUR_PUBLIC_IP`**: Because `coturn` runs behind Docker `ports:` bridge NAT, `external-ip` ensures ICE `relay` candidates advertise your VPS public IP instead of the container's `172.x.x.x` bridge IP.

> **1 GB RAM tip for Docker `ports:` ranges:** By default, Docker spawns a `docker-proxy` process per mapped port. Keeping the relay range narrow (`49152–49251`, 100 ports) keeps overhead small; for zero `docker-proxy` RAM overhead, set `"userland-proxy": false` in `/etc/docker/daemon.json` and restart Docker.

---

## Step 3: Start & Monitor

`wss-relay` (`ghcr.io/aman400/wss-relay:latest`) and `zophop-server` (`ghcr.io/aman400/zophop:latest`) use prebuilt multi-arch images (`linux/amd64` & `linux/arm64`) published to GitHub Packages on every release tag, so no Go toolchain or image build is needed on your 1 GB VPS:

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
   - **Cloud & Chat Backups (Android)**: Open **Settings → Backup & Data Management → Cloud & Chat Backup**, choose your saved **ZopHop Server** (or **Configured WSS Relay**) credential from the dropdown, tap **Test Connection**, create a Passkey + save your Recovery Key, and optionally verify your Recovery Email via SMTP OTP.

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

## ZopHop Server: Detailed Setup (Backups, Passkeys, S3 & Feature Toggles)

`zophop-server` (`deploy/zophop-server/`) is a modular Go service whose features can be enabled or disabled independently via `.env`:
- **`BLOB_ENABLED=true|false`**: Resumable encrypted blob relay for >1.5 MiB P2P offline file transfers (`/upload*`, `/download/*`) with 7-day TTL cleanup.
- **`BACKUP_ENABLED=true|false`**: Zero-knowledge encrypted chat & media backup API (`/backup/v1/*`) with Passkeys, S3/MinIO presigning, and per-user quotas.

### 1. DNS, TLS & Server Token
1. Point a DNS `A` (and optional `AAAA`) record for `ZOPHOP_DOMAIN` (e.g. `server.yourdomain.com`) to your VPS IP.
2. In `.env`, set `ZOPHOP_DOMAIN=server.yourdomain.com` and `ZOPHOP_SERVER_TOKEN=<random-hex>` (`openssl rand -hex 24`).
   - `ZOPHOP_SERVER_TOKEN` gates new user registration (`POST /backup/v1/auth/register/begin`) and blob transfers so strangers cannot consume your S3/MinIO storage.
   - *(Legacy `BLOB_AUTH_TOKEN` and `BLOB_DOMAIN` env vars continue to work as fallbacks.)*

### 2. Android Passkeys (`/.well-known/assetlinks.json`)
Android Credential Manager requires Digital Asset Links on `https://<BACKUP_RP_ID>/.well-known/assetlinks.json`:
1. Find your APK signing certificate's SHA-256 fingerprint:
   ```bash
   apksigner verify --print-certs ZopHop-vX.Y.Z.apk | grep "SHA-256"
   # or for your local keystore:
   keytool -list -v -keystore your-release.jks | grep "SHA256:"
   ```
2. Set in `.env` (comma-separated if supporting debug + release + Play App Signing):
   ```ini
   BACKUP_RP_ID=server.yourdomain.com
   BACKUP_RP_ORIGINS=https://server.yourdomain.com
   BACKUP_ANDROID_PACKAGE=dev.zophop
   BACKUP_ANDROID_SHA256_FINGERPRINTS=AA:BB:CC:...
   ```
3. Verify `zophop-server` logs `Digital Asset Links validated` on startup and test:
   ```bash
   curl -s https://server.yourdomain.com/.well-known/assetlinks.json
   curl -s https://server.yourdomain.com/health
   ```

### 3. S3 Storage: Bundled MinIO (Default) vs. External S3
By default, `docker-compose.yml` starts `minio` + `minio-init` (auto-creating `S3_BUCKET`) and Caddy routes `https://$ZOPHOP_DOMAIN/$S3_BUCKET/*` directly to MinIO so presigned URLs bypass `zophop-server` over HTTPS.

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
To let users verify a recovery email and receive 6-digit OTPs if they lose their passkeys:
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

