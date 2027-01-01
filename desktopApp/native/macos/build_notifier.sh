#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SRC="$SCRIPT_DIR/ZopHopNotifier.swift"
OUT_DIR="${OUT_DIR:-$SCRIPT_DIR/build}"
APP_BUNDLE="$OUT_DIR/ZopHopNotifier.app"
MACOS_DIR="$APP_BUNDLE/Contents/MacOS"
BIN_PATH="$MACOS_DIR/ZopHopNotifier"
PLIST_PATH="$APP_BUNDLE/Contents/Info.plist"
BUNDLE_ID="${BUNDLE_ID:-dev.zophop.desktop.notifier}"
CODESIGN_IDENTITY="${CODESIGN_IDENTITY:--}"
INSTALL_LOCAL=0
UNIVERSAL="${UNIVERSAL:-0}"

for arg in "$@"; do
  case "$arg" in
    --install) INSTALL_LOCAL=1 ;;
    --universal) UNIVERSAL=1 ;;
    *)
      echo "Usage: $0 [--install] [--universal]" >&2
      exit 1
      ;;
  esac
done

if ! command -v swiftc >/dev/null 2>&1; then
  echo "Error: swiftc not found. Install Xcode Command Line Tools: xcode-select --install" >&2
  exit 1
fi

rm -rf "$APP_BUNDLE"
mkdir -p "$MACOS_DIR"

if [[ "$UNIVERSAL" == "1" ]]; then
  TMP_ARM="$OUT_DIR/ZopHopNotifier_arm64"
  TMP_X64="$OUT_DIR/ZopHopNotifier_x86_64"
  swiftc -O -target arm64-apple-macos11.0 "$SRC" -o "$TMP_ARM"
  swiftc -O -target x86_64-apple-macos11.0 "$SRC" -o "$TMP_X64"
  lipo -create -output "$BIN_PATH" "$TMP_ARM" "$TMP_X64"
  rm -f "$TMP_ARM" "$TMP_X64"
else
  swiftc -O "$SRC" -o "$BIN_PATH"
fi

chmod +x "$BIN_PATH"

cat > "$PLIST_PATH" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleExecutable</key>
  <string>ZopHopNotifier</string>
  <key>CFBundleIdentifier</key>
  <string>${BUNDLE_ID}</string>
  <key>CFBundleName</key>
  <string>ZopHop Notifier</string>
  <key>CFBundlePackageType</key>
  <string>APPL</string>
  <key>CFBundleShortVersionString</key>
  <string>1.0.0</string>
  <key>CFBundleVersion</key>
  <string>1</string>
  <key>LSUIElement</key>
  <true/>
</dict>
</plist>
EOF

SIGN_ARGS=(--force --sign "$CODESIGN_IDENTITY")
if [[ "$CODESIGN_IDENTITY" != "-" ]]; then
  SIGN_ARGS+=(--options runtime --timestamp)
fi
codesign "${SIGN_ARGS[@]}" "$APP_BUNDLE"

echo "Built and signed: $APP_BUNDLE"

if [[ "$INSTALL_LOCAL" == "1" ]]; then
  TARGET_DIR="$HOME/.zophop/bin"
  mkdir -p "$TARGET_DIR"
  rm -rf "$TARGET_DIR/ZopHopNotifier.app"
  cp -R "$APP_BUNDLE" "$TARGET_DIR/ZopHopNotifier.app"
  echo "Installed to: $TARGET_DIR/ZopHopNotifier.app"
fi
