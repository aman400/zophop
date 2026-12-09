# ZopHop — Visual Workflow, OTP Forwarding & Android Automation Engine

[![Version](https://img.shields.io/badge/Version-v3.8.0-10b981?style=flat-square)](https://github.com/aman400/zophop/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026--37)-34d399?style=flat-square)](https://developer.android.com)
[![Tech](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20M3-f59e0b?style=flat-square)](https://kotlinlang.org)
[![License](https://img.shields.io/badge/License-MIT-64748b?style=flat-square)](LICENSE)

**ZopHop** (`dev.zophop`) is an open-source, privacy-first Android automation, encrypted P2P messaging, and notification forwarding platform built in Kotlin and Jetpack Compose. It captures incoming SMS messages, app notifications, phone calls, cron schedules, and encrypted peer-to-peer messages; verifies network, VPN, hardware, and chained pipeline preconditions; runs visual workflow graphs with Regex/JSON parsing and conditional branching; stores alerts in unified **P2P & Workflow Chats**; and delivers payloads to **paired P2P peers**, **ntfy**, **Gotify**, **HTTP webhooks (with cURL import)**, **SMS**, **Telegram & Email (SMTP) (via external plugins)**, or your own **custom AIDL plugins**.

It is engineered for personal automation, home-lab owners, and self-hosters operating servers or peer devices behind private VPNs (Tailscale, WireGuard) or strict on-device security constraints.

---

## Visual Showcase

| Workflows & Triggers | Visual Pipeline Builder | Preconditions & Chains |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/workflows-list.png" alt="Workflows List" width="240"/> | <img src="docs/assets/screenshots/pipeline-builder.png" alt="Pipeline Builder" width="240"/> | <img src="docs/assets/screenshots/preconditions-list.png" alt="Preconditions List" width="240"/> |

| Biometric Encrypted Vault | Live Stepper & Execution Logs | Themes & Appearance |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/vault-screen.png" alt="Encrypted Vault" width="240"/> | <img src="docs/assets/screenshots/execution-logs.png" alt="Execution Logs" width="240"/> | <img src="docs/assets/screenshots/settings-appearance.png" alt="Appearance Settings" width="240"/> |

<p align="center">
  <img src="docs/assets/screenshots/crop-curl-import.png" alt="HTTP Webhook cURL Import" width="380"/>
  &nbsp;&nbsp;
  <img src="docs/assets/screenshots/crop-complete-log.png" alt="Complete Execution Log Inspector" width="380"/>
</p>

---

## Key Features (v3.8.0)

### 1. Visual Workflow Engine & 24+ Built-In Nodes
- **Instant Node & Precondition Search**: Filter workflow steps (`AddNodeScreen`) and chained precondition nodes (`AddChainNodeDialog`) in real time by display name or description.
- **6 Trigger Types**: SMS Message (`*sender*`, keyword regex), App Notification (package name + title/body match), Incoming Call, **Encrypted P2P Message**, Manual Trigger, and Cron Schedule (6 presets + custom 5-field cron).
- **Parsers & Logic**:
  - **Regex Parser**: Named/numbered capture groups (`${code}`, `${otp}`, `${group1}`) with fallback defaults.
  - **JSON Parser**: Extracts values using dot paths (`data.user.id`), array/negative indexing (`items[-1].code`), wildcards (`items[*].id`), recursive descent (`..code`), and 8 typed targets (`STRING`, `INTEGER`, `DECIMAL`, `BOOLEAN`, `JSON_OBJECT`, `JSON_ARRAY`, `ARRAY_LENGTH`, `EXISTS`).
  - **Condition Evaluator**: 14 comparison operators (`EQUALS`, `NOT_EQUALS`, `CONTAINS`, `REGEX_MATCH`, `GREATER_THAN`, `IS_EMPTY`, etc.) with case-sensitivity toggle.
- **Hardware & Context Checks**: VPN active check, GPS enabled check, Internet connectivity, Bluetooth status, Cellular/SIM readiness, Battery level threshold.
- **Action & Delivery Nodes**: **Send P2P Message** (SPKI-pinned TLS + E2EE), **Message Sink (Save to Chat)**, **ntfy Push**, **Gotify Push**, **HTTP Webhook** (with one-tap **cURL Command Import**), **System Notification**, **Send SMS**, **Get GPS Location**, **Answer / Disconnect Phone Call**, plus **External AIDL Plugins** (`Telegram Bot`, `SMTP Email`, or custom 3rd-party plugins).

### 2. Encrypted P2P Mesh, Conversation Bubbles & Unified Chats
- **SPKI-Pinned P2P Mesh**: Pair Android devices via **QR code** or **mDNS LAN discovery** from the collapsible **P2P Mesh Devices** card in the Vault tab. Exchanges use ECDSA P-256 certificate pinning, HMAC authentication, and optional **AES-256-GCM body E2EE** over Tailscale/WireGuard VPN or LAN (`HTTPS` / `WSS`), plus live peer health pings, thread reconciliation on re-pairing, and optional chat history deletion when removing a paired peer.
- **Precondition-Gated P2P Queue, Exponential Backoff & Pull-on-Ping**: Outgoing P2P chat messages support global defaults in **Settings** and per-peer **Queue Rules** (Require VPN, live `/p2p/v1/health` probe, attached Vault Preconditions, Max Retries `0–25`, Base Interval `5–3600s`, Queue Timeout `1–10080m`). `ConnectivityMonitor` (OS network & `TRANSPORT_VPN` callbacks) and `ChatSyncWorker` drain queued batches with bounded exponential backoff before transitioning exhausted runs to `FAILED` for one-tap / **Retry all** manual retry. Peers also advertise deliverable `pendingMessageCount` on `/p2p/v1/health` and `/p2p/v1/hello`, triggering paginated `/p2p/v1/pull` + `/p2p/v1/pull-ack` sync and opportunistic peer flushes.
- **Hardened P2P Transport & Biometric Queue Rules**: Enforces E2EE + HMAC-SHA256 verification on pulled envelopes, far-future timestamp clamping, VPN-transport socket enforcement (`VPN_ONLY` / `requireVpn`), non-loopback production checks, bounded request bodies (256 KB control / 2 MB messages), and **BiometricPrompt** gating when opening per-peer Queue Rules.
- **Unified Chats & Zero-Config P2P Delivery**: Direct P2P conversations and workflow-generated threads (from `Message Sink` nodes or remote workflow P2P messages—even when the receiving device has no local P2P workflow configured) live together with source-coded workflow cards, unread badges, confirmation-guarded Clear All, and a FAB device picker (`New chat`) for paired peers.
- **Rich Chat Window, Emoji Reactions, Media Vault & Smart Actions**: Modern WhatsApp-style chat UI with subtle animations, quick & full `EmojiPickerView` **emoji reactions**, an inline **emoji keyboard**, automatic big-emoji sizing (1–6 emojis), auto-dismissing relative **sticky date headers**, **deleted message support**, topbar overflow menu, nested workflow inner bubbles with `#executionId` badges, delivery ticks (`Pending` / `Queued` / `Sent` / `Delivered` / `Read` / `Failed`) with auto/manual retries, encrypted rich media attachments (**CameraX photos, gallery picks, PDFs/files up to 1.5 MB with in-app `PdfRenderer` viewer, GPS locations, and contacts** stored via AES-256-GCM in `ChatMediaStore` with bounded bitmap caching), permission rationale dialogs with Settings recovery, clickable URLs/phones/emails, DNS/interceptor SSRF-hardened OpenGraph **link previews**, multi-select & free text selection/copy, Share, Message Info, iconified search, and **100% offline Smart Chat Actions** (`Copy OTP` with Android 13+ sensitive clipboard marking, `Open Maps`, `Save Contact`, `Add Calendar Event`, `Open Link`).
- **P2P Voice Calls, Patchy-Network Recovery & Optional STUN/TURN Relay**: Place and receive encrypted WebRTC voice calls from P2P chats (`CallActivity`, `CallForegroundService`) using ZopHop's SPKI-pinned signaling bridge (`:feature:calls:*`), Jetpack Telecom integration (`CallsManager`), audio route switching (`Phone`, `Speaker`, `Bluetooth`, `Wired Headset`), guided `RECORD_AUDIO` / `BLUETOOTH_CONNECT` permission rationales, rich call-history cards in chat, and automatic ICE restarts (`RECONNECT_OFFER` / `RECONNECT_ANSWER`) for patchy networks. Optionally configure custom STUN/TURN/TURNS servers (including **Force TURN Relay** IP masking), an **ntfy/Gotify Call Wake Ping Relay**, and deploy a self-hosted `coturn` + Caddy auto-TLS stack via [deploy/turn-relay/README.md](deploy/turn-relay/README.md).
- **Conversation Bubbles & External App Reply Bridge**: Supports **Android Conversation Bubbles** (`ChatBubbleActivity` with adaptive conversation shortcuts and preserved active bubbles on Android 11+), heads-up notifications with inline **Reply**, **Copy OTP**, and **Mark as read** actions, plus **External App Notification Reply Bridging** via `NotificationListenerService` so you can reply to captured messaging app notifications right from ZopHop's Chat Window, Bubble, or notification shade. An inline **Enable App Notifications** banner in Chats guides notification permission setup and rationale dialogs when disabled.

### 3. Preconditions, Chained Pipelines & Backoff Retries
- **7 Reusable Precondition Types**: Internet Connected, VPN Active, Bluetooth Enabled, Battery Level, HTTP Healthcheck Probe, Carrier SIM Status, and **Chained Pipelines** (`PRECONDITION_CHAIN` with circular dependency detection).
- **Failure Policies & Retries**: Configure `FAIL_IMMEDIATELY`, `RETRY`, or `QUEUE`, with 4 backoff strategies (`FIXED`, `LINEAR`, `EXPONENTIAL`, `RANDOMIZED`) and up to 20 retry attempts.

### 4. Real-Time Execution Stepper & Queue Control
- **Live Step-by-Step Progress**: Inspect every running, queued, and historical workflow node execution in real time, plus view full JSON/payload details in the **Complete Execution Log** modal.
- **Safe Cancellation**: Built-in confirmation dialog prevents accidental cancellation of active or queued runs.
- **Tunable Engine Concurrency**: Adjust max parallel workers (`1–10`) and max queued executions (`5–100`) right from Settings.

### 5. Privacy, Vault & Customization
- **Hardware-Backed Encrypted Vault & Media Store**: Store `BEARER_TOKEN`, `BASIC_AUTH`, `HEADER_SET`, `NTFY_AUTH`, `GOTIFY_AUTH`, `P2P_PEER` / `P2P_IDENTITY`, and plugin credentials using `EncryptedSharedPreferences` (AES-256-GCM + Android KeyStore), guarded by **BiometricPrompt** / device lock and `FLAG_SECURE`. Chat attachments are encrypted at rest via `ChatMediaStore`, with automatic 10-minute TTL cleanup on temporary `FileProvider` share exports.
- **Zero Plaintext Secret Leakage**: Vault secrets are resolved only at execution time and masked from logs.
- **Smart Chat Actions, Time Format & Alert Controls**: Toggle **On-Device Contextual Chips** (`Copy OTP`, `Open Maps`, `Save Contact`, `Calendar`), choose **Time Format** (`12-Hour`, `24-Hour`, or `System` default) across Chats, Workflows, and Logs, and control **Workflow Execution Alerts** (with runtime permission & rationale gating) in Settings.
- **7 Color Palettes & Material You**: **Emerald & Amber**, **Ocean & Teal**, **Indigo & Violet**, **Crimson & Coral**, **Forest & Citrus**, **Slate & Steel**, plus Android 12+ **Material You** dynamic color with tuned Light/Dark/System surface & container tokens across every screen including Chats.
- **Selective & Password-Encrypted Backups**: Export/import workflows, preconditions, and vault credentials using PBKDF2-HMAC-SHA256 + AES-256-GCM `.zophop` archives.

### 6. External Plugin Ecosystem (AIDL IPC)
- Install external Android plugin APKs (such as the official **`ZopHop-Telegram-Plugin-v3.8.0.apk`** and **`ZopHop-SMTP-Plugin-v3.8.0.apk`**) or build your own plugin APK using `com.github.aman400.zophop:plugin-api:v3.8.0` (served publicly via JitPack and attached as `.aar` release assets).
- Plugins automatically appear inside ZopHop's Node Catalog and Settings → Plugins with package-signature security checks and automatic Vault credential injection.

---

## Documentation & Web Portal (HTML/CSS UI)

- **[Interactive Documentation Site](https://aman400.github.io/zophop)** — Full responsive HTML/CSS documentation portal with Dark/Light mode, search, copy buttons, and screenshot lightbox:
  - **[Overview & Visual Showcase](https://aman400.github.io/zophop/index.html)** ([docs/index.html](docs/index.html))
  - **[Complete User & Feature Manual](https://aman400.github.io/zophop/manual.html)** ([docs/manual.html](docs/manual.html))
  - **[Plugin SDK Reference & Slack Plugin Tutorial](https://aman400.github.io/zophop/plugins.html)** ([docs/plugins.html](docs/plugins.html))
  - **[Signed Release, External Plugins & AAR Publishing Guide](https://aman400.github.io/zophop/releases.html)** ([docs/releases.html](docs/releases.html))
- Offline Markdown reference mirrors: [DOCUMENTATION.md](DOCUMENTATION.md) • [RELEASE_GUIDE.md](RELEASE_GUIDE.md)
- Self-hosted STUN/TURN call relay (`coturn` Docker Compose): [deploy/turn-relay/README.md](deploy/turn-relay/README.md)

---

## Quick Build & Installation

### 1. Build Release APKs & Plugin SDK AARs
```bash
# Build ZopHop main APK and external plugin APKs (Telegram & SMTP)
./gradlew assembleRelease

# Build Plugin SDK AARs (plugin-api and core-model)
./gradlew :core:plugin-api:assembleRelease :core:model:assembleRelease
```
Generated outputs:
- Main app: `app/build/outputs/apk/release/ZopHop-v3.8.0.apk`
- Telegram plugin: `external/telegram/build/outputs/apk/release/ZopHop-Telegram-Plugin-v3.8.0.apk`
- SMTP Email plugin: `external/smtp/build/outputs/apk/release/ZopHop-SMTP-Plugin-v3.8.0.apk`
- SDK AARs: `core/plugin-api/build/outputs/aar/zophop-plugin-api-v3.8.0.aar`, `core/model/build/outputs/aar/zophop-core-model-v3.8.0.aar`

### 2. Install via ADB or Sideload
```bash
# Install main app and auto-grant permissions
adb install -r -g app/build/outputs/apk/release/ZopHop-v3.8.0.apk

# Optional: Install official external plugins (Telegram Bot & SMTP Email)
adb install -r external/telegram/build/outputs/apk/release/ZopHop-Telegram-Plugin-v3.8.0.apk
adb install -r external/smtp/build/outputs/apk/release/ZopHop-SMTP-Plugin-v3.8.0.apk
```

> **Bypassing Google Play Protect prompts on sideloaded builds**:
> - **Install Anyway**: Tap **"More details"** → **"Install anyway"** when prompted.
> - **Disable Scanning**: Open **Play Store → Profile → Play Protect → Settings → Toggle OFF Scan apps**.
> - **Dedicated Forwarder Device (ADB)**: `adb shell pm disable-user --user 0 com.android.vending`

---

## Testing on Android Emulator

Simulate incoming OTP SMS messages while running on an Android Emulator:

```bash
adb emu sms send VM-HDFCBK "Your OTP for transaction of Rs 500 is 482910."
```

Run the full unit test suite:

```bash
./gradlew test
```

---

## License

Released under the [MIT License](LICENSE).
