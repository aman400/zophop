# ZopHop — Complete User & Architecture Manual

ZopHop is an open-source, on-device Android automation, encrypted P2P messaging, and forwarding engine. It captures incoming SMS messages, app notifications, incoming calls, encrypted peer-to-peer messages, or scheduled cron events; validates environmental preconditions (VPN, Internet, SIM, GPS, Battery, or multi-step HTTP health probes); runs visual multi-node workflow graphs; persists alerts into unified **P2P & Workflow Chats**; and securely forwards payloads to **paired P2P devices**, **ntfy**, **Gotify**, **Telegram**, **Email (SMTP)**, **SMS**, **System Notifications**, and custom **HTTP Webhook** APIs.

---

## Table of Contents
1. [Architecture & Modular Project Structure](#1-architecture--modular-project-structure)
2. [Workflows & Visual Pipeline Builder](#2-workflows--visual-pipeline-builder)
3. [Complete Node Catalog (Triggers, Parsers, Logic & Actions)](#3-complete-node-catalog-triggers-parsers-logic--actions)
4. [HTTP Webhook Action & Import from cURL](#4-http-webhook-action--import-from-curl)
5. [Encrypted P2P Mesh & Unified Chats](#5-encrypted-p2p-mesh--unified-chats)
6. [Preconditions & Chained Check Pipelines](#6-preconditions--chained-check-pipelines)
7. [Execution Logs, Live Stepper, Queue & Cancellation](#7-execution-logs-live-stepper-queue--cancellation)
8. [Encrypted Credential Vault & Biometric Lock](#8-encrypted-credential-vault--biometric-lock)
9. [Settings, Themes, Concurrency & Portable Backups](#9-settings-themes-concurrency--portable-backups)
10. [First-Time Setup & Self-Hosted Server Guides](#10-first-time-setup--self-hosted-server-guides)
11. [Indian Banking & OTP Filter Presets](#11-indian-banking--otp-filter-presets)
12. [Testing with ADB Emulator](#12-testing-with-adb-emulator)
13. [Troubleshooting & OEM Battery Settings](#13-troubleshooting--oem-battery-settings)
14. [Security, Privacy & Data Hardening](#14-security-privacy--data-hardening)
15. [Building Custom Plugins (Plugin SDK)](#15-building-custom-plugins-plugin-sdk)

---

## 1. Architecture & Modular Project Structure

```
                             ┌────────────────────────────┐
                             │    Incoming Event Source   │
                             └──────────────┬─────────────┘
         ┌─────────────────┬────────────────┼────────────────┬─────────────────┐
         ▼                 ▼                ▼                ▼                 ▼
  ┌─────────────┐   ┌─────────────┐  ┌─────────────┐  ┌─────────────┐   ┌─────────────┐
  │ SmsReceiver │   │Notification │  │Call / P2P   │  │Cron Schedule│   │Manual / Test│
  │ (SMS PDU)   │   │  Listener   │  │  Triggers   │  │   Trigger   │   │   Trigger   │
  └──────┬──────┘   └──────┬──────┘  └──────┬──────┘  └──────┬──────┘   └──────┬──────┘
         └─────────────────┴────────────────┼────────────────┴─────────────────┘
                                            ▼
                         ┌─────────────────────────────────────┐
                         │         Precondition Engine         │
                         │ Internet • VPN • SIM • GPS • Battery│
                         │   HTTP Health • Chained Pipelines   │
                         └──────────────────┬──────────────────┘
                                            │ (Pass / Retry / Queue)
                                            ▼
                         ┌─────────────────────────────────────┐
                         │   Workflow Engine & Node Stepper    │
                         │  Branching • Context • Cancellation │
                         └──────────────────┬──────────────────┘
                                            │
        ┌───────────────────┬───────────────┼───────────────┬───────────────────┐
        ▼                   ▼               ▼               ▼                   ▼
 ┌──────────────┐   ┌──────────────┐ ┌─────────────┐ ┌─────────────┐    ┌───────────────┐
 │ P2P Mesh &   │   │ ntfy / Gotify│ │HTTP Webhook │ │Local Notify,│    │ External APKs │
 │ Unified Chats│   │ (Vault Auth) │ │(cURL Import)│ │SMS & GPS    │    │(Telegram/SMTP)│
 └──────────────┘   └──────────────┘ └─────────────┘ └─────────────┘    └───────────────┘
```

### Multi-Module Gradle Architecture
| Module | Role |
| :--- | :--- |
| `:app` | Main Android application, navigation shell (Workflows, Chats, Preconditions, Vault, Settings), `AppCallTransportBridge`, `AppChatTransportBridge`, `AppFileTransferBridge`, `ZopHopNotificationListenerService` (notifications & external reply capture), `P2pServiceManager`, `ChatSyncWorker`, `BlobUploadWorker`, `BlobDownloadWorker`, `ChatNotificationActionReceiver`, Quick Settings Tile, and `AppBackupBridge`. |
| `:core:model` | Domain models (`Workflow`, `Precondition`, `Credential`, `NodeType`, `Serialization.kt`) — published via JitPack as `com.github.aman400.zophop:core-model`. |
| `:core:plugin-api` / `:core:plugin-api-kmp` | AIDL contracts (`INodePluginService`), `NodePluginManifest`, `NodePluginModule`, `ExecutionContext`, `HttpCredentialAdapter`, `UrlSecurityValidator`, `RegexSafety`, `ExecutionLogFormatter` — published via JitPack as `com.github.aman400.zophop:plugin-api`. |
| `:core:data` / `:core:data-kmp` | Encrypted vault storage (`CredentialRepository`), Room `AppDatabase` (v11 with exported schemas, `chat_messages` rich content/call history/deletion & queue/retry fields, `ChatDao`, `ChatRepository`), `ChatMediaStore` (AES-256-GCM encrypted media + share cache TTL cleanup), `ChatRichContent` (`ChatTransferState`, `ChatRichLimits`), `DefaultWorkflowInitializer`, workflow & log persistence, `SettingsRepository`. |
| `:core:engine` / `:core:engine-kmp` | `WorkflowEngine`, `PreconditionEvaluator`, `CredentialHealthChecker`, `UnifiedPluginRegistry`, `ExternalPluginExecutor`, `CurlCommandParser`, `MessageSinkExecutor`, `ChatNotificationHelper`, `ChatContextualActionEngine`, `ExternalNotificationReplyRegistry`, and core node executors. |
| `:core:ui-kmp` | Shared Compose Multiplatform UI contracts & components (`ChatBubbleWidgetRegistry`, `ChatComposerShell` + plugin registry, `CredentialSectionRegistry` / `CredentialFormState`, `WorkflowNodeConfigContracts` / `NodeConfigValidatorCommon` / `WorkflowExecutionLogParser`, `PreconditionEditorState` / `PreconditionLegacyConverterCommon`, and 7 Material 3 theme palettes). |
| `:core:ui` | Android UI helpers (`AppTimeFormat`, `TimeFormatUtils`, `LocalAppIsDark`, `BiometricAuthHelper`, `CredentialBottomSheet`, `TerminalLogBottomSheet`) extending `:core:ui-kmp`. |
| `:feature:calls:domain` | P2P audio & video call state machine (`CallCoordinator`), signaling codec (`P2pCallSignalPacket`, `CallSignalCodec`, `P2pCallMediaType`, `VIDEO_STATE`), `IceServerConfigParser`, and transport/media contracts. |
| `:feature:calls:engine` | WebRTC audio & 720p30 video engine (`WebRtcCallMediaEngine`, `CallVideoSurfaceView`), Jetpack Telecom integration (`CallsManager`), `CallForegroundService` (`microphone` + `camera`), `CallNotificationHelper`, and `CallNotificationActionReceiver`. |
| `:feature:calls:ui` | Ongoing/incoming voice & video call UI (`CallActivity`, `CallScreen` with draggable swap PiP & system Picture-in-Picture), audio route switcher, and `CallPermissionHelper` (microphone, camera & Bluetooth rationale dialogs). |
| `:feature:chat:domain` | `ChatsViewModel`, `ChatTransportBridge`, `PeerChatReconciler`, and shared chat media/device models. |
| `:feature:chat:media` | `ChatAttachmentHelper` (with animated GIF/WebP & transparent PNG sticker support and `StorageManager` clearable-cache allocation), `ChatMediaPreviewAndViewers` (CameraX, gallery, GPS, contacts, in-app `PdfRenderer` & zoomable image viewer), and `ChatPermissionHelper`. |
| `:feature:chat:transfer` | `FileTransferCoordinator`, `WebRtcFileTransferService`, and `TransferProtocol` for chunked WebRTC DataChannel transfers (256 KiB SHA-256 blocks, 16 KiB SCTP frames), resume, and cancel signaling. |
| `:feature:chat:ui` | `ChatRoutes`, `ChatsScreen`, `ChatDetailScreen`, modular `ChatDetailComposer` plugins (`ChatAndroidComposerRegistry` over KMP `ChatComposerShell` with `TextFieldState`, `Modifier.contentReceiver` keyboard GIF/sticker intake, live markdown preview, and `Emoji \| Stickers` panel), `ChatAndroidWidgetRegistry` bubbles, `ChatBubbleActivity`, `ChatLinkPreview`, and `NewChatDevicesScreen`. |
| `:feature:credentials` | Reusable Android Vault UI (`CredentialCardItem`, `CredentialFilterStrip`, `CredentialHealthcheckSection`, `CredentialHealthcheckTerminalSheet`, and `defaultFeatureCredentialRegistry` plugins). |
| `:feature:workflows` | Workflows list, Pipeline Builder editor, modular `NodeConfigWidgetRegistry` & `WorkflowCardWidget`, live Node Execution Stepper, and Complete Execution Log modal. |
| `:feature:preconditions` | Reusable Vault Preconditions list, Chained Pipeline editor (`PreconditionEditorState`), inline testing & cancellation. |
| `:feature:backup` | Portable JSON backup export/import, dependency resolution, and PBKDF2/AES password encryption. |
| `:desktopApp` | Compose Multiplatform desktop app (macOS, Windows, Linux) sharing `:core:ui-kmp` composer, widgets, credentials, workflow validation, and precondition state inside a two-pane shell. |
| `:plugins:*` | Built-in SPI plugin modules (`sms`, `notification`, `ntfy`, `gotify`, `call`, `gps`, `p2p`, `immich-kmp`). |
| `:external:telegram` | Standalone external plugin APK (`ZopHop-Telegram-Plugin-v4.7.0.apk`) communicating over AIDL IPC. |
| `:external:smtp` | Standalone external plugin APK (`ZopHop-SMTP-Plugin-v4.7.0.apk`) for STARTTLS/SMTPS/Plain email delivery over AIDL IPC. |

---

## 2. Workflows & Visual Pipeline Builder

ZopHop organizes automation into **Workflows**, each powered by a directed graph (`WorkflowGraph`) of **Triggers**, **Parsers & Extractors**, **Logic / Hardware Checks**, and **Actions**.

<p align="center">
  <img src="docs/assets/screenshots/workflows-list.png" width="260" alt="Workflows List Screen" />
  <img src="docs/assets/screenshots/pipeline-builder.png" width="260" alt="Pipeline Builder Screen" />
  <img src="docs/assets/screenshots/node-catalog.png" width="260" alt="Add Pipeline Step Node Catalog" />
</p>

### Workflow Cards & Quick Controls
<p align="center">
  <img src="docs/assets/screenshots/crop-workflow-card.png" width="520" alt="Workflow Card Cropping" />
</p>

Each workflow card displays:
- **Active Toggle Switch**: Independently enable or pause automatic triggering without deleting the pipeline.
- **Metadata Chips**: Shows node count (`2 Nodes`), link count (`1 Link`), and attached precondition count (`1 Precondition`).
- **Quick Actions**: Open **Logs** (with live history & queue), **Edit** in the Pipeline Builder, or **Delete**.

### Pipeline Builder Features
<p align="center">
  <img src="docs/assets/screenshots/crop-pipeline-nodes.png" width="520" alt="Pipeline Builder Nodes Cropping" />
</p>

- **Instant Node & Precondition Search**: Search nodes in real time by name or description inside both the Pipeline Step Picker (`AddNodeScreen`) and the Precondition / Chained Pipeline node picker (`AddChainNodeDialog`).
- **Conditional Branching**: Connections carry `outputPort` (`main`, `true`, `false`), allowing `Condition Evaluator` nodes to route true/false branches independently.
- **Per-Node Preconditions**: Attach any reusable Vault Precondition (e.g. `VPN`) or inline check directly onto individual steps.
- **Per-Node Failure Policies**:
  - `STOP_WORKFLOW`: Immediately halts downstream execution and records the failure.
  - `RETRY_WITH_BACKOFF`: Retries failed node execution automatically.
  - `CONTINUE_ON_FAILURE`: Logs the error and continues downstream nodes.
- **Dry-Run Test Mode**: Tap **Test Run** inside the Pipeline Builder using simulated trigger fields (`testSender`, `testBody`, `testPayload`, `testTitle`) to test your entire pipeline before enabling live triggers.

---

## 3. Complete Node Catalog (Triggers, Parsers, Logic & Actions)

### Triggers
| Node | `typeId` | Key Configuration | Output Variables |
| :--- | :--- | :--- | :--- |
| **SMS Trigger** | `dev.zophop.plugin.sms.SMS_TRIGGER` | Sender allowlist regex (`.*HDFCBK.*`), keyword filter regex, simulated `testSender` / `testBody`. | `sender`, `body`, `header`, `text` |
| **App Notification Trigger** | `dev.zophop.plugin.notification.NOTIFICATION_TRIGGER` | Target app package filter (comma-separated or `.*`), notification text regex, test fields. | `package_name`, `title`, `text`, `sender`, `body` |
| **P2P Message Trigger** | `dev.zophop.plugin.p2p.P2P_MESSAGE_TRIGGER` | Paired peer regex (`peerIdFilter`), topic regex (`topicFilter`), body regex (`bodyRegex`), optional single-peer Vault credential. | `body`, `text`, `sender`, `topic`, `peer_id`, `peer_name`, `peer_ip`, `vpn_interface`, `timestamp`, `key_version`, `message_id` |
| **Manual Action Trigger** | `MANUAL_TRIGGER` | Simulated event body JSON/text (`testBody`). | `body`, `text`, `timestamp` |
| **Cron Schedule Trigger** | `CRON_TRIGGER` | Interval or cron expression (`every 15m`, `hourly`, `daily`, `0 8 * * *`), simulated `testPayload`. | `body`, `text`, `sender`, `timestamp` |
| **Incoming Call Trigger** | `dev.zophop.plugin.call.CALL_TRIGGER` | Caller number regex filter (`.*555.*`). Requires `READ_PHONE_STATE`. | `caller_number`, `sender`, `header` |

### Parsers & Formatters
| Node | `typeId` | Capabilities | Output Variables |
| :--- | :--- | :--- | :--- |
| **Parse Notification** | `PARSE_NOTIFICATION` | Extracts fields from notification text using regex into a custom `outputKey`. | `code`, `otp`, or custom `outputKey` |
| **Regex Parser** | `REGEX_PARSER` | Extracts matched text, capture group 1, or named regex groups `(?<amount>...)` into `ExecutionContext`. | `code`, `otp`, `outputKey`, named groups |
| **JSON Parser** | `JSON_PARSER` | Extracts structured fields from `http_response`, `body`, or custom `inputVariable`. Strips Markdown code fences automatically. | `json_output`, `code`, `otp`, `outputKey` |
| **Template Formatter** | `TEMPLATE_FORMATTER` | Interpolates `${var}` and `{var}` tokens into reusable formatted payloads. | `formatted_payload`, `payload` |

#### JSON Parser Query Syntax
`JsonParserExecutor` supports rich path expressions and 8 target type conversions:
- **Nested & Bracket Keys**: `data.user.id`, `data['x-api-status']`
- **Array Indexing & Negative Indices**: `items[0].code`, `items[-1]` (last element), `matrix[0][1]`
- **Wildcard Projection**: `users[*].name`
- **Collection Lengths**: `items.length`, `items.size`, `items.count`
- **Recursive Deep Search**: `..otp` (finds the first non-null `otp` key at any depth)
- **Target Types (`targetType`)**: `AUTO`, `STRING`, `NUMBER`, `DOUBLE`, `BOOLEAN`, `JSON_STRING`, `COUNT`, `ARRAY` (with `defaultValue` fallback).

### Logic & Hardware / Network Checks
- **Condition Evaluator (`CONDITION`)**: Branches execution onto `"true"` or `"false"` output ports. Supported operators:
  - String: `EQUALS` (`==`), `NOT_EQUALS` (`!=`), `CONTAINS`, `NOT_CONTAINS`, `STARTS_WITH`, `ENDS_WITH`, `REGEX_MATCH`, `NOT_REGEX_MATCH`
  - Presence: `NOT_EMPTY`, `IS_EMPTY`
  - Numeric: `GREATER_THAN` (`>`), `GREATER_THAN_OR_EQUAL` (`>=`), `LESS_THAN` (`<`), `LESS_THAN_OR_EQUAL` (`<=`)
- **VPN Condition Check (`VPN_CHECK`)**: Inspects active VPN transport/interfaces (`tun`, `wg`, `tailscale`). Outputs `vpn_connected`, `vpn_interface`, `vpn_type`.
- **GPS / Location Condition Check (`GPS_CHECK`)**: Verifies location services and captures coordinates. Outputs `gps_enabled`, `latitude`, `longitude`, `accuracy`, `maps_url`, `location_provider`.
- **Internet & Network Check (`INTERNET_CHECK`)**: Verifies active Internet and optional transport (`ANY`, `WIFI`, `CELLULAR`). Outputs `internet_connected`, `network_type`, `is_metered`.
- **Bluetooth Condition Check (`BLUETOOTH_CHECK`)**: Inspects Bluetooth power, bonded devices, and optional target device name filter. Outputs `bluetooth_enabled`, `bluetooth_connected`, `connected_device_name`, `connected_device_address`, `bonded_device_count`.
- **SIM Card Condition Check (`SIM_CHECK`)**: Inspects SIM ready state and optional carrier name filter (`Jio`, `Airtel`, `T-Mobile`). Outputs `sim_ready`, `carrier_name`, `sim_count`, `is_roaming`.
- **Battery & Power Check (`BATTERY_CHECK`)**: Validates minimum battery percentage and optional charging requirement. Outputs `battery_percent`, `is_charging`, `charging_status`.

### Actions & Delivery
| Node | `typeId` | Capabilities | Output / Notes |
| :--- | :--- | :--- | :--- |
| **Send P2P Message** | `dev.zophop.plugin.p2p.P2P_MESSAGE_ACTION` | Delivers SPKI-pinned TLS messages (`HTTPS`, `WSS`, or `AUTO`) with optional AES-256-GCM body E2EE to a paired peer over VPN or LAN. | `p2p_status`, `p2p_ack`, `p2p_endpoint_used`, `p2p_peer_id`, `p2p_latency_ms` |
| **Message Sink (Save to Chat)** | `MESSAGE_SINK_ACTION` | Persists workflow payloads into ZopHop's Room-backed Chats (`chatTitle`, `senderLabel`, `messageBody`, `direction`, `notifyMode`: `NONE`/`HIGH`/`SILENT`). | `chat_message_id`, `chat_id` |
| **ntfy Push Action** | `dev.zophop.plugin.ntfy.NTFY_ACTION` | Delivers to ntfy.sh or self-hosted ntfy with topic, priority (`1–5`), title, tags, and `NTFY_AUTH` / `BEARER_TOKEN` Vault credentials. | Structured redacted request/response logs |
| **Gotify Push Action** | `dev.zophop.plugin.gotify.GOTIFY_ACTION` | Delivers to Gotify servers with priority (`1–10`) and `X-Gotify-Key` (`GOTIFY_AUTH`) Vault credentials. | Structured redacted request/response logs |
| **HTTP Webhook Action** | `HTTP_ACTION` | `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `HEAD` with query params, headers, `JSON`/`FORM_DATA`/`RAW`/`NONE` body, expected status code, Vault credential attachment, and **Import from cURL**. | `http_response`, `http_status` |
| **Send System Notification** | `SEND_NOTIFICATION_ACTION` | Displays a local Android notification using `${variable}` title & content templates. | Requires `POST_NOTIFICATIONS` on Android 13+ |
| **Send SMS Action** | `dev.zophop.plugin.sms.SEND_SMS_ACTION` | Sends an outbound SMS via device SIM using recipient & body templates. | Requires `SEND_SMS` |
| **Get Current Location** | `dev.zophop.plugin.gps.GET_LOCATION_ACTION` | Fetches GPS/Network/Passive coordinates and Google Maps URL. | `latitude`, `longitude`, `accuracy`, `maps_url` |
| **Disconnect / Answer Call** | `dev.zophop.plugin.call.DISCONNECT_CALL_ACTION` / `ANSWER_CALL_ACTION` | Rejects or answers incoming calls paired with `CALL_TRIGGER` (Android 9.0+). | `call_status` |
| **Telegram Notification** *(External APK)* | `dev.zophop.plugin.telegram.TELEGRAM_ACTION` | Sends formatted messages to Telegram chats/channels via `@BotFather` token (`TELEGRAM_AUTH`). | Install `ZopHop-Telegram-Plugin-v4.7.0.apk` |
| **Send Email (SMTP)** *(External APK)* | `dev.zophop.plugin.smtp.SMTP_ACTION` | Sends plain-text or HTML emails via STARTTLS, SMTPS, or Plain SMTP (`SMTP_AUTH`). | Install `ZopHop-SMTP-Plugin-v4.7.0.apk` |

---

## 4. HTTP Webhook Action & Import from cURL

The **HTTP Webhook Action** editor includes dynamic `${variable}` quick-insert chips, secret field masking toggles, Vault credential adapters (automatically attaching `Authorization` or `X-Gotify-Key`), and one-tap **Import from cURL**.

<p align="center">
  <img src="docs/assets/screenshots/http-webhook-config.png" width="270" alt="HTTP Webhook Action Editor" />
  <img src="docs/assets/screenshots/crop-curl-import.png" width="380" alt="Import from cURL Dialog" />
</p>

`CurlCommandParser` parses standard `curl` commands (including clipboard paste and a built-in **Use Sample** preview) supporting:
- Methods: `-X` / `--request` (auto-infers `POST` when body flags are supplied, or `GET` with `-G`)
- Headers & Auth: `-H` / `--header`, `-u user:pass` (Basic Auth), `-A` (`User-Agent`), `-b` (`Cookie`), `-e` (`Referer`)
- Payloads & Query Strings: `-d` / `--data` / `--data-raw` / `--data-binary` / `-F` and URL query parameters (`?source=zophop`)
- Automatic preview card showing parsed HTTP method, base URL, header count, query parameter count, body type (`JSON`, `FORM_DATA`, `RAW`), and payload preview before applying.

---

## 5. Encrypted P2P Mesh, Conversation Bubbles & Unified Chats

ZopHop includes a peer-to-peer encrypted mesh transport (`:plugins:p2p`) and a WhatsApp-style **Chats** tab (`ChatsScreen`, `ChatDetailScreen`, `ChatBubbleActivity`, `NewChatDevicesScreen`) stored locally in Room (`AppDatabase` v11 `chat_messages`).

### Pairing & Mesh Management (`P2P Mesh Devices`)
- Open the **Vault (Credentials)** tab and expand the collapsible **P2P Mesh Devices** card (collapsed by default) to view your local Peer ID, SPKI TLS pin, active mDNS LAN announcements, and paired peer count.
- **Pair Devices**: Share your device QR payload (`QrCodeCodec`) or scan a peer's QR code / select a nearby mDNS peer (displaying peer avatars, display names, and `@username` handles before and after pairing). ZopHop pins the peer's ECDSA P-256 SPKI SHA-256 fingerprint (`P2P_PEER` credential) and derives a shared secret for HMAC authentication and optional AES-256-GCM body encryption. Re-pairing an existing peer reconciles its chat thread cleanly by Peer ID without creating duplicate threads.
- **Endpoints, Health Probe & Optional History Cleanup**: Configure primary VPN (Tailscale `100.64.0.0/10` / `*.ts.net` or WireGuard) and fallback LAN endpoints, rotate local TLS keys (`Rotate`), and run live **Ping / Health Probes** against paired peers. Deleting a `P2P_PEER` credential offers an optional **"Also delete chat history for this peer"** checkbox to remove stored messages alongside unpairing.

### Chat Listing, Zero-Config P2P Delivery & Notification Banner
- **Unified Threads & Zero-Config P2P Reception**: Direct P2P conversations and `Message Sink` workflow alerts for the same peer are automatically reconciled into a single thread (`MainViewModel`), while standalone workflow sinks (SMS, Notification, Call, HTTP, Workflow) render with source-coded cards, workflow names, and `#topic` pills. Remote workflow P2P messages delivered to a paired device also land directly in **Chats** even if the receiver has no local `P2P_MESSAGE_TRIGGER` + `MESSAGE_SINK_ACTION` workflow configured.
- **Iconified Global Search**: Tap the top-bar Search icon in **Chats** to filter both threads and individual stored messages (`RoomChatRepository.searchMessages`), displaying highlighted snippets, `#executionId` tags on workflow messages, and tapping any match auto-scrolls directly to that message in the thread.
- **Enable App Notifications & Full-Screen Call Banners**: When system notifications are disabled or `POST_NOTIFICATIONS` is not granted, `ChatsScreen` surfaces an inline **Enable App Notifications** banner that triggers either the native Android runtime permission prompt or `NotificationPermissionRationaleDialog` (*Notification Permission Required* → *Open Settings*). When notifications are enabled and paired devices are configured, if Android 14+ denies `USE_FULL_SCREEN_INTENT` by default (common on sideloaded builds), `ChatsScreen` also surfaces an **Enable Full-Screen Calls** banner linking directly to system full-screen call alert settings.
- **Clear All & Thread Deletion**: Overflow **Clear all chats** and long-press thread delete both prompt confirmation dialogs.
- **New Chat FAB**: Tap the **New chat** button to open `NewChatDevicesScreen`, showing paired devices with their profile avatars, `@username` handles, and live `Online` / `Paired` + VPN/LAN endpoint badges.
- **P2P Profiles, Photo/Cover Sync & `@username` Mentions**: Customize your **Profile Photo**, **Cover Photo**, **Display Name**, and unique **`@username`** (`^[a-z][a-z0-9_]{2,23}$`) in `MyProfileSheet` (with automatic migration for existing identities and peers). Updates sync over encrypted P2P (`chat.profile`, `PATH_PAIR`, and `PATH_HELLO`) to `PeerProfileSheet` (read-only with tap-to-copy `@username`), `ChatsScreen`, `ShareActivity`, and `CredentialsScreen`. Typing `@` in the composer opens an autocomplete bar matching by display name or `@username`, inserting canonical `@username` tokens that render as clickable `@DisplayName` mentions in chat bubbles and Conversation Bubbles (`ChatBubbleActivity`).

### Chat Window, Conversation Bubbles, Smart Actions & External Reply Bridging
- **Nested Workflow Inner Bubbles, Sticky Headers & Deleted Messages**: Workflow-generated messages inside a conversation render an inner card showing the source icon, workflow title, `#executionId` badge in the top-right corner, and body text. Smooth WhatsApp-style scrolling surfaces auto-dismissing relative **sticky date headers** (`Today`, `Yesterday`, date labels), **deleted message placeholders**, and a compact topbar overflow menu for Settings, Queue Rules, and Clear/Delete actions.
- **Unified Modular Composer, Emoji Reactions & Stickers (`ChatComposerShell`)**: Both Android and Desktop share a unified, interface-driven composer card connecting Reply/Edit/Attachment-Processing headers, a collapsible **Live Markdown Preview** strip, an expandable Markdown formatting toolbar (`B`, `I`, `S`, code, quote, lists, checklists), `@username` mention autocomplete, voice note hold/lock recording, and a locked-height **Emoji | Stickers** tabbed panel (zero keyboard↔panel jump on Android). Long-press any message to add/toggle quick reactions (`👍`, `❤️`, `😂`, `😮`, `😢`, `🙏`) or pick any emoji via `ChatFullEmojiPickerSheet` (`androidx.emoji2.emojipicker.EmojiPickerView`), and send 1–6 standalone emojis for automatic large-emoji rendering (`analyzeEmojiOnlyMessage`).
- **P2P Audio & Video Calls, PiP & Patchy-Network Recovery (`:feature:calls:*`)**: Tap the **Voice call** or **Video call** icon in a P2P chat header to launch an end-to-end encrypted WebRTC call (`CallActivity` + `CallScreen` + `CallForegroundService` using Android 14+ `microphone` and `camera` foreground service types). Signaling travels over ZopHop's SPKI-pinned P2P mesh (`CallCoordinator`, `AppCallTransportBridge`), integrates with Jetpack Telecom (`CallsManager` / `MANAGE_OWN_CALLS`), surfaces full-screen incoming audio/video call notifications with **Accept** / **Decline** / **Mute** / **Hang up** actions (`CallNotificationHelper`), and logs rich audio/video `CALL` history cards back into the chat thread. Video calls support 720p30 camera capture (`WebRtcCallMediaEngine`), front/rear camera switching, camera on/off signaling (`VIDEO_STATE`), an auto-hiding HUD, a draggable tap-to-swap self-preview (`CallVideoSurfaceView`), and Android **Picture-in-Picture (PiP)** mode when minimizing or leaving the screen (automatically suspending camera capture when backgrounded outside PiP). Both call types support live audio routing (`Phone`, `Speaker`, `Bluetooth`, `Wired Headset`), guided `RECORD_AUDIO` / `CAMERA` / `BLUETOOTH_CONNECT` permission rationale dialogs (`CallPermissionHelper`), and automatic ICE restarts across patchy networks (`RECONNECT_OFFER` / `RECONNECT_ANSWER`) with live transport badges (`Direct LAN`, `VPN`, `Direct P2P`, `Direct STUN`, `Relay`).
- **Hybrid Chunked Large File Transfers (Up to 1 GiB)**: Attachments up to 1.5 MiB (`MAX_INLINE_TRANSFER_BYTES`) travel inline in P2P wire packets, while files and media up to **1 GiB** (`MAX_ATTACHMENT_BYTES`) automatically stream via chunked **Direct WebRTC DataChannel** (`P2P_WEBRTC` in 256 KiB SHA-256 blocks / 16 KiB SCTP frames) when peers are online, or fall back to a self-hosted AES-256-GCM encrypted **Blob Server** (`BLOB_SERVER` via `BlobUploadWorker` / `BlobDownloadWorker` and `BLOB_AUTH` Vault credentials) when offline. Chat bubbles provide **Pause**, **Resume**, and **Cancel** controls, clear `Paused` / `Cancelled` / `Failed` status badges (never stuck at a stale percentage), and block Open/Share/Forward actions until verified complete (`ChatTransferState`).
- **Direct Keyboard GIFs, Stickers & Animated WebP**: Inserting GIFs or stickers from Android's keyboard (`TextFieldState` + `Modifier.contentReceiver` in `ChatDetailComposer`) sends directly inside the active chat window instead of opening the external share picker, with `ImageDecoder` / `AnimatedImageDrawable` playback and transparent PNG sticker support.
- **Rich Media Attachments, In-App Viewers & Permission Rationales (`ChatAttachmentHelper`, `ChatMediaStore`, `ChatPermissionHelper`)**: Capture photos via CameraX or pick multiple photos, documents/PDFs (with `PdfRenderer` thumbnails and a dedicated in-app page-by-page PDF & zoomable photo viewer), GPS coordinates (with reverse-geocoded labels), or phone contacts. Media is compressed with EXIF orientation normalization, encrypted at rest with AES-256-GCM (`ChatMediaStore`), cached in a bounded 16 MB `LruCache` (`ChatMediaBitmapCache`) with sample-size downsampling, and exported to a temporary `FileProvider` share cache with 10-minute TTL cleanup (`cleanupStaleShareCache`). Denied Camera, Storage/Photos, Location, Contacts, or Notification permissions display clear **rationale dialogs** with direct App Settings recovery.
- **Android Conversation Bubbles (`ChatBubbleActivity`)**: On Android 11+ (API 30+), ZopHop publishes long-lived dynamic `Conversation` shortcuts (`ShortcutInfoCompat` + `LocusIdCompat` + adaptive avatars) and attaches `BubbleMetadata` targeting the embedded, resizable `ChatBubbleActivity`. Opening a thread or sending an inline notification reply preserves active floating bubbles and suppresses duplicate alert badges (`preserveActiveBubbles = true`, `suppressBubbleNotification = true`).
- **External App Notification Reply Bridging (`ExternalNotificationReplyRegistry`)**: `ZopHopNotificationListenerService` captures inline-reply `PendingIntent` + `RemoteInput` actions from incoming external messaging app notifications (e.g. WhatsApp, Telegram) and cleans up entries when notifications are dismissed. Users can send replies directly back through the external messaging app from ZopHop's Chat Window, Conversation Bubble, or ZopHop's own notification inline **Reply** action (`ChatNotificationActionReceiver`), recording the reply locally with `SENT`/`FAILED` status.
- **Smart Chat Actions (`ChatContextualActionEngine`, 100% Offline)**: Combines deterministic domain detectors and AOSP `TextClassifier` (with zero Play Services dependencies) to render contextual action chips inside chat bubbles (`Copy OTP` using Android 13+ `ClipDescription.EXTRA_IS_SENSITIVE`, `Open Maps`, `Save Contact`, `Add Calendar Event`, `Open Link`), plus a one-tap `Copy OTP <code>` action on high-priority chat notifications. Controlled via **Settings → Smart Chat Actions**.
- **Delivery Ticks, Precondition-Gated Queue & Battery-Efficient Auto-Retry**: Outgoing P2P messages track `Pending`, `Queued`, `Sent`, `Delivered`, `Read`, and `Failed` states. Before sending, `P2pServiceManager` checks effective delivery rules (global Settings defaults or per-peer **Queue & Precondition Rules** via `P2pPeerDeliveryPolicyDialog` in the Chat top bar or Vault peer card): **Require VPN**, **Peer Healthcheck (`/p2p/v1/health`)**, and **Attached Vault Preconditions**. When preconditions fail or a peer is unreachable, messages stay `QUEUED` and flush on OS connectivity/VPN recovery (`ConnectivityMonitor` via `NetworkCapabilities.TRANSPORT_VPN`) or bounded exponential backoff (`ChatSyncWorker`) without battery-draining polling loops. Once `maxAutoRetries` or `queueTimeoutMinutes` is exhausted (or cancelled), items transition cleanly to `FAILED` with an in-chat **Queued for auto-retry** banner (**Retry all**) and one-tap manual retry.
- **Pull-on-Ping & Opportunistic Peer Sync**: Authenticated `/p2p/v1/health` and `/p2p/v1/hello` responses advertise a peer-scoped `pendingMessageCount` (including only queued messages whose `requireVpn` transport and attached Vault preconditions currently pass). When a peer observes pending items (or makes an authenticated request), `P2pServiceManager` runs paginated `/p2p/v1/pull` + `/p2p/v1/pull-ack` sync and triggers a debounced outbound flush so messages queued while one device was offline sync immediately on reconnection.
- **Interactive Links, Phones & Emails**: Automatically detects public/private URLs, phone numbers, and email addresses (without false positives on 6-digit OTPs or dates). Tap a URL to open it, or tap a phone/email for **Call**, **Send SMS**, **Send email**, and **Copy** actions.
- **WhatsApp-Style Link Previews**: Fetches and caches OpenGraph/HTML metadata (`title`, `description`, `siteName`, thumbnail) for public HTTP/HTTPS links (`ChatLinkPreviewRepository`) with DNS-pinned & network-interceptor SSRF protection (`createPublicPreviewDns`, `createPublicPreviewNetworkInterceptor`) rejecting `localhost`, `.local`, loopback, private/CGNAT LAN/Tailscale IPs, obfuscated numeric/hex/octal hosts, embedded credentials, and unsafe redirects.
- **Multi-Select, Free Text Selection, Share & Search**: Long-press messages to copy, share, delete, inspect **Message info** (timestamps, workflow metadata, detected entities), or enter free `SelectionContainer` text-selection mode. Use top-bar **Search in chat** (`Previous` / `Next`) to step through matches inside a thread.
- **Heads-Up Notifications**: Incoming `Message Sink` (`HIGH`) and P2P chat notifications include inline **Reply**, contextual **Copy OTP** (when enabled), and **Mark as read** actions (`ChatNotificationActionReceiver`), and are suppressed automatically via ordered broadcasts while that thread is open.

---

## 6. Preconditions & Chained Check Pipelines

Preconditions guard workflows or individual nodes so executions never fail blindly when your VPN is disconnected or your self-hosted server is asleep.

<p align="center">
  <img src="docs/assets/screenshots/preconditions-list.png" width="270" alt="Preconditions Screen" />
  <img src="docs/assets/screenshots/crop-precondition-chain.png" width="440" alt="Chained Precondition Card Cropping" />
</p>

### 7 Precondition Types
| Type | What It Evaluates |
| :--- | :--- |
| **Internet Check** (`INTERNET_CHECK`) | Active cellular, Wi-Fi, or Ethernet connectivity. |
| **VPN Check** (`VPN_CHECK`) | Active `TRANSPORT_VPN` or virtual interface (`tun0`, `wg`, `tailscale`). |
| **Health Check** (`HEALTH_CHECK`) | Pre-flight `GET`/`HEAD`/`POST` probe to a URL with custom headers and expected HTTP status. |
| **SIM Check** (`SIM_CHECK`) | Active SIM readiness, optional carrier name (`Jio`, `Airtel`, etc.), and slot index. |
| **GPS Check** (`GPS_CHECK`) | Verifies device location hardware is enabled. |
| **Battery Check** (`BATTERY_CHECK`) | Minimum battery percentage threshold and optional charging requirement. |
| **Chained Pipeline** (`CHAINED_CHECK`) | Executes a full multi-step sub-workflow (e.g., `VPN Connected → HTTP Health Probe → JSON Parser → Condition Evaluator`) as a single reusable precondition! |

### Failure Policies & Backoff Strategies
Every precondition defines what happens when a check does not pass:
- **`FAIL_IMMEDIATELY`**: Aborts execution and records the failure reason.
- **`RETRY`**: Retries up to `maxRetries` times using `retryIntervalSeconds` and one of 4 backoff strategies (`calculateRetryDelaySeconds`):
  - `FIXED`: Constant delay (`baseIntervalSeconds`)
  - `LINEAR`: `baseIntervalSeconds * attempt`
  - `EXPONENTIAL`: `baseIntervalSeconds * 2^(attempt - 1)`
  - `RANDOMIZED`: Full-jitter random delay between `1` and the exponential ceiling
- **`QUEUE`**: Parks the execution in ZopHop's background queue until the condition is satisfied or `queueTimeoutMinutes` expires.

> **Inline Testing & Safe Cancellation**: Tap **Test** on any precondition card to watch live step progress. Ongoing precondition or workflow runs can be cancelled safely via the **Cancel Execution Confirmation** dialog (`CancelExecutionConfirmDialog`) so accidental taps never abort active runs prematurely.

---

## 7. Execution Logs, Live Stepper, Queue & Cancellation

<p align="center">
  <img src="docs/assets/screenshots/execution-logs.png" width="265" alt="Execution History & Live Stepper" />
  <img src="docs/assets/screenshots/complete-log-dialog.png" width="265" alt="Complete Execution Log Modal" />
</p>

<p align="center">
  <img src="docs/assets/screenshots/crop-execution-stepper.png" width="380" alt="Execution Stepper Card Cropping" />
  <img src="docs/assets/screenshots/crop-complete-log.png" width="380" alt="Complete Execution Log Cropping" />
</p>

- **Live `NodeExecutionStepper`**: Displays per-step status (`PENDING`, `RUNNING`, `SUCCESS`, `FAILED`, `IGNORED`), millisecond timings, and expandable step summaries.
- **Complete Execution Log Modal**:
  - Filter steps by **All**, **Passed**, or **Errors**.
  - Inspect total execution duration, **WF ID** (`WF: 86C5Q60V`), and **Execution ID** (`Exec: 24b2ec28`) with one-tap copy.
  - Structured redacted sections (`--- Request ---`, `--- Headers ---`, `--- Body ---`, `--- Response ---`) automatically mask sensitive headers (`Authorization: Bearer ***`, `X-Gotify-Key: ***`, tokens, cookies).
  - **Copy All** exports the full execution trace to clipboard for debugging.
- **Background Queue Management**:
  - Queued runs appear in the **Queue** tab with actions to **Process Now**, **Retry from Failed Node**, or **Cancel** (with confirmation dialog).
- **Quick Settings Tile & Status Notifications**:
  - Add the **SMS Automations** Quick Settings tile (`WorkflowsTileService`) to toggle global automations from your notification shade.
  - Foreground status alerts notify on waiting preconditions, active execution, delivery success, or direct cancellation via `WorkflowCancelReceiver`.

---

## 8. Encrypted Credential Vault & Biometric Lock

<p align="center">
  <img src="docs/assets/screenshots/vault-screen.png" width="265" alt="Encrypted Credential Vault Screen" />
  <img src="docs/assets/screenshots/crop-vault-card.png" width="440" alt="Biometric Banner & Credential Card Cropping" />
</p>

### Built-In & Plugin Credential Types
| Type | Stored Fields | Where Used |
| :--- | :--- | :--- |
| `BEARER_TOKEN` | `token` | HTTP Webhooks (`Authorization: Bearer ...`), ntfy.sh, fallback for custom plugins |
| `BASIC_AUTH` | `username`, `password` | HTTP Webhooks, reverse proxies (`Authorization: Basic ...`) |
| `HEADER_SET` | `headers` (multiline `Key: Value`) | Custom API keys, Cloudflare Access headers |
| `NTFY_AUTH` | `serverUrl`, `topic`, `token` | ntfy Push Action & HTTP Webhook adapter |
| `GOTIFY_AUTH` | `serverUrl`, `appToken` | Gotify Push Action & HTTP Webhook adapter (`X-Gotify-Key`) |
| `P2P_PEER` / `P2P_IDENTITY` | `peerId`, `primaryEndpoint`, `fallbackEndpoint`, `pinSha256`, `sharedSecret` | Encrypted P2P Mesh triggers, actions, direct chats & local TLS listener |
| `BLOB_AUTH` | `serverUrl`, `token` | **ZopHop Server** (`zophop-server`) for encrypted Cloud & Chat Backups and >1.5 MiB large file transfers (also compatible with `RELAY_AUTH` and `BEARER_TOKEN`) |
| Plugin Specs (e.g. `TELEGRAM_AUTH`, `SMTP_AUTH`) | Defined dynamically by plugins | Discovered automatically via `CredentialSpecRegistry` |

- **Hardware Encryption**: Stored via per-value AES-256-GCM encryption (`enc:v1:` / `enc:v2:` with domain-separated AAD) inside `MODE_PRIVATE` `SharedPreferences`, backed by an Android KeyStore AES-256 master key.
- **Biometric / Device Lock Protection**: Enabling **Lock Credentials with Device Lock** requires Fingerprint, Face Unlock, or Device PIN/Pattern (`BiometricAuthHelper`) before revealing secret values, toggling security settings, or opening per-peer **Queue & Precondition Rules** from Vault peer cards or Chat headers.
- **Usage Tracking**: Every Vault card displays usage badges (e.g. `1 Workflow`) so you know which pipelines depend on a credential before editing or deleting it.

---

## 9. Settings, Themes, Concurrency & Portable Backups

<p align="center">
  <img src="docs/assets/screenshots/settings-appearance.png" width="255" alt="Settings Appearance & Master Switch" />
  <img src="docs/assets/screenshots/settings-concurrency.png" width="255" alt="Settings Palettes & Concurrency" />
  <img src="docs/assets/screenshots/settings-backup-plugins.png" width="255" alt="Settings Backup & Installed Plugins" />
</p>

### Appearance & Theme Palettes (7 Themes)
<p align="center">
  <img src="docs/assets/screenshots/crop-theme-palettes.png" width="480" alt="Theme Palettes Cropping" />
</p>

Switch between **System**, **Light**, and **Dark** modes and pick from 6 curated palettes plus **Material You** (Android 12+ dynamic wallpaper theming). All palettes define full Light and Dark `surfaceContainer*`, `outline`, and `outlineVariant` tokens for consistent contrast across tabs, cards, and the Chat Listing / Chat Window (`LocalAppIsDark`):
- **Emerald & Amber** *(ZopHop classic)*
- **Ocean & Teal**
- **Indigo & Violet**
- **Crimson & Coral**
- **Forest & Citrus**
- **Slate & Steel**
- **Material You** *(Matches device wallpaper)*

### Concurrency & Execution Queue Tuning
<p align="center">
  <img src="docs/assets/screenshots/crop-concurrency-queue.png" width="480" alt="Concurrency & Execution Queue Cropping" />
</p>

- **Max Parallel Executions**: `1–10` concurrent runs (Default: `3`).
- **Max Queue Size**: `5–100` background queued runs (Default: `20`).
- **Queue Expiry Timeout**: `1–60` minutes before waiting executions expire (Default: `10m`).

### Time Format (`TimeFormatSettingsCard`) & Smart Chat Controls
- **Time Format (`12-Hour` / `24-Hour` / `System`)**: Switch between **12-Hour** (default), **24-Hour**, and **System** formatting (`AppTimeFormat` / `TimeFormatUtils`) consistently across Chats, Workflows, Execution Logs, and Settings.
- **Smart Chat Actions (`On-Device Contextual Chips`)**: Enable or disable offline contextual action chips (`Copy OTP`, `Open Maps`, `Save Contact`, `Add Calendar Event`) inside chat bubbles and chat notifications.
- **Workflow Execution Alerts**: Guarded by runtime `POST_NOTIFICATIONS` / notification settings checks and `NotificationPermissionRationaleDialog` so enabling alerts never fails silently on Android 8–16+.

### P2P Mesh Listener, Chat Queue Policy & Voice Call Traversal
- **Listener & Network Mode (`P2pSettingsCard`)**: Toggle the P2P TLS listener, customize the listening port (`1024–65535`, default `8443`), choose **Mesh VPN + LAN** vs **Strict VPN-Only**, refresh detected endpoints, pair devices, or rotate device certificates.
- **Chat Queue, Preconditions & Auto-Retry Defaults**:
  - **Require VPN for P2P Chat** (Default: `Off`): Queues outgoing P2P chat messages whenever VPN is inactive and enforces VPN endpoints/transports.
  - **Peer Healthcheck Before Flush** (Default: `Off`): Probes `/p2p/v1/health` once per peer batch before sending and triggers Pull-on-Ping if the peer reports queued messages.
  - **Attached Vault Preconditions**: Select reusable Vault Preconditions (e.g. VPN, Battery, HTTP Health) applied globally unless overridden per peer via **Queue Rules**.
  - **Retry & Timeout Bounds**: Configure **Max Retries** (`0–25`, default `5`), **Base Interval** (`5–3600` seconds, default `15s` with exponential backoff), and **Queue Timeout** (`1–10080` minutes, default `60m`).
- **P2P Audio & Video Calls — STUN/TURN & Wake (`P2pCallTraversalSettingsCard`)**:
  - Toggle off-LAN ICE traversal (`stun:`/`stuns:` comma-separated list, optional `turn:`/`turns:` relay URI + username/password validated by `IceServerConfigParser`) for both P2P voice and video calls.
  - Toggle **Force TURN Relay** to route all call audio and video media through your TURN server and mask peer IP addresses.
  - Select an enabled `ntfy` or `Gotify` **Call Wake Ping Relay** node (`p2pCallWakeNodeId`) to wake a sleeping peer and retry when a direct invite fails.

### Backup & Data Management + Installed Node Plugins
<p align="center">
  <img src="docs/assets/screenshots/crop-backup-plugins.png" width="480" alt="Backup & Plugins Card Cropping" />
</p>

- **Selective Export & Dependency Auto-Resolution**: Choose specific workflows, and ZopHop automatically bundles referenced Vault credentials and Precondition rules (`Auto-Include Dependencies`), or optionally exports all credentials and rules.
- **Password-Encrypted Backups & Local Archives (`.zophopbackup`)**: Toggle **Encrypt Secrets with Password** for JSON backups, or export/import streaming `.zophopbackup` ZIP archives with **separate Chats and Media** (Photos, Videos, Audio, Documents).
- **Encrypted Cloud & Chat Backup (Server Token + S3 / MinIO)**:
  - Open **Settings → Backup & Data Management → Cloud & Chat Backup** (full-screen).
  - **Vault Credential Integration**: Select a saved **`BLOB_AUTH`** (**ZopHop Server**) Vault credential containing your **Backup Server URL** and per-user **Server Token**.
  - **Backup Key Modes**: Choose either **Easy Restore (Server-Managed)** (server wraps the backup root key using `BACKUP_MASTER_KEY`) or **Zero-Knowledge (Passphrase + Recovery Key)** (client-side PBKDF2-encrypted key envelope).
  - **Recovery Email Verification (SMTP)**: Enter a recovery email, tap **Send Code**, and verify the 6-digit OTP for account portal sign-in and recovery.
  - **Incremental Chats & Media + Scheduling**: Toggle **Include Chat History** (delta chunks) and **Include Media** (deduplicated via per-user `HMAC-SHA256` blind keys) separately, enable **Back up over Wi-Fi only**, and choose **Off / Daily / Weekly** automatic backups.
- **Import Conflict Resolution**: When restoring via **Save to File**, **Copy**, or **Share**, choose between `OVERWRITE`, `KEEP_BOTH`, or `SKIP_EXISTING`. On fresh devices missing `P2P_IDENTITY`, ZopHop auto-suggests restoring your peer identity so chats remain linked.
- **App Permissions & Plugin Discovery**: View and grant built-in permissions (`RECEIVE_SMS`, `SEND_SMS`, `ACCESS_FINE_LOCATION`, `READ_PHONE_STATE`, `RECORD_AUDIO`, `CAMERA` prompted on video/photo capture, `BLUETOOTH_CONNECT`, `POST_NOTIFICATIONS`, `USE_FULL_SCREEN_INTENT`, Notification Listener, Battery Optimization) and inspect installed external node plugins.

---

## 10. First-Time Setup & Self-Hosted Server Guides

### Step 1: Install Signed APKs & Starter Workflow
1. Download the APK matching your device architecture (recommended for smaller download size, e.g., `ZopHop-arm64-v8a-v4.7.0.apk` for modern Android phones, `ZopHop-armeabi-v7a-v4.7.0.apk` for 32-bit ARM, or `ZopHop-x86_64-v4.7.0.apk` / `ZopHop-x86-v4.7.0.apk`), or the universal all-ABI `ZopHop-v4.7.0.apk` (and optionally `ZopHop-Telegram-Plugin-v4.7.0.apk` / `ZopHop-SMTP-Plugin-v4.7.0.apk`) from [GitHub Releases](https://github.com/aman400/zophop/releases). The docs webpage and in-app updater automatically pick the matching ABI APK and fall back to the universal APK if needed.
2. Install on Android 8.0 (API 26) or higher.
   - If Google Play Protect prompts on sideloaded builds, tap **More details** → **Install anyway**.
3. On first launch, `DefaultWorkflowInitializer` seeds a one-time **Initial Starter Workflow** (`Manual Action Trigger` → `Message Payload Formatter` → `Send System Notification`) and persists initialization in `zophop_workflow_init_prefs` so deleting it keeps it deleted permanently.

### Step 2: Grant Permissions & Battery Exemption
Open **Settings & Permissions**:
1. Grant **Receive SMS** (`RECEIVE_SMS`) and/or **Read App Notifications** (`BIND_NOTIFICATION_LISTENER_SERVICE`).
2. Grant **Show Notifications** (`POST_NOTIFICATIONS`) on Android 13+.
3. On Android 14–16 devices, grant **Full-Screen Call Alerts** (`USE_FULL_SCREEN_INTENT`) so incoming P2P calls can wake the device and show `CallActivity` over the lockscreen: on non-Play-Store or sideloaded builds the OS can deny `USE_FULL_SCREEN_INTENT` by default—tap **Enable Full-Screen Calls** on the Chats banner (or open **Settings → App Permissions → Full-Screen Call Alerts**) to enable it.
4. Set Battery Optimization to **Unrestricted / Don't Optimize**.

### Step 3: Optional Self-Hosted Server Setup

#### ntfy (Docker Compose + ACLs)
```yaml
version: '3.8'
services:
  ntfy:
    image: binwiederhier/ntfy
    container_name: ntfy
    command: ["serve"]
    volumes:
      - ./ntfy:/var/lib/ntfy
    environment:
      NTFY_BASE_URL: https://ntfy.example.com
      NTFY_CACHE_FILE: /var/lib/ntfy/cache.db
      NTFY_AUTH_FILE: /var/lib/ntfy/auth.db
      NTFY_AUTH_DEFAULT_ACCESS: deny-all
    ports:
      - "8080:80"
    restart: unless-stopped
```
```bash
ntfy user add publisher
ntfy access publisher "otp-*" write-only
ntfy token add publisher
```

#### Gotify (Docker Compose)
```yaml
version: '3.8'
services:
  gotify:
    image: gotify/server:latest
    container_name: gotify
    restart: unless-stopped
    volumes:
      - ./gotify_data:/app/data
    ports:
      - "8081:80"
```
In Gotify Web UI → **Apps** → **Create Application** `ZopHop` → copy the generated `X-Gotify-Key` into ZopHop's Vault (`GOTIFY_AUTH`).

#### Self-Hosted STUN/TURN, WSS Signaling, ZopHop Server & Wake Stack (`deploy/`)
For off-LAN P2P audio/video calls, CGNAT signaling, encrypted >1.5 MiB fallback file transfers, and encrypted **Cloud & Chat Backups** (Server Token + S3/MinIO), ZopHop ships a ready-to-run Docker Compose stack in [deploy/README.md](deploy/README.md) pulling the unified multi-arch GHCR image (`ghcr.io/aman400/zophop:latest`, powering both `zophop-server` and `wss-relay`) alongside `coturn`, `minio` (default S3-compatible object store), `ntfy`, `caddy` for automatic Let's Encrypt certificates, and a `cert-sync` cron sidecar:

```bash
cd deploy
cp .env.example .env
cp turnserver.conf.example turnserver.conf
# Edit TURN_DOMAIN, NTFY_DOMAIN, ZOPHOP_DOMAIN, RELAY_AUTH_TOKEN,
# BACKUP_MASTER_KEY, S3_* (or use bundled MinIO), and optional SMTP_* in .env
docker compose pull
docker compose up -d
```

1. **Configure Vault Credentials**: Open **Vault → Add Credential → ZopHop Server (`BLOB_AUTH`)** and enter your `https://server.yourdomain.com` URL and per-user token from `/admin` (or `/account`). Both Android and Desktop (`DesktopBlobTransferClient`) use this credential for >1.5 MiB offline transfers and backups.
2. **Configure Cloud & Chat Backup (Android & Desktop)**: Open **Settings → Backup & Data Management → Cloud & Chat Backup**, select your saved **ZopHop Server** credential, connect & unlock using **Easy Restore** or **Zero-Knowledge (Passphrase + Recovery Key)**, and pick **Off / Daily / Weekly** incremental backups.
3. **Configure Calls & Signaling**: Set STUN/TURN/WSS in **Settings → P2P Voice Calls (STUN/TURN & Wake)** and **WSS Signaling Relay**.

---

## 11. Indian Banking & OTP Filter Presets

| Bank / Service | Sender Pattern | Extraction Regex | Template Payload |
| :--- | :--- | :--- | :--- |
| **HDFC Bank** | `.*HDFCBK.*` | `\b\d{6}\b` | `[${sender}] OTP: ${code}` |
| **ICICI Bank** | `.*ICICIB.*` | `\b\d{6}\b` | `[${sender}] OTP: ${code}` |
| **SBI** | `.*SBINBK.*` | `\b\d{6}\b` | `[${sender}] OTP: ${code}` |
| **Axis Bank** | `.*AXISBK.*` | `\b\d{6}\b` | `[${sender}] OTP: ${code}` |
| **Google 2FA** | `Google` | `G-(\d{6})` | `[Google] Code: ${code}` |

---

## 12. Testing with ADB Emulator

Simulate incoming SMS messages on an Android Emulator:
```bash
adb emu sms send VM-HDFCBK "Your OTP for transaction of Rs 500 is 482910."
adb emu sms send Google "G-884920 is your Google verification code."
```

Inspect plugin discovery logs:
```bash
adb logcat -s ExternalPluginRegistry:W ExternalPluginExecutor:W
```

---

## 13. Troubleshooting & OEM Battery Settings

### Android 14–16 Incoming Calls Not Waking Lockscreen
- On Android 14–16 devices, the OS can deny `USE_FULL_SCREEN_INTENT` by default for non-Play-Store or sideloaded builds. When that happens, incoming calls ring in the notification shade without opening the full-screen call UI. Tap **Enable Full-Screen Calls** on the Chats banner (or open **Settings → App Permissions → Full-Screen Call Alerts**) so Android allows `fullScreenIntent` to launch `CallActivity` over the lockscreen.

### OEM Background & Battery Optimization Fixes
To prevent aggressive OEM task killers from delaying background receivers:
- **Xiaomi / POCO (MIUI & HyperOS)**: **Security App → Permissions → Autostart → Enable ZopHop**; **Settings → Apps → Manage Apps → ZopHop → Battery Saver → No Restrictions**; lock ZopHop in Recents.
- **Samsung (One UI)**: **Settings → Battery and Device Care → Background Usage Limits → Never Sleeping Apps → Add ZopHop**.
- **OnePlus / Oppo / Realme (OxygenOS & ColorOS)**: **Settings → Apps → ZopHop → Battery Usage → Allow Background Activity & Allow Auto Launch**.
- **Pixel / Stock Android**: **Settings → Apps → ZopHop → App battery usage → Unrestricted**.

---

## 14. Security, Privacy & Data Hardening

1. **Hardware-Backed Encryption**: Vault secrets use per-value AES-256-GCM encryption (`enc:v1:` / `enc:v2:` with purpose-scoped AAD binding and fail-closed `DecryptResult`) inside `MODE_PRIVATE` `SharedPreferences` and Room, backed by Android KeyStore / OS Keychain / iOS Keychain (with ephemeral random JVM test keys and zero static key seeds). Chat attachments are stored encrypted at rest via `ChatMediaStore` with 10-minute TTL purge of temporary `FileProvider` exports.
2. **Screen Protection (`FLAG_SECURE`)**: Release builds block screenshots and screen recordings across the app.
3. **Log Redaction**: `ExecutionLogFormatter` automatically redacts `Authorization`, `X-Gotify-Key`, `X-API-Key`, `Cookie`, and token/secret headers in execution logs.
4. **Zero Telemetry & Cloud Backup Opt-Out**: `android:allowBackup="false"` disables Google Drive auto-backup; no third-party analytics or ad SDKs are included.
5. **URL Credential & SSRF Guard**: `HttpActionExecutor` and `UrlSecurityValidator` reject URLs containing embedded `user:pass@` credentials and block metadata/loopback/rebinding targets; `ChatLinkPreview` enforces DNS-pinned & network-interceptor public-IP checks across page and thumbnail requests (including redirects).
6. **P2P Mesh, Large File & Queue Security**: `P2pTlsServer` and `P2pClient` enforce SPKI-pinned TLS 1.2/1.3, HMAC-SHA256 signatures, timestamp + nonce replay caches, mandatory AES-256-GCM E2EE (`isEncrypted = true`) for P2P chat topics and `/p2p/v1/pull` envelopes, client-side AES-256-GCM encryption + SHA-256 verification for chunked WebRTC/Blob transfers, HTTPS-enforced Blob Server URLs (`BlobUrlSecurity`), VPN-transport socket enforcement (`VPN_ONLY` / `requireVpn`), non-loopback production checks, endpoint URL sanitization, bounded HTTP payloads (`256 KB` control / `2 MB` message bodies with HTTP `413`), and far-future timestamp clamping.
7. **Reliable SMS Background Handoff**: `SmsReceiver` falls back to `WorkManager` retry scheduling if SMS workflow processing exceeds the 8-second `goAsync()` receiver budget.

---

## 15. Building Custom Plugins (Plugin SDK)

ZopHop distributes `com.github.aman400.zophop:plugin-api:v4.7.0` and `com.github.aman400.zophop:core-model:v4.7.0` publicly via JitPack (and as standalone `.aar` files on GitHub Releases) so anyone can create custom Trigger, Parser, Logic, or Action nodes as standalone Android APKs.

For full interactive documentation of all bridges (`INodePluginService.aidl`, `NodePluginModule`, `NodeExecutor`, `HttpCredentialAdapter`, `ExecutionContext`, `ExecutionLogFormatter`), models (`NodePluginManifest`, `ConfigFieldSpec`, `CredentialSpec`), caller verification, and a **complete step-by-step Slack Notification Plugin example**, open **[docs/plugins.html](docs/plugins.html)** ([Online HTML Docs](https://aman400.github.io/zophop/plugins.html)).
