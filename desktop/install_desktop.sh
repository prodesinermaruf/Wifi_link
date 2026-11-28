#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VENV_DIR="$HOME/.wifilink/venv"

echo "Installing WiFiLink Desktop Companion into $VENV_DIR..."
python3 -m venv "$VENV_DIR"
"$VENV_DIR/bin/pip" install --upgrade pip
"$VENV_DIR/bin/pip" install -e "$SCRIPT_DIR"

mkdir -p "$HOME/.local/bin"
ln -sf "$VENV_DIR/bin/wifilink-desktop" "$HOME/.local/bin/wifilink-desktop"

echo "WiFiLink Desktop installed! Run: $VENV_DIR/bin/wifilink-desktop"
