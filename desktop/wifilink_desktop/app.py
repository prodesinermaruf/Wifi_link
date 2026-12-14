from __future__ import annotations

import io
import os
import platform as py_platform
import secrets
import socket
import ssl
import sys
import threading
import time
from pathlib import Path
from typing import Dict, Optional

try:
    import av
except Exception:  # pragma: no cover
    av = None  # type: ignore[assignment]

try:
    import qrcode
except Exception:  # pragma: no cover
    qrcode = None  # type: ignore[assignment]

try:
    from zeroconf import ServiceBrowser, ServiceInfo, ServiceListener, Zeroconf
    HAS_ZEROCONF = True
except Exception:  # pragma: no cover
    HAS_ZEROCONF = False
    ServiceBrowser = object  # type: ignore[assignment,misc]
    ServiceInfo = object  # type: ignore[assignment,misc]
    ServiceListener = object  # type: ignore[assignment,misc]
    Zeroconf = None  # type: ignore[assignment]

try:
    from PySide6 import QtCore, QtGui, QtWidgets
    HAS_PYSIDE6 = True
except Exception:  # pragma: no cover
    HAS_PYSIDE6 = False
    QtCore = None  # type: ignore[assignment]
    QtGui = None  # type: ignore[assignment]
    QtWidgets = None  # type: ignore[assignment]

from wifilink_desktop.host_server import DesktopHostServer, SERVICE_TYPE, get_local_lan_ip
from wifilink_desktop.linux_capture import detect_session_type, enumerate_monitors
from wifilink_desktop.protocol import (
    DesktopIdentity,
    LocalTrustStore,
    PermissionPolicyStore,
    build_pairing_qr_uri,
    create_client_ssl_context,
    exponential_backoff_ms,
    load_or_create_identity,
    read_wire_packet,
    write_control_packet,
)
from wifilink_desktop.relay_client import EncryptedRelayTunnel, RelayConfig, RelayConfigStore

APP_STYLESHEET = """
QMainWindow, QDialog, QWidget {
    background-color: #111827;
    color: #F9FAFB;
    font-family: "Inter", "Cantarell", "Noto Sans", sans-serif;
    font-size: 13px;
}
QListWidget#SidebarNav {
    background-color: #151D2B;
    border-right: 1px solid #273244;
    padding: 8px;
}
QListWidget#SidebarNav::item {
    padding: 10px 12px;
    border-radius: 8px;
    color: #9CA3AF;
}
QListWidget#SidebarNav::item:selected {
    background-color: #182235;
    color: #F9FAFB;
    border: 1px solid #2563EB;
}
QFrame#Card {
    background-color: #182235;
    border: 1px solid #273244;
    border-radius: 10px;
}
QPushButton {
    background-color: #2563EB;
    color: #FFFFFF;
    border: none;
    border-radius: 8px;
    padding: 8px 14px;
    font-weight: 600;
}
QPushButton:hover { background-color: #3B82F6; }
QPushButton#SecondaryBtn {
    background-color: #1F2937;
    border: 1px solid #374151;
}
QPushButton#DangerBtn {
    background-color: #DC2626;
}
QLineEdit, QListWidget, QTextEdit {
    background-color: #151D2B;
    border: 1px solid #273244;
    border-radius: 8px;
    padding: 6px;
}
"""


if HAS_PYSIDE6:

    class LanBrowser(ServiceListener, QtCore.QObject):  # type: ignore[misc]
        peers_updated = QtCore.Signal(list)

        def __init__(self, local_peer_id: str) -> None:
            super().__init__()
            self.local_peer_id = local_peer_id
            self.peers: Dict[str, dict] = {}
            self.zc = None
            self.browser = None
            if HAS_ZEROCONF and Zeroconf is not None:
                try:
                    self.zc = Zeroconf()
                    self.browser = ServiceBrowser(self.zc, SERVICE_TYPE, self)
                except Exception:
                    self.zc = None

        def add_service(self, zc, type_: str, name: str) -> None:
            self._resolve(zc, type_, name)

        def update_service(self, zc, type_: str, name: str) -> None:
            self._resolve(zc, type_, name)

        def remove_service(self, zc, type_: str, name: str) -> None:
            self.peers = {k: v for k, v in self.peers.items() if v.get("serviceName") != name}
            self.peers_updated.emit(list(self.peers.values()))

        def _resolve(self, zc, type_: str, name: str) -> None:
            info = zc.get_service_info(type_, name)
            if not info or not info.addresses:
                return
            props = {
                (k.decode() if isinstance(k, bytes) else k): (v.decode() if isinstance(v, bytes) else str(v))
                for k, v in info.properties.items()
            }
            peer_id = props.get("id", name)
            if peer_id == self.local_peer_id:
                return
            host = socket.inet_ntoa(info.addresses[0])
            self.peers[peer_id] = {
                "peerId": peer_id,
                "serviceName": name,
                "deviceName": props.get("name", name),
                "platform": props.get("plat", "ANDROID_PHONE"),
                "fingerprint": props.get("fp", ""),
                "host": host,
                "port": info.port,
            }
            self.peers_updated.emit(list(self.peers.values()))

        def close(self) -> None:
            if self.zc is not None:
                try:
                    self.zc.close()
                except Exception:
                    pass


    class HostSignalsBridge(QtCore.QObject):  # type: ignore[misc]
        status_changed = QtCore.Signal(str)
        session_changed = QtCore.Signal(object)
        approval_requested = QtCore.Signal(dict, object)


    class FirstRunSetupWizard(QtWidgets.QDialog):  # type: ignore[misc]
        def __init__(self, policy_store: PermissionPolicyStore, parent=None) -> None:
            super().__init__(parent)
            self.policy_store = policy_store
            self.setWindowTitle("WiFiLink Desktop — First-Time Permission Setup")
            self.resize(480, 360)

            layout = QtWidgets.QVBoxLayout(self)
            title = QtWidgets.QLabel("Authorize Remote Desktop Capabilities")
            title.setStyleSheet("font-size: 16px; font-weight: bold;")
            layout.addWidget(title)

            desc = QtWidgets.QLabel(
                f"Display Session Detected: {detect_session_type().upper()}\n"
                "Choose which capabilities your paired Android devices are allowed to use. "
                "You can change or revoke any authorization at any time."
            )
            desc.setWordWrap(True)
            layout.addWidget(desc)

            self.cb_screen = QtWidgets.QCheckBox("Allow Full Desktop Screen Sharing (PipeWire / X11)")
            self.cb_screen.setChecked(True)
            self.cb_input = QtWidgets.QCheckBox("Allow Remote Mouse & Keyboard Control (XTest / Portal)")
            self.cb_input.setChecked(True)
            self.cb_files = QtWidgets.QCheckBox("Allow Authenticated File Access inside Home Folder")
            self.cb_files.setChecked(True)
            self.cb_apps = QtWidgets.QCheckBox("Allow Application & Window Management")
            self.cb_apps.setChecked(True)
            for cb in (self.cb_screen, self.cb_input, self.cb_files, self.cb_apps):
                layout.addWidget(cb)

            btn_row = QtWidgets.QHBoxLayout()
            skip_btn = QtWidgets.QPushButton("Keep Disabled")
            skip_btn.setObjectName("SecondaryBtn")
            skip_btn.clicked.connect(self._decline_all)
            save_btn = QtWidgets.QPushButton("Save & Start WiFiLink")
            save_btn.clicked.connect(self._accept_selected)
            btn_row.addWidget(skip_btn)
            btn_row.addWidget(save_btn)
            layout.addLayout(btn_row)

        def _decline_all(self) -> None:
            self.policy_store.apply_update(setup_completed=True)
            self.accept()

        def _accept_selected(self) -> None:
            self.policy_store.apply_update(
                setup_completed=True,
                allow_screen_share=self.cb_screen.isChecked(),
                allow_remote_input=self.cb_input.isChecked(),
                allow_file_access=self.cb_files.isChecked(),
                allow_app_control=self.cb_apps.isChecked(),
            )
            self.accept()


    class RemoteViewerWindow(QtWidgets.QWidget):  # type: ignore[misc]
        def __init__(self, identity: DesktopIdentity, trust_store: LocalTrustStore, device_name: str, target: dict) -> None:
            super().__init__()
            self.identity = identity
            self.trust_store = trust_store
            self.device_name = device_name
            self.target = target
            self.setWindowTitle(f"WiFiLink Viewer — {target['deviceName']}")
            self.resize(460, 820)
            self.setMouseTracking(True)

            self.video_label = QtWidgets.QLabel("Connecting via encrypted TLS…")
            self.video_label.setAlignment(QtCore.Qt.AlignCenter)
            self.video_label.setStyleSheet("background-color: #111827; color: #3B82F6;")
            layout = QtWidgets.QVBoxLayout(self)
            layout.setContentsMargins(0, 0, 0, 0)
            layout.addWidget(self.video_label)

            self._sock: Optional[ssl.SSLSocket] = None
            self._running = True
            self._decoder = av.CodecContext.create("h264", "r") if av is not None else None
            if self._decoder is not None:
                threading.Thread(target=self._connect_loop, daemon=True).start()
            else:
                self.video_label.setText("Install `av` (PyAV) to decode H.264 desktop/mobile video previews.")

        def _connect_loop(self) -> None:
            attempt = 1
            while self._running:
                try:
                    ctx = create_client_ssl_context(self.identity)
                    raw = socket.create_connection((self.target["host"], int(self.target["port"])), timeout=5)
                    sock = ctx.wrap_socket(raw)
                    sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                    nonce = secrets.token_hex(16)
                    write_control_packet(
                        sock,
                        {
                            "type": "hello",
                            "peerId": self.identity.peer_id,
                            "deviceName": self.device_name,
                            "platform": "DESKTOP",
                            "fingerprint": self.identity.fingerprint,
                            "nonce": nonce,
                        },
                    )
                    _, host_hello = read_wire_packet(sock)
                    sig = self.identity.sign_nonce(host_hello["nonce"])  # type: ignore[index]
                    write_control_packet(
                        sock,
                        {"type": "auth_proof", "peerId": self.identity.peer_id, "signatureBase64": sig, "pinCode": self.target.get("pin")},
                    )
                    while self._running:
                        _, auth = read_wire_packet(sock)
                        if auth.get("awaitingUserApproval"):  # type: ignore[union-attr]
                            continue
                        if not auth.get("accepted"):  # type: ignore[union-attr]
                            return
                        break
                    self._sock = sock
                    attempt = 1
                    write_control_packet(sock, {"type": "stream_control", "requestKeyframe": True})
                    while self._running:
                        kind, payload = read_wire_packet(sock)
                        if kind == "video" and self._decoder is not None and av is not None:
                            for frame in self._decoder.decode(av.Packet(payload["data"])):  # type: ignore[index]
                                img = frame.to_ndarray(format="rgb24")
                                h, w, _ = img.shape
                                qimg = QtGui.QImage(img.data, w, h, w * 3, QtGui.QImage.Format_RGB888)
                                pix = QtGui.QPixmap.fromImage(qimg).scaled(
                                    self.video_label.size(), QtCore.Qt.KeepAspectRatio, QtCore.Qt.SmoothTransformation
                                )
                                QtCore.QMetaObject.invokeMethod(
                                    self.video_label, "setPixmap", QtCore.Qt.QueuedConnection, QtCore.Q_ARG(QtGui.QPixmap, pix)
                                )
                except Exception:
                    delay_ms = exponential_backoff_ms(attempt)
                    attempt += 1
                    time.sleep(delay_ms / 1000.0)


    class WiFiLinkDesktopWindow(QtWidgets.QMainWindow):  # type: ignore[misc]
        def __init__(self) -> None:
            super().__init__()
            self.setWindowTitle("WiFiLink Desktop")
            self.resize(960, 660)
            self.setStyleSheet(APP_STYLESHEET)

            self.config_dir = Path.home() / ".wifilink"
            self.identity = load_or_create_identity(self.config_dir)
            self.trust_store = LocalTrustStore(self.config_dir / "trusted_peers.json")
            self.policy_store = PermissionPolicyStore(self.config_dir / "permissions.json")
            self.relay_store = RelayConfigStore(self.config_dir / "relay.json")
            self.relay_tunnel = EncryptedRelayTunnel(self.identity, self.relay_store)
            self.device_name = py_platform.node() or "Linux Desktop"

            if not self.policy_store.policy.setup_completed:
                wizard = FirstRunSetupWizard(self.policy_store, self)
                wizard.exec()

            self.signals = HostSignalsBridge()
            self.host_server = DesktopHostServer(
                self.identity,
                self.trust_store,
                self.policy_store,
                self.device_name,
                on_status=self.signals.status_changed.emit,
                on_session_change=self.signals.session_changed.emit,
                on_approval_request=self.signals.approval_requested.emit,
            )
            self.browser = LanBrowser(self.identity.peer_id)
            self._viewers = []

            self._build_ui()
            self.signals.status_changed.connect(self.status_label.setText)
            self.signals.session_changed.connect(self._update_session_banner)
            self.signals.approval_requested.connect(self.prompt_approval)
            self.browser.peers_updated.connect(self.refresh_peers)
            self._refresh_trusted_list()
            self._start_host()

        def _build_ui(self) -> None:
            root = QtWidgets.QWidget()
            self.setCentralWidget(root)
            outer = QtWidgets.QVBoxLayout(root)
            outer.setContentsMargins(0, 0, 0, 0)
            outer.setSpacing(0)

            self.session_banner = QtWidgets.QLabel("Remote Desktop Host Ready — No External Device Connected")
            self.session_banner.setStyleSheet("background-color: #151D2B; border-bottom: 1px solid #273244; padding: 8px 14px; font-weight: 600;")
            outer.addWidget(self.session_banner)

            body = QtWidgets.QHBoxLayout()
            outer.addLayout(body)

            self.sidebar = QtWidgets.QListWidget()
            self.sidebar.setObjectName("SidebarNav")
            self.sidebar.setFixedWidth(210)
            self.sidebar.addItems(["Dashboard & Pairing", "Permissions & Security", "Trusted Devices", "Relay & Network", "Troubleshooting"])
            body.addWidget(self.sidebar)

            self.pages = QtWidgets.QStackedWidget()
            body.addWidget(self.pages, 1)
            self.sidebar.currentRowChanged.connect(self.pages.setCurrentIndex)
            self.sidebar.setCurrentRow(0)

            p0 = QtWidgets.QWidget()
            p0_l = QtWidgets.QVBoxLayout(p0)
            card0 = QtWidgets.QFrame(objectName="Card")
            c0_l = QtWidgets.QHBoxLayout(card0)
            left0 = QtWidgets.QVBoxLayout()
            left0.addWidget(QtWidgets.QLabel(f"Computer: {self.device_name} · LAN IP: {get_local_lan_ip()}"))
            self.status_label = QtWidgets.QLabel("Starting host…")
            self.pin_label = QtWidgets.QLabel("")
            left0.addWidget(self.status_label)
            left0.addWidget(self.pin_label)
            host_btns = QtWidgets.QHBoxLayout()
            self.toggle_host_btn = QtWidgets.QPushButton("Stop Host")
            self.toggle_host_btn.clicked.connect(self._toggle_host)
            disconnect_all_btn = QtWidgets.QPushButton("Disconnect All Devices", objectName="DangerBtn")
            disconnect_all_btn.clicked.connect(self._disconnect_all)
            host_btns.addWidget(self.toggle_host_btn)
            host_btns.addWidget(disconnect_all_btn)
            left0.addLayout(host_btns)
            c0_l.addLayout(left0, 1)

            self.qr_label = QtWidgets.QLabel()
            self.qr_label.setFixedSize(160, 160)
            self.qr_label.setAlignment(QtCore.Qt.AlignCenter)
            self.qr_label.setWordWrap(True)
            c0_l.addWidget(self.qr_label)
            p0_l.addWidget(card0)

            p0_l.addWidget(QtWidgets.QLabel("Discovered LAN Devices (_wifilink._tcp):"))
            self.peers_list = QtWidgets.QListWidget()
            p0_l.addWidget(self.peers_list, 1)
            self.pages.addWidget(p0)

            p1 = QtWidgets.QWidget()
            p1_l = QtWidgets.QVBoxLayout(p1)
            pol = self.policy_store.policy
            self.chk_screen = QtWidgets.QCheckBox("Allow Screen Sharing (PipeWire / X11)")
            self.chk_screen.setChecked(pol.allow_screen_share)
            self.chk_input = QtWidgets.QCheckBox("Allow Mouse & Keyboard Control")
            self.chk_input.setChecked(pol.allow_remote_input)
            self.chk_files = QtWidgets.QCheckBox("Allow Authenticated Home Directory File Access")
            self.chk_files.setChecked(pol.allow_file_access)
            self.chk_apps = QtWidgets.QCheckBox("Allow Window & Application Control")
            self.chk_apps.setChecked(pol.allow_app_control)
            for cb in (self.chk_screen, self.chk_input, self.chk_files, self.chk_apps):
                cb.toggled.connect(self._save_policy_toggles)
                p1_l.addWidget(cb)
            p1_l.addStretch(1)
            self.pages.addWidget(p1)

            p2 = QtWidgets.QWidget()
            p2_l = QtWidgets.QVBoxLayout(p2)
            self.trusted_list = QtWidgets.QListWidget()
            p2_l.addWidget(self.trusted_list, 1)
            revoke_btn = QtWidgets.QPushButton("Revoke Selected Device", objectName="DangerBtn")
            revoke_btn.clicked.connect(self._revoke_selected_trusted)
            p2_l.addWidget(revoke_btn)
            self.pages.addWidget(p2)

            p3 = QtWidgets.QWidget()
            p3_l = QtWidgets.QVBoxLayout(p3)
            self.relay_enabled_cb = QtWidgets.QCheckBox("Enable Authenticated TLS Relay Fallback")
            self.relay_enabled_cb.setChecked(self.relay_store.config.enabled)
            self.relay_host_edit = QtWidgets.QLineEdit(self.relay_store.config.endpoint_host)
            self.relay_host_edit.setPlaceholderText("Relay Hostname (e.g. relay.example.com)")
            self.relay_token_edit = QtWidgets.QLineEdit(self.relay_store.config.room_token)
            self.relay_token_edit.setPlaceholderText("Authenticated Pairing Token (min 8 chars)")
            save_relay_btn = QtWidgets.QPushButton("Save & Apply Relay")
            save_relay_btn.clicked.connect(self._save_relay)
            p3_l.addWidget(self.relay_enabled_cb)
            p3_l.addWidget(self.relay_host_edit)
            p3_l.addWidget(self.relay_token_edit)
            p3_l.addWidget(save_relay_btn)
            p3_l.addStretch(1)
            self.pages.addWidget(p3)

            p4 = QtWidgets.QWidget()
            p4_l = QtWidgets.QVBoxLayout(p4)
            diag = QtWidgets.QTextEdit()
            diag.setReadOnly(True)
            mons = enumerate_monitors()
            diag.setPlainText(
                f"Session Type: {detect_session_type()}\n"
                f"Capture Backend: {self.host_server.streamer.backend_label()}\n"
                f"Input Backend: {self.host_server.input_dispatcher.backend_label()}\n"
                f"Monitors Detected: {len(mons)}\n"
                f"Certificate Fingerprint: {self.identity.fingerprint}\n"
                f"Config Directory: {self.config_dir}\n\n"
                "Troubleshooting Tips:\n"
                "- On Wayland, approve the system ScreenCast/RemoteDesktop portal prompt.\n"
                "- Ensure firewall allows TCP 49152 and UDP 5353 (mDNS) on your local Wi-Fi.\n"
                "- Run `systemctl --user status wifilink-desktop` to inspect background service logs."
            )
            p4_l.addWidget(diag)
            self.pages.addWidget(p4)

        def _start_host(self) -> None:
            port = self.host_server.start()
            uri = build_pairing_qr_uri(self.identity.peer_id, self.device_name, get_local_lan_ip(), port, self.identity.fingerprint, self.host_server.pin)
            self.pin_label.setText(f"6-Digit Pairing PIN: {self.host_server.pin}")
            if qrcode is not None:
                qr = qrcode.make(uri)
                buf = io.BytesIO()
                qr.save(buf, format="PNG")
                pix = QtGui.QPixmap()
                pix.loadFromData(buf.getvalue(), "PNG")
                self.qr_label.setPixmap(pix.scaled(160, 160, QtCore.Qt.KeepAspectRatio))
            else:
                self.qr_label.setText(f"Pair via PIN:\n{self.host_server.pin}\n\n{get_local_lan_ip()}:{port}")
            self.toggle_host_btn.setText("Stop Host")

        def _toggle_host(self) -> None:
            if self.host_server._running:
                self.host_server.stop()
                self.toggle_host_btn.setText("Start Host")
            else:
                self._start_host()

        def _disconnect_all(self) -> None:
            self.host_server.disconnect_all_clients("Disconnected all devices from desktop host")
            self.trust_store.revoke_all()
            self._refresh_trusted_list()

        def _save_policy_toggles(self) -> None:
            self.policy_store.apply_update(
                allow_screen_share=self.chk_screen.isChecked(),
                allow_remote_input=self.chk_input.isChecked(),
                allow_file_access=self.chk_files.isChecked(),
                allow_app_control=self.chk_apps.isChecked(),
            )
            self.host_server.push_policy_status()

        def _save_relay(self) -> None:
            cfg = RelayConfig(
                enabled=self.relay_enabled_cb.isChecked(),
                endpoint_host=self.relay_host_edit.text().strip(),
                endpoint_port=443,
                room_token=self.relay_token_edit.text().strip(),
            )
            self.relay_store.save(cfg)
            self.relay_tunnel.stop()
            self.relay_tunnel.start()

        def _update_session_banner(self, client_name: Optional[str]) -> None:
            if client_name:
                self.session_banner.setText(f"LIVE REMOTE CONTROL SESSION ACTIVE — Connected Device: {client_name}")
                self.session_banner.setStyleSheet("background-color: #1D4ED8; color: #FFFFFF; padding: 8px 14px; font-weight: bold;")
            else:
                self.session_banner.setText("Remote Desktop Host Ready — No External Device Connected")
                self.session_banner.setStyleSheet("background-color: #151D2B; border-bottom: 1px solid #273244; padding: 8px 14px; font-weight: 600;")

        def refresh_peers(self, peers: list) -> None:
            self.peers_list.clear()
            for p in peers:
                self.peers_list.addItem(f"{p['deviceName']} ({p['platform']}) — {p['host']}:{p['port']}")

        def _refresh_trusted_list(self) -> None:
            self.trusted_list.clear()
            for rec in self.trust_store.peers.values():
                status = "REVOKED" if rec.is_revoked else "ACTIVE"
                item = QtWidgets.QListWidgetItem(f"[{status}] {rec.device_name} · {rec.host} ({rec.peer_id[:8]})")
                item.setData(QtCore.Qt.UserRole, rec.peer_id)
                self.trusted_list.addItem(item)

        def _revoke_selected_trusted(self) -> None:
            item = self.trusted_list.currentItem()
            if not item:
                return
            pid = item.data(QtCore.Qt.UserRole)
            self.trust_store.revoke_peer(pid)
            self._refresh_trusted_list()

        def prompt_approval(self, req: dict, sync: tuple) -> None:
            event, holder = sync
            reply = QtWidgets.QMessageBox.question(
                self,
                "Approve Remote Pairing",
                f"{req['deviceName']} requests access to this Linux desktop.\nFingerprint: {req['fingerprint'][:28]}…",
            )
            holder["duration"] = "UNTIL_REVOKED" if reply == QtWidgets.QMessageBox.Yes else None
            event.set()
            self._refresh_trusted_list()

        def closeEvent(self, event) -> None:
            self.relay_tunnel.stop()
            self.host_server.stop()
            self.browser.close()
            super().closeEvent(event)


def _run_tk_fallback_window() -> bool:
    """Lightweight built-in Tkinter control UI if PySide6 is not installed on the target Linux host."""
    try:
        import tkinter as tk
        from tkinter import messagebox
    except Exception:
        return False

    if not (os.environ.get("DISPLAY") or os.environ.get("WAYLAND_DISPLAY")):
        return False

    cfg = Path.home() / ".wifilink"
    identity = load_or_create_identity(cfg)
    trust = LocalTrustStore(cfg / "trusted_peers.json")
    policy_store = PermissionPolicyStore(cfg / "permissions.json")
    device_name = py_platform.node() or "Linux Desktop"

    root = tk.Tk()
    root.title("WiFiLink Desktop")
    root.geometry("620x440")
    root.configure(bg="#111827")

    banner_var = tk.StringVar(value="Remote Desktop Host Ready — No External Device Connected")
    status_var = tk.StringVar(value="Starting TLS host…")
    pin_var = tk.StringVar(value="")

    banner = tk.Label(root, textvariable=banner_var, bg="#151D2B", fg="#F9FAFB", pady=10, anchor="w", padx=14)
    banner.pack(fill="x")

    info = tk.Frame(root, bg="#182235", padx=16, pady=12)
    info.pack(fill="both", expand=True, padx=14, pady=14)

    tk.Label(info, text=f"Computer: {device_name} · Session: {detect_session_type().upper()}", bg="#182235", fg="#F9FAFB", font=("Sans", 12, "bold")).pack(anchor="w")
    tk.Label(info, textvariable=status_var, bg="#182235", fg="#9CA3AF").pack(anchor="w", pady=(4, 2))
    tk.Label(info, textvariable=pin_var, bg="#182235", fg="#3B82F6", font=("Monospace", 12, "bold")).pack(anchor="w", pady=(2, 10))

    if not policy_store.policy.setup_completed:
        policy_store.apply_update(setup_completed=True)

    pol = policy_store.policy
    v_screen = tk.BooleanVar(value=pol.allow_screen_share)
    v_input = tk.BooleanVar(value=pol.allow_remote_input)
    v_files = tk.BooleanVar(value=pol.allow_file_access)
    v_apps = tk.BooleanVar(value=pol.allow_app_control)

    def _on_approval(req: dict, sync: tuple) -> None:
        event, holder = sync
        def ask() -> None:
            ok = messagebox.askyesno(
                "Approve Remote Pairing",
                f"{req['deviceName']} requests access to this Linux desktop.\nFingerprint: {req['fingerprint'][:28]}…",
            )
            holder["duration"] = "UNTIL_REVOKED" if ok else None
            event.set()
        root.after(0, ask)

    srv = DesktopHostServer(
        identity,
        trust,
        policy_store,
        device_name,
        on_status=lambda msg: root.after(0, lambda: status_var.set(msg)),
        on_session_change=lambda cli: root.after(0, lambda: banner_var.set(
            f"LIVE REMOTE CONTROL SESSION ACTIVE — {cli}" if cli else "Remote Desktop Host Ready — No External Device Connected"
        )),
        on_approval_request=_on_approval,
    )

    def _save_toggles() -> None:
        policy_store.apply_update(
            setup_completed=True,
            allow_screen_share=v_screen.get(),
            allow_remote_input=v_input.get(),
            allow_file_access=v_files.get(),
            allow_app_control=v_apps.get(),
        )
        srv.push_policy_status()

    for label, var in [
        ("Allow Full Desktop Screen Sharing (PipeWire / X11)", v_screen),
        ("Allow Remote Mouse & Keyboard Control", v_input),
        ("Allow Authenticated Home Directory File Access", v_files),
        ("Allow Application & Window Management", v_apps),
    ]:
        tk.Checkbutton(
            info,
            text=label,
            variable=var,
            command=_save_toggles,
            bg="#182235",
            fg="#F9FAFB",
            selectcolor="#111827",
            activebackground="#182235",
            activeforeground="#F9FAFB",
        ).pack(anchor="w", pady=3)

    btns = tk.Frame(info, bg="#182235", pady=12)
    btns.pack(fill="x")
    tk.Button(btns, text="Disconnect All Devices", bg="#DC2626", fg="#FFFFFF", command=lambda: srv.disconnect_all_clients("Disconnected all devices")).pack(side="left")

    port = srv.start()
    pin_var.set(f"LAN: {get_local_lan_ip()}:{port} · 6-Digit PIN: {srv.pin}")

    def _on_close() -> None:
        srv.stop()
        root.destroy()

    root.protocol("WM_DELETE_WINDOW", _on_close)
    root.mainloop()
    return True


def _run_headless_host() -> None:
    cfg = Path.home() / ".wifilink"
    identity = load_or_create_identity(cfg)
    trust = LocalTrustStore(cfg / "trusted_peers.json")
    policy = PermissionPolicyStore(cfg / "permissions.json")
    device_name = py_platform.node() or "Linux Desktop"

    def _approve_with_pin(req: dict, sync: tuple) -> None:
        event, holder = sync
        holder["duration"] = "UNTIL_REVOKED" if req.get("pinMatched") else None
        event.set()

    srv = DesktopHostServer(
        identity,
        trust,
        policy,
        device_name,
        on_status=print,
        on_approval_request=_approve_with_pin,
    )
    port = srv.start()
    uri = build_pairing_qr_uri(identity.peer_id, device_name, get_local_lan_ip(), port, identity.fingerprint, srv.pin)
    print(f"WiFiLink Desktop Host running ({detect_session_type()}).")
    print(f"LAN Endpoint: {get_local_lan_ip()}:{port}")
    print(f"6-Digit Pairing PIN: {srv.pin}")
    print(f"QR Pairing URI: {uri}")
    try:
        while True:
            time.sleep(1.0)
    except KeyboardInterrupt:
        srv.stop()


def main() -> None:
    if "--headless-host" in sys.argv:
        _run_headless_host()
        return

    if HAS_PYSIDE6 and QtWidgets is not None:
        app = QtWidgets.QApplication(sys.argv)
        win = WiFiLinkDesktopWindow()
        win.show()
        sys.exit(app.exec())

    if not _run_tk_fallback_window():
        print("PySide6 GUI not installed or no display server detected; starting headless TLS host.")
        _run_headless_host()


if __name__ == "__main__":
    main()
