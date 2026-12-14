#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DESKTOP_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
PKG_NAME="wifilink-desktop"
VERSION="2.0.0"
ARCH="amd64"
BUILD_ROOT="$DESKTOP_DIR/build/deb_stage"
DIST_DIR="$DESKTOP_DIR/dist"

rm -rf "$BUILD_ROOT"
mkdir -p "$BUILD_ROOT/DEBIAN"
mkdir -p "$BUILD_ROOT/usr/bin"
mkdir -p "$BUILD_ROOT/usr/lib/wifilink-desktop/wifilink_desktop"
mkdir -p "$BUILD_ROOT/usr/share/applications"
mkdir -p "$BUILD_ROOT/usr/share/icons/hicolor/scalable/apps"
mkdir -p "$BUILD_ROOT/usr/lib/systemd/user"
mkdir -p "$DIST_DIR"

cp "$DESKTOP_DIR/wifilink_desktop/"*.py "$BUILD_ROOT/usr/lib/wifilink-desktop/wifilink_desktop/"
cp "$SCRIPT_DIR/assets/wifilink-desktop.desktop" "$BUILD_ROOT/usr/share/applications/"
cp "$SCRIPT_DIR/assets/wifilink-desktop.svg" "$BUILD_ROOT/usr/share/icons/hicolor/scalable/apps/"
cp "$SCRIPT_DIR/assets/wifilink-desktop.service" "$BUILD_ROOT/usr/lib/systemd/user/"

cat > "$BUILD_ROOT/usr/bin/wifilink-desktop" <<'EOF'
#!/usr/bin/env bash
export PYTHONPATH="/usr/lib/wifilink-desktop${PYTHONPATH:+:$PYTHONPATH}"
exec python3 -m wifilink_desktop.app "$@"
EOF
chmod 0755 "$BUILD_ROOT/usr/bin/wifilink-desktop"

cat > "$BUILD_ROOT/DEBIAN/control" <<EOF
Package: $PKG_NAME
Version: $VERSION
Section: net
Priority: optional
Architecture: $ARCH
Maintainer: WiFiLink Project <support@wifilink.local>
Depends: python3 (>= 3.10), python3-cryptography | python3-pip, libxtst6, libx11-6, pipewire, xdg-desktop-portal, wmctrl, xdotool
Recommends: ffmpeg, gstreamer1.0-plugins-base, gstreamer1.0-plugins-ugly, python3-tk, python3-zeroconf
Description: WiFiLink Desktop Linux Remote Control Companion
 Permission-based Linux desktop screen sharing (PipeWire/Wayland & X11),
 remote mouse/keyboard control, window management, and home directory
 file manager companion for the WiFiLink Android app.
EOF

cat > "$BUILD_ROOT/DEBIAN/postinst" <<'EOF'
#!/usr/bin/env bash
set -e
if command -v update-desktop-database >/dev/null 2>&1; then
    update-desktop-database /usr/share/applications || true
fi
if command -v gtk-update-icon-cache >/dev/null 2>&1; then
    gtk-update-icon-cache -f -t /usr/share/icons/hicolor || true
fi
EOF
chmod 0755 "$BUILD_ROOT/DEBIAN/postinst"

OUT_DEB="$DIST_DIR/${PKG_NAME}_${VERSION}_${ARCH}.deb"
dpkg-deb --build --root-owner-group "$BUILD_ROOT" "$OUT_DEB"
echo "Built $OUT_DEB"
