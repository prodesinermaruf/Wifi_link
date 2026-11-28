# WiFiLink — Internet Speed Dashboard & LAN Remote Control

WiFiLink launches directly into a real-time **Internet Speed Monitor** (measuring actual HTTP Download, Upload, Ping, and Jitter plus live Network Diagnostics) with zero pairing, QR scanning, or LAN connection required at startup.

## Two-Level Local Account Access

- **Logged-Out / Guest**: Immediate access to the Internet Speed Monitor, Network Information, and local account login/registration.
- **Normal Account (Local-Only)**: Adds saved local Speed History alongside Download/Upload/Ping/Jitter testing and Network Information. Remote Control functionality is completely hidden.
- **Advanced Account (Activation-Gated)**: Requires validating the Advanced registration activation code before creating an Advanced Account, unlocking the Remote Control Dashboard (Add/Pair Device, QR Scanner, Screen Mirroring, Remote Touch, Virtual Keyboard, Mouse Control, Trusted Devices, Connection History, and Advanced Settings). Accounts use PBKDF2-HMAC-SHA256 salted password hashes in Room (`wifilink.db`) and Android Keystore AES-256-GCM sealed sessions.

## LAN Remote Control Architecture (Advanced Accounts)

WiFiLink connects two devices on the same local Wi-Fi or Ethernet network directly—without cloud servers, subscriptions, or internet dependency—supporting **Mobile ↔ Mobile**, **Samsung DeX ↔ Mobile**, and **Mobile ↔ Desktop**.

- **Local Discovery**: mDNS (`_wifilink._tcp.`) via Android `NsdManager` and Desktop `zeroconf`.
- **Authenticated Encryption**: Mutually authenticated **TLS 1.3** using ECDSA P-256 device identities, SHA-256 certificate fingerprint pinning, and explicit first-time QR/PIN approval.
- **Configurable Trust Expiration**: `1 Hour`, `24 Hours`, `7 Days`, or `Until Revoked`, stored locally in Room (`wifilink.db`) on Android and `~/.wifilink/trusted_peers.json` on Desktop.
- **Hardware Video Pipeline**: Android `MediaProjection` + `MediaCodec` H.264/AVC (`Surface` input/output) with portrait/landscape dynamic resize and adaptive bitrate control.
- **Reliability**: Exponential backoff reconnection (`1s → 2s → 4s → 8s → 16s → 30s`), single-flight duplicate-connection guard, 1.5s/5s heartbeat sleep detection, and `HostForegroundService` (`mediaProjection`).

## Building & Installing Android APK

1. Open the project in Android Studio or build via Gradle:
   ```bash
   gradle :app:assembleDebug
   ```
2. Install on two Android phones/tablets or a Samsung DeX device on the same Wi-Fi network.
3. Run the automated JVM & Robolectric test suite:
   ```bash
   gradle :app:testDebugUnitTest
   ```

## Installing the Desktop Companion (Windows / macOS / Linux)

1. Ensure Python 3.10+ is installed.
2. **macOS / Linux**:
   ```bash
   chmod +x desktop/install_desktop.sh
   ./desktop/install_desktop.sh
   wifilink-desktop
   ```
3. **Windows (PowerShell)**:
   ```powershell
   .\desktop\install_desktop.ps1
   ```

## Operating-System Limitations & Permissions

- **Android Screen Capture (`MediaProjection`)**: Requires explicit OS consent dialog per capture session and displays a persistent foreground notification with **Emergency Stop**. Android 14+ automatically terminates active capture when the Host locks the screen or taps the system status-bar chip; WiFiLink detects `onStop()` and prompts for fresh consent rather than claiming an active stream.
- **Android Remote Control (`AccessibilityService`)**: Requires explicit user opt-in in *Settings → Accessibility → WiFiLink Remote Control*. Protected system dialogs (permission popups, lock screens, `FLAG_SECURE` windows) block synthetic gesture injection and screen capture by Android OS policy.
- **macOS Desktop**: Grant **Screen Recording** and **Accessibility** permissions to your terminal/Python runtime in *System Settings → Privacy & Security*.
- **Linux Desktop**: Full screen capture and `pynput` input injection work natively on X11; Wayland restricts global synthetic pointer/keyboard injection outside XWayland.
- **LAN Firewall**: Allow TCP port `49152` (or the dynamically bound port advertised via mDNS) and UDP port `5353` (mDNS) on local private Wi-Fi networks.
