#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DESKTOP_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
APPDIR="$DESKTOP_DIR/build/WiFiLinkDesktop.AppDir"
DIST_DIR="$DESKTOP_DIR/dist"

rm -rf "$APPDIR"
mkdir -p "$APPDIR/usr/lib/wifilink-desktop/wifilink_desktop"
mkdir -p "$APPDIR/usr/share/icons/hicolor/scalable/apps"
mkdir -p "$DIST_DIR"

cp "$DESKTOP_DIR/wifilink_desktop/"*.py "$APPDIR/usr/lib/wifilink-desktop/wifilink_desktop/"
cp "$SCRIPT_DIR/AppRun" "$APPDIR/AppRun"
chmod 0755 "$APPDIR/AppRun"
cp "$SCRIPT_DIR/assets/wifilink-desktop.desktop" "$APPDIR/wifilink-desktop.desktop"
cp "$SCRIPT_DIR/assets/wifilink-desktop.svg" "$APPDIR/wifilink-desktop.svg"
cp "$SCRIPT_DIR/assets/wifilink-desktop.svg" "$APPDIR/usr/share/icons/hicolor/scalable/apps/"

if command -v appimagetool >/dev/null 2>&1; then
    ARCH=x86_64 appimagetool "$APPDIR" "$DIST_DIR/WiFiLink-Desktop-2.0.0-x86_64.AppImage"
    echo "Built AppImage at $DIST_DIR/WiFiLink-Desktop-2.0.0-x86_64.AppImage"
else
    echo "AppDir prepared at $APPDIR. Install appimagetool on a desktop Linux machine to bundle .AppImage."
fi
