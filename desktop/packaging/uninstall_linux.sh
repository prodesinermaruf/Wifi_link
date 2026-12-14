#!/usr/bin/env bash
set -euo pipefail

echo "Uninstalling WiFiLink Desktop..."
systemctl --user stop wifilink-desktop.service 2>/dev/null || true
systemctl --user disable wifilink-desktop.service 2>/dev/null || true

if command -v dpkg >/dev/null 2>&1 && dpkg -s wifilink-desktop >/dev/null 2>&1; then
    sudo apt-get remove -y wifilink-desktop || sudo dpkg -r wifilink-desktop
elif command -v rpm >/dev/null 2>&1 && rpm -q wifilink-desktop >/dev/null 2>&1; then
    sudo dnf remove -y wifilink-desktop || sudo rpm -e wifilink-desktop
fi

rm -f "$HOME/.local/share/applications/wifilink-desktop.desktop"
rm -f "$HOME/.config/systemd/user/wifilink-desktop.service"
rm -f "$HOME/Desktop/wifilink-desktop.desktop"
echo "WiFiLink Desktop removed. User config in ~/.wifilink preserved unless manually deleted."
