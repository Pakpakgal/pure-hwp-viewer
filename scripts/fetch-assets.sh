#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RHWP_DIR="$ROOT_DIR/app/src/main/assets/www/rhwp"
FONTS_DIR="$ROOT_DIR/app/src/main/assets/www/fonts"

mkdir -p "$RHWP_DIR" "$FONTS_DIR"

echo "==> Fetching @rhwp/core (latest) from npm registry..."
TARBALL_URL="$(curl -fsSL https://registry.npmjs.org/@rhwp/core/latest | python3 -c 'import sys, json; print(json.load(sys.stdin)["dist"]["tarball"])')"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

curl -fsSL "$TARBALL_URL" | tar -xz -C "$TMP_DIR"
cp "$TMP_DIR/package/rhwp.js" "$RHWP_DIR/rhwp.js"
cp "$TMP_DIR/package/rhwp_bg.wasm" "$RHWP_DIR/rhwp_bg.wasm"
cp "$TMP_DIR/package/LICENSE" "$RHWP_DIR/LICENSE"
echo "    Copied rhwp.js and rhwp_bg.wasm"

echo "==> Fetching OFL Korean fallback fonts..."
download_font() {
  local name="$1"
  local url="$2"
  if [ ! -f "$FONTS_DIR/$name" ]; then
    echo "    Downloading $name..."
    curl -fsSL "$url" -o "$FONTS_DIR/$name"
  else
    echo "    Already exists: $name"
  fi
}

download_font "NanumGothic-Regular.ttf" "https://raw.githubusercontent.com/google/fonts/main/ofl/nanumgothic/NanumGothic-Regular.ttf"
download_font "NanumGothic-Bold.ttf" "https://raw.githubusercontent.com/google/fonts/main/ofl/nanumgothic/NanumGothic-Bold.ttf"
download_font "NanumMyeongjo-Regular.ttf" "https://raw.githubusercontent.com/google/fonts/main/ofl/nanummyeongjo/NanumMyeongjo-Regular.ttf"
download_font "NanumMyeongjo-Bold.ttf" "https://raw.githubusercontent.com/google/fonts/main/ofl/nanummyeongjo/NanumMyeongjo-Bold.ttf"
download_font "NanumGothicCoding-Regular.ttf" "https://raw.githubusercontent.com/google/fonts/main/ofl/nanumgothiccoding/NanumGothicCoding-Regular.ttf"

echo "==> Done! Assets ready in app/src/main/assets/www/"
