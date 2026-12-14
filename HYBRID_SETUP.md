# WiFiLink Hybrid Online & LAN Parental Control Setup

WiFiLink supports **Hybrid Parental Control Mode**, combining ultra-fast direct **LAN mTLS** connections with **Internet WebRTC + Firebase** remote sessions when Parent and Child devices are on different Wi-Fi networks or mobile cellular networks.

---

## 1. Connection Modes (`Auto`, `LAN Only`, `Online WebRTC`)

Configure your preferred mode in **Remote → Hybrid Header Card** or **Connection Settings**:

| Mode | Behavior |
| :--- | :--- |
| **Auto (LAN → Online)** *(Recommended)* | Checks if the Child device is directly reachable on the local Wi-Fi/Hotspot subnet (`TCP/mTLS`). If reachable, connects directly over LAN; otherwise automatically connects over the internet via **WebRTC** (STUN/TURN) + **Firebase Signaling**. If LAN drops mid-session, triggers automatic online fallback. |
| **LAN Only (Same Wi-Fi)** | Connects strictly over the local network (`mTLS`). Never initiates internet WebRTC sessions. |
| **Online WebRTC (Internet)** | Bypasses LAN probing and connects directly over the internet using WebRTC (`VideoTrack` + `"control"` DataChannel), allowing remote view, touch/key input, and file management across any network. |

---

## 2. Device Roles & Explicit Pairing Security

- Set each device's role under **Account** or **Connection Settings**:
  - **Parent Controller (`PARENT`)**: Monitors child telemetry, sends remote lock/downtime/session commands, approves or revokes child devices, and opens remote screen/file sessions.
  - **Child Device (`CHILD`)**: Shares screen (with explicit Android MediaProjection consent and/or Accessibility Screen Mirror fallback), reports telemetry (battery, active app, daily screen time, network type), and executes approved commands.
- **Zero-Trust Security**:
  - Account email alone never grants device access.
  - Both devices must authenticate with Firebase Auth (`Google Sign-In`) under the same UID + verified mobile number, hold an approved pairing (`pairingApproved = true`, `revoked = false`), and exchange time-limited WebRTC session tokens (`expiresAtMs`, `sessionTokenHash`).
  - Parents can revoke any paired device immediately via **Revoke** on the device card.

---

## 3. Optional STUN / TURN Server Configuration (Carrier / Symmetric NAT)

Public Google STUN servers (`stun:stun.l.google.com:19302`, `stun:stun1.l.google.com:19302`) are enabled automatically for NAT traversal.  
If either device is behind a strict carrier-grade NAT (CGNAT) or corporate firewall where peer-to-peer UDP is blocked:

1. Deploy or obtain credentials for a **TURN server** (e.g. `coturn`).
2. Open **Remote → Connection Settings → Optional TURN Server & Realtime Database**.
3. Enter your **TURN Server URI** (e.g. `turn:turn.yourdomain.com:3478` or `turns:turn.yourdomain.com:5349`), **TURN Username**, and **TURN Credential**, then tap **Save STUN / TURN Config**.
4. Credentials are saved securely in local app DataStore preferences and are never hardcoded in source code.

---

## 4. Optional Firebase Realtime Database (`RTDB`) Presence

WiFiLink writes real-time presence, telemetry, and `onDisconnect()` offline hooks to Firebase Realtime Database when enabled:

- If your `google-services.json` includes `firebase_url`, RTDB connects automatically.
- Otherwise, paste your Firebase Realtime Database URL (`https://<your-project>-default-rtdb.firebaseio.com`) into **Optional Firebase RTDB URL** in **Connection Settings** and tap **Save RTDB Presence URL**.
- Ensure RTDB security rules restrict `/presence/{uid}` and `/commands/{uid}` to `auth != null && auth.uid == $uid`.

---

## 5. Firebase Cloud Messaging (FCM) Push Wake & Alerts

WiFiLink registers each device's FCM registration token in Firestore (`/users/{uid}/devices/{deviceId}.fcmToken`) and handles high-priority data payloads in `WiFiLinkMessagingService`.  
To trigger push wakes or background command notifications when a Child app is dozing, deploy a Cloud Function on `/users/{uid}/commands/{cmdId}` creation that sends a data-only FCM message (`type`, `action`, `commandId`, `senderDeviceId`, `title`, `body`) to the target device's `fcmToken` via the Firebase Admin SDK.
