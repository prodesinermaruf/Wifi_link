# WiFiLink Desktop — Installation Guide

## Supported Distributions
- Ubuntu 22.04+ / Debian 12+ / Linux Mint 21+ (`.deb`)
- Fedora 39+ / RHEL-compatible (`.rpm`)
- Portable Linux desktops (`AppDir` / `.AppImage`)

## Installing on Ubuntu, Debian, or Linux Mint (`.deb`)
1. Build or locate `desktop/dist/wifilink-desktop_2.0.0_amd64.deb`:
   ```bash
   bash desktop/packaging/build_deb.sh
   sudo apt install ./desktop/dist/wifilink-desktop_2.0.0_amd64.deb
   ```
2. Optional full UI & fast capture extras (if not already installed):
   ```bash
   python3 -m pip install --user PySide6 PyAV mss qrcode zeroconf
   ```
   If `PySide6` is not installed, `wifilink-desktop` automatically falls back to its built-in Tkinter control window (or `--headless-host` on servers without a display).
3. Launch **WiFiLink Desktop** from your application menu or run `wifilink-desktop`.

## Installing on Fedora (`.rpm`)
1. Build the RPM on a Fedora host with `rpmbuild` installed:
   ```bash
   bash desktop/packaging/build_rpm.sh
   sudo dnf install ./desktop/dist/wifilink-desktop-*.rpm
   ```

## Portable AppImage
1. Stage the AppDir or build `.AppImage` on a desktop host with `appimagetool`:
   ```bash
   bash desktop/packaging/build_appimage.sh
   chmod +x desktop/dist/WiFiLink-Desktop-2.0.0-x86_64.AppImage
   ./desktop/dist/WiFiLink-Desktop-2.0.0-x86_64.AppImage
   ```

## Display Backends (Wayland & X11)
- **Wayland**: Install `xdg-desktop-portal`, `pipewire`, `gstreamer1.0-plugins-ugly` (H.264), and `python3-gi`. Approve the OS ScreenCast / RemoteDesktop dialog on session start.
- **X11**: Uses `libXtst` for mouse/keyboard injection and `PyAV` (`av`) + `mss` or `ffmpeg` (`x11grab`) for real-time full-desktop streaming.

## Optional Background Host Service
```bash
mkdir -p ~/.config/systemd/user
cp desktop/packaging/assets/wifilink-desktop.service ~/.config/systemd/user/
systemctl --user enable --now wifilink-desktop.service
```

## Uninstalling
Run `bash desktop/packaging/uninstall_linux.sh`.
