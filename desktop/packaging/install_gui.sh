#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DESKTOP_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

prompt_confirm() {
    local msg="$1"
    if command -v zenity >/dev/null 2>&1; then
        zenity --question --title="WiFiLink Desktop Installer" --text="$msg"
    elif command -v kdialog >/dev/null 2>&1; then
        kdialog --yesno "$msg" --title "WiFiLink Desktop Installer"
    else
        read -r -p "$msg [y/N] " ans
        [[ "$ans" =~ ^[Yy]$ ]]
    fi
}

if ! prompt_confirm "Install WiFiLink Desktop, desktop shortcut, and optional user service?"; then
    exit 0
fi

if command -v dpkg >/dev/null 2>&1 && ls "$DESKTOP_DIR/dist/"*.deb >/dev/null 2>&1; then
    PKG_DEB="$(ls "$DESKTOP_DIR/dist/"*.deb | head -n 1)"
    if command -v pkexec >/dev/null 2>&1; then
        pkexec apt-get install -y "$PKG_DEB" || pkexec dpkg -i "$PKG_DEB"
    else
        sudo apt-get install -y "$PKG_DEB" || sudo dpkg -i "$PKG_DEB"
    fi
elif command -v rpm >/dev/null 2>&1 && ls "$DESKTOP_DIR/dist/"*.rpm >/dev/null 2>&1; then
    PKG_RPM="$(ls "$DESKTOP_DIR/dist/"*.rpm | head -n 1)"
    sudo dnf install -y "$PKG_RPM" || sudo rpm -Uvh "$PKG_RPM"
else
    python3 -m pip install --user "$DESKTOP_DIR"
    mkdir -p "$HOME/.local/share/applications" "$HOME/.local/share/icons/hicolor/scalable/apps"
    cp "$SCRIPT_DIR/assets/wifilink-desktop.desktop" "$HOME/.local/share/applications/"
    cp "$SCRIPT_DIR/assets/wifilink-desktop.svg" "$HOME/.local/share/icons/hicolor/scalable/apps/"
fi

mkdir -p "$HOME/.config/systemd/user"
cp "$SCRIPT_DIR/assets/wifilink-desktop.service" "$HOME/.config/systemd/user/"
systemctl --user daemon-reload 2>/dev/null || true

echo "WiFiLink Desktop installed. Launch 'WiFiLink Desktop' from your application menu."
