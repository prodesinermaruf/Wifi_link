# WiFiLink Desktop — Troubleshooting Guide

## Devices Not Discovered Over Wi-Fi
- Confirm both devices are on the same subnet (not guest Wi-Fi client isolation).
- Open firewall ports on Linux:
  - UFW (Ubuntu/Mint): `sudo ufw allow 49152/tcp && sudo ufw allow 5353/udp`
  - Firewalld (Fedora): `sudo firewall-cmd --add-port=49152/tcp --add-service=mdns --permanent && sudo firewall-cmd --reload`

## Black Screen or Capture Not Starting
- Check **Troubleshooting** in WiFiLink Desktop to see whether Wayland or X11 was detected.
- On Wayland (GNOME/KDE), make sure `xdg-desktop-portal` + `pipewire` are installed and approve the OS ScreenCast prompt.
- On X11, ensure `python3-mss` and `av` (`PyAV` / `ffmpeg`) are installed.

## Mouse or Keyboard Input Not Moving Linux Cursor
- Verify **Allow Mouse & Keyboard Control** is enabled under **Permissions & Security** on both Linux and Android.
- On X11, verify `libXtst` (`libxtst6` on Ubuntu/Debian or `libXtst` on Fedora) is installed.
- On Wayland, approve the **RemoteDesktop** portal authorization dialog when prompted by your desktop environment.

## File Access Denied
- Verify **Allow Authenticated Home Directory File Access** is enabled.
- WiFiLink Desktop intentionally confines file browsing within your Linux `$HOME` directory and respects standard Unix filesystem permissions.
