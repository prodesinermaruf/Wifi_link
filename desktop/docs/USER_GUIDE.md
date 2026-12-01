# WiFiLink Desktop & Android — User Guide

## 1. First-Time Setup & Explicit Permissions
On first launch of **WiFiLink Desktop**, the First-Time Setup Wizard asks you to explicitly opt in to:
- **Screen Sharing** (Wayland PipeWire via XDG Desktop Portal, or X11)
- **Mouse & Keyboard Control** (X11 XTest / Wayland RemoteDesktop portal)
- **Home Directory File Access** (confined inside your `$HOME` folder, honoring Linux permissions)
- **Application & Window Management**

Whenever an Android device connects, a prominent blue session indicator banner appears at the top of the WiFiLink Desktop window.

## 2. Pairing Your Android Phone & Linux Computer
- **Automatic Wi-Fi Discovery**: Ensure both devices are on the same Wi-Fi/LAN; WiFiLink discovers `_wifilink._tcp` automatically.
- **QR Code**: Click **Scan QR** in Android (`My Computers` / `Connection Settings`) and scan the QR code on WiFiLink Desktop.
- **Manual IP**: Enter your computer's LAN IP, port (`49152`), and the 6-digit PIN shown on the desktop.
- **Encrypted Remote Relay (Optional)**: Configure an authenticated TLS relay hostname and pairing token in **Connection Settings** when direct LAN is unavailable.

## 3. Android Workspace Sections
1. **Dashboard**: Overview of active device, quick actions, and live session status.
2. **My Computers**: Auto-discovered Linux desktops and saved trusted computers.
3. **Remote Desktop**: Fullscreen landscape/portrait viewer with monitor switching and FPS/quality controls.
4. **Mouse & Keyboard**: Trackpad with adjustable sensitivity, double-click, drag lock, scroll, `Ctrl`/`Alt`/`Shift`/`Super` modifiers, `Ctrl+C`/`Ctrl+V`/`Alt+Tab`, and text input.
5. **Remote File Manager**: Browse Home, Desktop, Documents, Downloads, Pictures, Videos, Music, Applications, create folders, search, copy/move/rename/delete, and cancel active transfers.
6. **System Information**: Live CPU, RAM, Disk, Battery, OS/Kernel, Wi-Fi/IP, and connected displays.
7. **Application Manager**: Switch/minimize/maximize/close open windows (with confirmation), inspect active processes, and launch `.desktop` apps.
8. **Permissions & Security**: Live session banner, per-capability toggles, trusted device revocation, and **Disconnect All Devices**.
9. **Connection Settings**: LAN discovery, FPS, cursor sensitivity, and optional encrypted relay settings.
