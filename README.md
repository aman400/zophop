# ZopHop — Private P2P Messaging, Calls & Companion App

[![Version](https://img.shields.io/badge/Version-v4.7.0-10b981?style=flat-square)](https://github.com/aman400/zophop/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026--37)-34d399?style=flat-square)](https://developer.android.com)
[![Desktop](https://img.shields.io/badge/Desktop-macOS%20%7C%20Windows%20%7C%20Linux-38bdf8?style=flat-square)](https://aman400.github.io/zophop/desktop.html)
[![License](https://img.shields.io/badge/License-MIT-64748b?style=flat-square)](LICENSE)

**ZopHop** (`dev.zophop`) is an open-source, privacy-first app for **end-to-end encrypted P2P messaging, voice & video calls, and large file sharing** across your own Android and Desktop devices—with no accounts, ads, or required cloud servers.

Devices connect directly over local Wi-Fi or your VPN (Tailscale/WireGuard). Self-hosted relays (STUN/TURN, WSS signaling, and an encrypted Blob/Backup server) are completely optional.

---

## Showcase

<p align="center">
  <img src="docs/assets/screenshots/desktop-companion-showcase.jpg" alt="ZopHop Desktop Companion synced with Android" width="760"/>
</p>

<p align="center">
  <img src="docs/assets/screenshots/desktop-calls-showcase.jpg" alt="ZopHop Desktop Encrypted Video Call" width="375"/>
  &nbsp;&nbsp;
  <img src="docs/assets/screenshots/mobile-calls-alarm-showcase.jpg" alt="Mobile Voice Call and Find My Device Alarm" width="375"/>
</p>

| Unified Inbox | Smart Chat & Call History | Clean Chat Menus |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/mobile-chats-list.png" alt="Android Chats List" width="240"/> | <img src="docs/assets/screenshots/mobile-chat-detail.png" alt="Android Chat Detail" width="240"/> | <img src="docs/assets/screenshots/mobile-chat-menu.png" alt="Android Chat Menu" width="240"/> |

---

## What You Can Do

### Encrypted P2P Messaging
- **Direct pairing**: Link Android and Desktop devices via QR code or pairing URI using pinned TLS, HMAC auth, and AES-256-GCM encryption—with a 6-digit SAS verification code.
- **Rich chats**: Markdown formatting with live preview, replies, edits, reactions, voice notes, stickers & animated GIFs, `@username` mentions, synced profile photos, search, starred messages, and Android Conversation Bubbles.
- **Offline smart actions**: Detect OTP codes, map links, contacts, and calendar events locally on-device with one-tap chips (`Copy OTP`, `Open Maps`, `Save Contact`, `Add Calendar Event`).
- **VPN-aware queue**: Outgoing messages wait automatically until your peer or VPN reconnects, then sync reliably.

### Voice, Video Calls & Find My Device
- **Encrypted WebRTC calls**: Place voice and 720p video calls from any chat on Android or Desktop with 1-tap Phone / Speaker / Bluetooth switching, camera flip, Picture-in-Picture, gentle outgoing ringtone, and auto-reconnect.
- **Find My Device**: Ring a misplaced phone from Desktop with a loud full-screen alarm over the lock screen—even on silent.

### Large Files & Media
- **Encrypted on-disk storage** for photos, videos, PDFs (with built-in viewer), audio, locations, and contacts.
- **Chunked P2P transfer** up to **1 GiB** over WebRTC DataChannel, with optional fallback to your self-hosted encrypted **ZopHop Server** (`BLOB_AUTH`) supporting Pause / Resume / Cancel.
- **Immich integration**: Browse and attach photos/videos directly from your self-hosted Immich library.

### Desktop Companion (macOS, Windows, Linux)
- **Companion Mode** mirrors your phone's chats, profiles, calls, and alerts in the background tray—or run in **Independent Mode** as a standalone device.
- Switch modes or replace a linked phone anytime with automatic database cleanup.

### Mini Apps, Vault & Modular Backups
- **Built-in mini apps**: **Events** (shared reminders with RSVP sync) and **Cycle Tracker** (privacy-first, disabled by default with opt-in encrypted backups & partner sharing).
- **Encrypted Credential Vault**: Android KeyStore–backed storage protected by biometrics/PIN and `FLAG_SECURE`.
- **Modular backup & restore**: Export/import standalone JSON, streaming `.zophopbackup` archives (`miniapps/<appId>.json[.enc]`), or incremental zero-knowledge Cloud snapshots (`miniapps/<blindKey>.enc`) on **Android and Desktop**. Pick individual mini apps on both backup and restore; `OPT_IN_ENCRYPTED` apps require an explicit confirmation warning if exported unencrypted, disabled apps restore cleanly with a notification, and active apps rehydrate immediately.

### Optional Automations & Plugins (Android)
Build visual workflows to trigger on SMS, notifications, calls, or schedules, extract OTPs (Regex/JSON), guard with preconditions (Internet, VPN, SIM, Battery, GPS, HTTP health), and forward to chats, ntfy, Gotify, webhooks (cURL import), SMS, or external **Telegram** / **SMTP** plugin APKs.

---

## Documentation

- **Web Docs**: [aman400.github.io/zophop](https://aman400.github.io/zophop)
  - [Overview](https://aman400.github.io/zophop/index.html) ([docs/index.html](docs/index.html))
  - [Desktop Guide](https://aman400.github.io/zophop/desktop.html) ([docs/desktop.html](docs/desktop.html))
  - [User Manual](https://aman400.github.io/zophop/manual.html) ([docs/manual.html](docs/manual.html))
  - [Self-Hosted Server Guide](https://aman400.github.io/zophop/server.html) ([docs/server.html](docs/server.html))
  - [Plugin SDK](https://aman400.github.io/zophop/plugins.html) ([docs/plugins.html](docs/plugins.html))
  - [Downloads](https://aman400.github.io/zophop/releases.html) ([docs/releases.html](docs/releases.html))
- **Markdown Guides**: [Full Manual](DOCUMENTATION.md) | [Self-Hosted Docker Stack](deploy/README.md) | [Release Guide](RELEASE_GUIDE.md)

---

## Quick Build & Install

```bash
# Build Android release APKs (main app + Telegram/SMTP plugins)
./gradlew assembleRelease

# Install on Android (ABI-specific or universal APK)
adb install -r -g app/build/outputs/apk/release/ZopHop-arm64-v8a-v4.7.0.apk
# Universal fallback:
# adb install -r -g app/build/outputs/apk/release/ZopHop-v4.7.0.apk

# Run unit tests
./gradlew test
```

> **Android 14–16 Full-Screen Call tip**: On sideloaded APKs, Android may disable `USE_FULL_SCREEN_INTENT` by default. Tap **Enable Full-Screen Calls** on the Chats banner (or open **Settings → App Permissions → Full-Screen Call Alerts**) so incoming calls wake the lock screen.

Pre-built **Android APKs** and **Desktop installers** (`.dmg`, `.msi`, `.deb`) are available on [GitHub Releases](https://github.com/aman400/zophop/releases).

---

## License

Released under the [MIT License](LICENSE).
