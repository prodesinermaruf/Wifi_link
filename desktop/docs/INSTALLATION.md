# WiFiLink Desktop — Installation Guide

## Supported Distributions
- Ubuntu 22.04+ / Debian 12+ / Linux Mint 21+ (`.deb`)
- Fedora 39+ / RHEL-compatible (`.rpm`)
- Portable Linux desktops (`.AppImage` / `AppDir`)

## Installing on Ubuntu, Debian, or Linux Mint (`.deb`)
1. Download or build `desktop/dist/wifilink-desktop_2.0.0_amd64.deb`:
   ```bash
   sudo apt install ./desktop/dist/wifilink-desktop_2.0.0_amd64.deb
   ```
2. Launch **WiFiLink Desktop** from your application menu or run `wifilink-desktop`.

## Installing on Fedora (`.rpm`)
1. Build the RPM on a Fedora host using `bash desktop/packaging/build_rpm.sh`.
2. Install with:
   ```bash
   sudo dnf install ./desktop/dist/wifilink-desktop-*.rpm
   ```

## Portable AppImage
1. Package on a Linux desktop host with `appimagetool`:
   ```bash
   bash desktop/packaging/build_appimage.sh
   chmod +x desktop/dist/WiFiLink-Desktop-2.0.0-x86_64.AppImage
   ./desktop/dist/WiFiLink-Desktop-2.0.0-x86_64.AppImage
   ```

## Optional Background Host Service
```bash
mkdir -p ~/.config/systemd/user
cp desktop/packaging/assets/wifilink-desktop.service ~/.config/systemd/user/
systemctl --user enable --now wifilink-desktop.service
```

## Uninstalling
Run `bash desktop/packaging/uninstall_linux.sh`.
