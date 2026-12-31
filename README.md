# ZopHop — Android Automation, OTP Forwarding & Encrypted P2P Chat

[![Version](https://img.shields.io/badge/Version-v4.7.0-10b981?style=flat-square)](https://github.com/aman400/zophop/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026--37)-34d399?style=flat-square)](https://developer.android.com)
[![Tech](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20M3-f59e0b?style=flat-square)](https://kotlinlang.org)
[![License](https://img.shields.io/badge/License-MIT-64748b?style=flat-square)](LICENSE)

**ZopHop** (`dev.zophop`) is an open-source, privacy-first Android app for automating workflows, forwarding OTPs/alerts, and chatting or calling securely between your own devices.

Everything runs on your device—no cloud accounts, analytics, or third-party relays required unless you choose to connect your own self-hosted servers (Tailscale/WireGuard, ntfy, Gotify, Telegram, SMTP, or a private STUN/TURN, WSS signaling, and encrypted Blob relay stack).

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

## Key Features (v4.7.0)

### Visual Workflows & Forwarding
Build multi-step automation pipelines with a drag-and-connect editor and searchable node catalog:

- **Triggers**: React to incoming SMS messages, app notifications, phone calls, encrypted peer messages, cron schedules, or manual test runs.
- **Parsers & Conditions**: Extract OTPs and fields using Regex capture groups or JSON path queries, then branch flows with 14 condition operators.
- **Device & Network Checks**: Check VPN status, internet type, GPS location, Bluetooth state, SIM readiness, or battery level before taking action.
- **Delivery Actions**: Forward alerts to paired peer devices, ZopHop Chats, ntfy, Gotify, HTTP webhooks (with one-tap **cURL import**), SMS, local notifications, or external plugins (**Telegram Bot** and **SMTP Email**).

### Encrypted P2P Chats, Media & Calls
Pair your own Android devices over Tailscale/WireGuard VPN or local Wi-Fi without central servers:

- **Secure Pairing**: Connect devices via QR code or local network discovery using pinned TLS certificates, HMAC authentication, and AES-256-GCM encryption—showing peer avatars, display names, and `@username` handles during pairing.
- **P2P Profiles & `@username` Mentions**: Set a profile photo, cover image, display name, and unique `@username` in **My Profile**—automatically synced across paired devices over encrypted P2P. Mention peers in chat with `@` autocomplete (matching by name or `@username`), rendered as readable, tap-to-profile `@DisplayName` links in chat bubbles.
- **Unified Chats, Composer & Smart Actions**: Keep direct peer messages and workflow alerts in one inbox with search, delivery/read ticks, emoji reactions, link previews, offline quick actions (`Copy OTP`, `Open Maps`, `Save Contact`, `Add Calendar Event`), and a unified rich composer supporting Markdown formatting with collapsible live preview, replies, edits, voice notes, and an `Emoji | Stickers` panel.
- **Encrypted Media, Large Files & Bubbles**: Share camera photos, gallery images, direct keyboard GIFs & stickers (with animated GIF/WebP playback), PDFs/files (with an in-app PDF & zoomable image viewer), locations, and contacts—encrypted on disk. Transfer files up to **1 GiB** via chunked Direct WebRTC DataChannel or fall back seamlessly to a self-hosted encrypted **Blob Server** (`BLOB_AUTH`) with Pause/Resume/Cancel controls, and use Android Conversation Bubbles or reply directly to external messaging app notifications.
- **Audio & Video Calls**: Place end-to-end encrypted WebRTC voice and 720p video calls straight from a peer chat, featuring camera switching, Picture-in-Picture, Bluetooth/speaker routing, automatic reconnects on unstable networks, and optional self-hosted STUN/TURN & wake relays.
- **VPN-Aware Offline Queue**: Hold outgoing peer messages until VPN or peer health checks pass, then sync automatically when devices reconnect.

### Preconditions & Live Execution Logs
- **Reusable Guards**: Require Internet, VPN, SIM, GPS, Battery, HTTP health probes, or chained sub-workflows before running a workflow, with configurable **Fail**, **Retry** (4 backoff modes), or **Queue** policies.
- **Real-Time Tracking**: Follow each step live as it runs, inspect redacted request/response logs, retry or cancel queued jobs safely, and toggle automation from Android Quick Settings.

### Security, Customization & Plugins
- **Encrypted Credential Vault**: Store API tokens, passwords, and peer keys in Android KeyStore–backed storage, locked with biometrics/device PIN and protected against screenshots (`FLAG_SECURE`).
- **Backups & Themes**: Export selective, password-encrypted `.zophop` backups, pick 12-hour or 24-hour timestamps, and choose from 7 themes including **Material You**.
- **Self-Hosted Container Stack**: Deploy the unified multi-arch GHCR image (`ghcr.io/aman400/zophop:latest`, powering both `zophop-server` and `wss-relay`) alongside `coturn`, `ntfy`, and `caddy` on a 1 GB VPS via [`deploy/docker-compose.yml`](deploy/docker-compose.yml).
- **External Plugin SDK**: Install standalone plugin APKs (`ZopHop-Telegram-Plugin-v4.7.0.apk`, `ZopHop-SMTP-Plugin-v4.7.0.apk`) or build your own using `com.github.aman400.zophop:plugin-api:v4.7.0` via JitPack.

---

## Documentation

- **Interactive Web Docs**: [aman400.github.io/zophop](https://aman400.github.io/zophop)
  - [Overview](https://aman400.github.io/zophop/index.html) ([docs/index.html](docs/index.html))
  - [User & Feature Manual](https://aman400.github.io/zophop/manual.html) ([docs/manual.html](docs/manual.html))
  - [Plugin SDK & Tutorial](https://aman400.github.io/zophop/plugins.html) ([docs/plugins.html](docs/plugins.html))
  - [Release & Publishing Guide](https://aman400.github.io/zophop/releases.html) ([docs/releases.html](docs/releases.html))
- **Markdown Guides**: [Full Manual](DOCUMENTATION.md) | [Release Guide](RELEASE_GUIDE.md) | [Self-Hosted ZopHop Server & Relays](deploy/README.md)

---

## Quick Build & Installation

### 1. Build Release APKs & SDK AARs
```bash
# Main app and official external plugins (Telegram & SMTP)
./gradlew assembleRelease

# Plugin SDK libraries (plugin-api and core-model)
./gradlew :core:plugin-api:assembleRelease :core:model:assembleRelease
```

Generated outputs:
- **Main app (ABI splits — smaller downloads)**:
  - `app/build/outputs/apk/release/ZopHop-arm64-v8a-v4.7.0.apk` (modern 64-bit ARM phones)
  - `app/build/outputs/apk/release/ZopHop-armeabi-v7a-v4.7.0.apk` (older 32-bit ARM devices)
  - `app/build/outputs/apk/release/ZopHop-x86_64-v4.7.0.apk` (64-bit x86 emulators/Chromebooks)
  - `app/build/outputs/apk/release/ZopHop-x86-v4.7.0.apk` (32-bit x86 devices/emulators)
- **Main app (Universal — all ABIs)**: `app/build/outputs/apk/release/ZopHop-v4.7.0.apk`
- **Telegram plugin**: `external/telegram/build/outputs/apk/release/ZopHop-Telegram-Plugin-v4.7.0.apk`
- **SMTP plugin**: `external/smtp/build/outputs/apk/release/ZopHop-SMTP-Plugin-v4.7.0.apk`
- **SDK AARs**: `core/plugin-api/build/outputs/aar/zophop-plugin-api-v4.7.0.aar`, `core/model/build/outputs/aar/zophop-core-model-v4.7.0.aar`

### 2. Install via ADB
```bash
# Install ABI-matched APK (recommended, e.g. arm64-v8a) or universal APK
adb install -r -g app/build/outputs/apk/release/ZopHop-arm64-v8a-v4.7.0.apk
# Or universal fallback:
# adb install -r -g app/build/outputs/apk/release/ZopHop-v4.7.0.apk

# Optional: install official external plugins
adb install -r external/telegram/build/outputs/apk/release/ZopHop-Telegram-Plugin-v4.7.0.apk
adb install -r external/smtp/build/outputs/apk/release/ZopHop-SMTP-Plugin-v4.7.0.apk
```

> **Sideloading, Google Play Protect & Android 14–16 Full-Screen Calls**:
> - Tap **More details** -> **Install anyway** if Play Protect prompts during installation.
> - To disable scanning on a personal device: **Play Store -> Profile -> Play Protect -> Settings -> Scan apps**.
> - On a dedicated forwarder device via ADB: `adb shell pm disable-user --user 0 com.android.vending`
> - On Android 14–16 devices, the OS can deny `USE_FULL_SCREEN_INTENT` by default for non-Play-Store or sideloaded builds. When that happens, tap **Enable Full-Screen Calls** on the Chats banner (or open **Settings → App Permissions → Full-Screen Call Alerts**) so Android allows `fullScreenIntent` to launch `CallActivity` over the lockscreen.

---

## Testing

Simulate an incoming OTP SMS on an Android Emulator:

```bash
adb emu sms send VM-HDFCBK "Your OTP for transaction of Rs 500 is 482910."
```

Run the unit test suite:

```bash
./gradlew test
```

---

## License

Released under the [MIT License](LICENSE).
