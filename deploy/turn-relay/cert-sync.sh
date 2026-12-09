#!/bin/sh
set -eu

if [ -f /etc/cert-sync.env ]; then
  . /etc/cert-sync.env
fi

DOMAIN="${TURN_DOMAIN:-}"
COTURN_CONTAINER="${COTURN_CONTAINER:-coturn}"
CERT_OUT_DIR="${CERT_OUT_DIR:-/turn-certs}"
RESTART_ON_CHANGE="${1:-}"

CRT=""
KEY=""

if [ -n "$DOMAIN" ]; then
  for dir in /caddy_data/caddy/certificates/*/"$DOMAIN"; do
    if [ -s "$dir/$DOMAIN.crt" ] && [ -s "$dir/$DOMAIN.key" ]; then
      CRT="$dir/$DOMAIN.crt"
      KEY="$dir/$DOMAIN.key"
      break
    fi
  done
fi

if [ -z "$CRT" ] || [ -z "$KEY" ]; then
  # Fallback scan across all Caddy certificate directories (handles auto-detect or alternate CA folder depths)
  for crt_file in $(find /caddy_data/caddy/certificates -type f -name "*.crt" 2>/dev/null || true); do
    base="${crt_file%.crt}"
    if [ -s "${base}.key" ]; then
      if [ -n "$DOMAIN" ] && [ "$(basename "$base")" != "$DOMAIN" ]; then
        continue
      fi
      DOMAIN="$(basename "$base")"
      CRT="$crt_file"
      KEY="${base}.key"
      break
    fi
  done
fi

if [ -z "$CRT" ] || [ -z "$KEY" ]; then
  exit 1
fi

if [ ! -s "$CERT_OUT_DIR/fullchain.pem" ] || [ ! -s "$CERT_OUT_DIR/privkey.pem" ] || \
   ! cmp -s "$CRT" "$CERT_OUT_DIR/fullchain.pem" || ! cmp -s "$KEY" "$CERT_OUT_DIR/privkey.pem"; then
  cp "$CRT" "$CERT_OUT_DIR/fullchain.pem.tmp"
  cp "$KEY" "$CERT_OUT_DIR/privkey.pem.tmp"
  chmod 0644 "$CERT_OUT_DIR/fullchain.pem.tmp" "$CERT_OUT_DIR/privkey.pem.tmp"
  mv "$CERT_OUT_DIR/fullchain.pem.tmp" "$CERT_OUT_DIR/fullchain.pem"
  mv "$CERT_OUT_DIR/privkey.pem.tmp" "$CERT_OUT_DIR/privkey.pem"
  echo "[cert-sync] Synced TLS certificates for $DOMAIN into $CERT_OUT_DIR"

  if [ "$RESTART_ON_CHANGE" = "--restart" ]; then
    echo "[cert-sync] Restarting container $COTURN_CONTAINER via docker.sock..."
    if docker restart "$COTURN_CONTAINER" >/dev/null; then
      echo "[cert-sync] Restarted $COTURN_CONTAINER successfully"
    else
      echo "[cert-sync] Failed to restart $COTURN_CONTAINER via docker.sock" >&2
      exit 1
    fi
  fi
fi
