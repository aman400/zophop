# ZopHop Signed Release & JitPack SDK Guide

<!-- APP_VERSION = "3.15.0" -->

This guide details how to generate signed Release APKs and Plugin SDK AARs locally, and how automated GitHub Release + JitPack + Desktop installer distribution works via [`.github/workflows/release.yml`](.github/workflows/release.yml), [`.github/workflows/desktop-release.yml`](.github/workflows/desktop-release.yml), and [`jitpack.yml`](jitpack.yml).

---

## 1. Local Signed Build Generation

### Step A: Generate a Keystore (One-Time Setup)
Generate a 2048-bit RSA keystore file using Java `keytool`:

```bash
keytool -genkey -v -keystore release.keystore \
  -alias zophop_key \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

### Step B: Build Release APKs & Plugin SDK AARs
Pass keystore parameters as environment variables when invoking Gradle:

```bash
KEYSTORE_FILE=release.keystore \
KEYSTORE_PASSWORD=your_password \
KEY_ALIAS=zophop_key \
KEY_PASSWORD=your_password \
./gradlew assembleRelease :core:plugin-api:assembleRelease :core:model:assembleRelease
```

The signed release binaries and AAR libraries are generated at:

```text
app/build/outputs/apk/release/ZopHop-arm64-v8a-v3.15.0.apk
app/build/outputs/apk/release/ZopHop-armeabi-v7a-v3.15.0.apk
app/build/outputs/apk/release/ZopHop-x86_64-v3.15.0.apk
app/build/outputs/apk/release/ZopHop-x86-v3.15.0.apk
app/build/outputs/apk/release/ZopHop-v3.15.0.apk (Universal - all ABIs)
external/telegram/build/outputs/apk/release/ZopHop-Telegram-Plugin-v3.15.0.apk
external/smtp/build/outputs/apk/release/ZopHop-SMTP-Plugin-v3.15.0.apk
core/plugin-api/build/outputs/aar/zophop-plugin-api-v3.15.0.aar
core/model/build/outputs/aar/zophop-core-model-v3.15.0.aar
```

---

## 2. Automated GitHub Release & JitPack Distribution

The repository includes a pre-configured release workflow in `.github/workflows/release.yml` triggered on `v*` tag pushes or manual `workflow_dispatch`.

### Step A: Configure Required Signing Secrets
GitHub Actions requires your production keystore secrets to sign `ZopHop-v3.15.0.apk`, `ZopHop-Telegram-Plugin-v3.15.0.apk`, and `ZopHop-SMTP-Plugin-v3.15.0.apk` (the workflow refuses to publish an unsigned release if required secrets are missing). Encode `release.keystore` to Base64:

```bash
base64 -i release.keystore -o keystore_base64.txt
```

Then in your GitHub Repository, navigate to **Settings → Secrets and variables → Actions** and add:
- `KEYSTORE_BASE64`: Contents of `keystore_base64.txt`
- `KEYSTORE_PASSWORD`: Keystore password
- `KEY_ALIAS`: Keystore alias (e.g., `zophop_key`)
- `KEY_PASSWORD`: Key password (optional; defaults to `KEYSTORE_PASSWORD` if omitted)

*(No extra tokens are required for GitHub Releases — the workflow uses the built-in `GITHUB_TOKEN` with `contents: write` permission.)*

### Step B: Synchronize Docs & Publish a Release Tag
Before tagging, run `./gradlew syncVersion` if you bumped `ZOPHOP_VERSION` in `gradle.properties`, then tag and push:

```bash
VERSION=$(grep -E '^ZOPHOP_VERSION=' gradle.properties | head -n 1 | cut -d'=' -f2- | tr -d '[:space:]')
VERSION="${VERSION:-1.0.0}"

git tag -a "v$VERSION" -m "ZopHop v$VERSION Release"
git push origin "v$VERSION"
```

GitHub Actions will automatically:
1. Validate required signing secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`).
2. Run static checks and the full unit/integration test suite (`./gradlew ktlintCheck detekt test --stacktrace`).
3. Build and sign the main app ABI split APKs (`ZopHop-<abi>-v3.15.0.apk`), universal APK (`ZopHop-v3.15.0.apk`), and external plugin APKs (`ZopHop-Telegram-Plugin-v3.15.0.apk`, `ZopHop-SMTP-Plugin-v3.15.0.apk`).
4. Build release AAR libraries (`zophop-plugin-api-v3.15.0.aar` and `zophop-core-model-v3.15.0.aar`).
5. Create a GitHub Release and attach all `.apk` and `.aar` assets.
6. Run [`.github/workflows/desktop-release.yml`](.github/workflows/desktop-release.yml) to build unsigned open-source desktop installers (`.dmg`, `.msi`, `.deb`) + `SHA256SUMS-desktop.txt` and attach them to the same GitHub Release (no desktop signing secrets required).
7. Run [`.github/workflows/wss-relay-release.yml`](.github/workflows/wss-relay-release.yml) and [`.github/workflows/blob-server-release.yml`](.github/workflows/blob-server-release.yml) to test and publish the multi-arch `ghcr.io/aman400/wss-relay` and `ghcr.io/aman400/blob-server` container images (`:latest` and version tags) to GitHub Packages (GHCR).

Once the release tag is pushed, **JitPack** (`jitpack.yml`) builds and serves `com.github.aman400.zophop:plugin-api` and `com.github.aman400.zophop:core-model` publicly without authentication.

---

## 3. Public SDK Consumption via JitPack

External plugin developers can consume the SDK publicly without any token via **JitPack** (see [docs/plugins.html](docs/plugins.html) or the [Online Plugin SDK Docs](https://aman400.github.io/zophop/plugins.html)):

```kotlin
// settings.gradle.kts
maven { url = uri("https://jitpack.io") }

// app/build.gradle.kts
dependencies {
    implementation("com.github.aman400.zophop:plugin-api:v3.15.0")
}
```

To test the exact JitPack publication locally in `~/.m2`:

```bash
./gradlew -Pjitpack=true \
  :core:model:publishReleasePublicationToMavenLocal \
  :core:plugin-api:publishReleasePublicationToMavenLocal \
  --stacktrace
```

---

## 4. Multi-Arch GHCR Container Images (`wss-relay` & `blob-server`)

Every `v*` tag push (or manual `workflow_dispatch`) also publishes `linux/amd64` and `linux/arm64` Docker images to GitHub Packages:
- `ghcr.io/aman400/wss-relay:latest` (and `vX.Y.Z`) — WebSocket signaling relay for off-LAN / CGNAT P2P calls & chats.
- `ghcr.io/aman400/blob-server:latest` (and `vX.Y.Z`) — Resumable encrypted blob server for >1.5 MiB hybrid file transfers.

Deploy or upgrade the full self-hosted VPS stack using [`deploy/turn-relay/docker-compose.yml`](deploy/turn-relay/docker-compose.yml):

```bash
cd deploy/turn-relay
docker compose pull && docker compose up -d
```

---

## 5. Desktop Open-Source Installers (`.dmg`, `.msi`, `.deb`)

ZopHop Desktop installers are distributed **free and open source via GitHub Releases**—no paid Apple Developer or Windows code-signing secrets are required.

### Automated GitHub Releases
[`.github/workflows/desktop-release.yml`](.github/workflows/desktop-release.yml) runs automatically on every `v*` tag push (or manual `workflow_dispatch`) with **zero repository secrets needed**:

| Asset | Runner / Arch | Notes |
| :--- | :--- | :--- |
| `ZopHop-<version>.dmg` | `macos-latest` (`arm64`) | Apple Silicon installer (unsigned / ad-hoc) |
| `ZopHop-<version>.msi` | `windows-latest` (`x64`) | Windows installer built with WiX v3 (unsigned) |
| `zophop_<version>_amd64.deb` | `ubuntu-latest` (`x64`) | Debian/Ubuntu package |
| `SHA256SUMS-desktop.txt` | `ubuntu-latest` | SHA-256 checksums for all desktop installers |

### Verifying Downloads (SHA-256)
Users should verify installers downloaded from GitHub Releases against `SHA256SUMS-desktop.txt`:

**macOS / Linux:**
```bash
shasum -a 256 ZopHop-*.dmg          # macOS
sha256sum zophop_*.deb              # Linux
```

**Windows (PowerShell):**
```powershell
Get-FileHash ZopHop-*.msi -Algorithm SHA256
```

Compare the output hash with the matching line in `SHA256SUMS-desktop.txt`.

### First-Launch Instructions (Unsigned Builds)
Because these builds are not signed with paid commercial certificates, macOS and Windows show a one-time warning on first launch:

- **macOS (`.dmg`)**:
  1. Open the `.dmg` and drag **ZopHop** into **Applications**.
  2. Clear the download quarantine flag once in Terminal:
     ```bash
     xattr -cr /Applications/ZopHop.app
     ```
     *(Alternatively: try opening ZopHop once, then go to **System Settings → Privacy & Security → Open Anyway**.)*
  3. Allow Camera, Microphone, and Local Network permissions when prompted for calls and device pairing.
- **Windows (`.msi`)**:
  1. Run the `.msi` installer.
  2. When SmartScreen displays **"Windows protected your PC"**, click **More info → Run anyway**.
- **Linux (`.deb`)**:
  ```bash
  sudo apt install ./zophop_*.deb
  ```
  *(No signing warnings on Linux.)*

### Building Desktop Installers Locally
```bash
# macOS
./gradlew :desktopApp:packageDmg

# Windows (requires WiX Toolset v3)
.\gradlew.bat :desktopApp:packageMsi

# Linux
./gradlew :desktopApp:packageDeb
```

Outputs are generated under `desktopApp/build/compose/binaries/main/{dmg,msi,deb}/`.

### Notes
- **Desktop Notifications**: Local notifications, chimes, ringtones, Dock/taskbar badges, and close-to-tray background mode all work without any paid account or code signing.
- **Intel Macs (`x86_64`)**: [`.github/workflows/desktop-release.yml`](.github/workflows/desktop-release.yml) currently targets Apple Silicon (`arm64`) on `macos-latest` because `webrtcNativeClassifier` matches the build host architecture.


