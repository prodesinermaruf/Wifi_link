from __future__ import annotations

import io
import platform as py_platform
import socket
import ssl
import sys
import threading
import time
from pathlib import Path
from typing import Dict, Optional

import av
import mss
import qrcode
from pynput import keyboard as pynput_kb
from pynput import mouse as pynput_mouse
from PySide6 import QtCore, QtGui, QtWidgets
from zeroconf import ServiceBrowser, ServiceInfo, ServiceListener, Zeroconf

from wifilink_desktop.protocol import (
    DesktopIdentity,
    LocalTrustStore,
    build_pairing_qr_uri,
    compute_cert_fingerprint,
    constant_time_pin_equals,
    create_client_ssl_context,
    create_server_ssl_context,
    exponential_backoff_ms,
    generate_six_digit_pin,
    load_or_create_identity,
    parse_pairing_qr,
    read_wire_packet,
    verify_ecdsa_signature,
    write_control_packet,
    write_video_packet,
)

SERVICE_TYPE = "_wifilink._tcp.local."


def get_local_lan_ip() -> str:
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("192.0.2.1", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


class LanBrowser(ServiceListener, QtCore.QObject):
    peers_updated = QtCore.Signal(list)

    def __init__(self, local_peer_id: str) -> None:
        super().__init__()
        self.local_peer_id = local_peer_id
        self.peers: Dict[str, dict] = {}
        self.zc = Zeroconf()
        self.browser = ServiceBrowser(self.zc, SERVICE_TYPE, self)

    def add_service(self, zc: Zeroconf, type_: str, name: str) -> None:
        self._resolve(zc, type_, name)

    def update_service(self, zc: Zeroconf, type_: str, name: str) -> None:
        self._resolve(zc, type_, name)

    def remove_service(self, zc: Zeroconf, type_: str, name: str) -> None:
        self.peers = {k: v for k, v in self.peers.items() if v.get("serviceName") != name}
        self.peers_updated.emit(list(self.peers.values()))

    def _resolve(self, zc: Zeroconf, type_: str, name: str) -> None:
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
        self.zc.close()


class DesktopInputInjector:
    def __init__(self) -> None:
        self.mouse = pynput_mouse.Controller()
        self.keyboard = pynput_kb.Controller()
        with mss.mss() as sct:
            mon = sct.monitors[1]
            self.screen_w = mon["width"]
            self.screen_h = mon["height"]

    def handle_command(self, msg: dict) -> None:
        t = msg.get("type")
        if t == "input_tap":
            x = int(msg["xNorm"] * self.screen_w)
            y = int(msg["yNorm"] * self.screen_h)
            self.mouse.position = (x, y)
            btn = pynput_mouse.Button.right if msg.get("button") == 2 else pynput_mouse.Button.left
            self.mouse.click(btn, 1)
        elif t == "input_move":
            x = int(msg["xNorm"] * self.screen_w)
            y = int(msg["yNorm"] * self.screen_h)
            self.mouse.position = (x, y)
        elif t == "input_drag":
            sx, sy = int(msg["startXNorm"] * self.screen_w), int(msg["startYNorm"] * self.screen_h)
            ex, ey = int(msg["endXNorm"] * self.screen_w), int(msg["endYNorm"] * self.screen_h)
            self.mouse.position = (sx, sy)
            self.mouse.press(pynput_mouse.Button.left)
            time.sleep(0.04)
            self.mouse.position = (ex, ey)
            self.mouse.release(pynput_mouse.Button.left)
        elif t == "input_scroll":
            self.mouse.scroll(msg.get("deltaXNorm", 0.0) * 10, msg.get("deltaYNorm", 0.0) * 10)
        elif t == "input_text":
            txt = msg.get("text", "")
            if txt:
                self.keyboard.type(txt)


class DesktopHostServer(QtCore.QObject):
    status_changed = QtCore.Signal(str)
    approval_requested = QtCore.Signal(dict, object)

    def __init__(self, identity: DesktopIdentity, trust_store: LocalTrustStore, device_name: str) -> None:
        super().__init__()
        self.identity = identity
        self.trust_store = trust_store
        self.device_name = device_name
        self.pin = generate_six_digit_pin()
        self.port = 49152
        self._running = False
        self._sharing = False
        self._server_sock: Optional[socket.socket] = None
        self._client_sock: Optional[ssl.SSLSocket] = None
        self._zc: Optional[Zeroconf] = None
        self._service_info: Optional[ServiceInfo] = None
        self.injector = DesktopInputInjector()

    def start(self) -> int:
        if self._running:
            return self.port
        self._running = True
        ctx = create_server_ssl_context(self.identity)
        raw_srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        raw_srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            raw_srv.bind(("0.0.0.0", 49152))
        except OSError:
            raw_srv.bind(("0.0.0.0", 0))
        self.port = raw_srv.getsockname()[1]
        raw_srv.listen(4)
        self._server_sock = ctx.wrap_socket(raw_srv, server_side=True)

        local_ip = get_local_lan_ip()
        self._zc = Zeroconf()
        self._service_info = ServiceInfo(
            SERVICE_TYPE,
            f"WiFiLink-{self.identity.peer_id[:8]}.{SERVICE_TYPE}",
            addresses=[socket.inet_aton(local_ip)],
            port=self.port,
            properties={
                "id": self.identity.peer_id,
                "name": self.device_name[:36],
                "plat": "DESKTOP",
                "fp": self.identity.fingerprint,
            },
        )
        self._zc.register_service(self._service_info)
        threading.Thread(target=self._accept_loop, daemon=True).start()
        self.status_changed.emit(f"Host listening on {local_ip}:{self.port}")
        return self.port

    def toggle_sharing(self, enabled: bool) -> None:
        self._sharing = enabled
        if enabled:
            threading.Thread(target=self._stream_screen_loop, daemon=True).start()

    def stop(self) -> None:
        self._running = False
        self._sharing = False
        for s in (self._client_sock, self._server_sock):
            if s:
                try:
                    s.close()
                except Exception:
                    pass
        if self._zc and self._service_info:
            try:
                self._zc.unregister_service(self._service_info)
                self._zc.close()
            except Exception:
                pass
        self.status_changed.emit("Host stopped")

    def _accept_loop(self) -> None:
        while self._running and self._server_sock:
            try:
                cli, addr = self._server_sock.accept()
                threading.Thread(target=self._handle_client, args=(cli, addr), daemon=True).start()
            except Exception:
                break

    def _handle_client(self, cli: ssl.SSLSocket, addr: tuple) -> None:
        try:
            cert_der = cli.getpeercert(binary_form=True)
            if not cert_der:
                cli.close()
                return
            peer_fp = compute_cert_fingerprint(cert_der)
            _, hello = read_wire_packet(cli)
            host_nonce = generate_six_digit_pin() + secrets.token_hex(8)
            write_control_packet(
                cli,
                {
                    "type": "hello",
                    "peerId": self.identity.peer_id,
                    "deviceName": self.device_name,
                    "platform": "DESKTOP",
                    "fingerprint": self.identity.fingerprint,
                    "nonce": host_nonce,
                    "protocolVersion": 1,
                },
            )
            _, proof = read_wire_packet(cli)
            if not verify_ecdsa_signature(cert_der, host_nonce, proof["signatureBase64"]):
                write_control_packet(cli, {"type": "auth_result", "accepted": False, "reason": "Signature verification failed"})
                return

            peer_id = hello["peerId"]
            if not self.trust_store.is_trusted_valid(peer_id, peer_fp):
                pin_ok = constant_time_pin_equals(self.pin, proof.get("pinCode"))
                if proof.get("pinCode") and not pin_ok:
                    write_control_packet(cli, {"type": "auth_result", "accepted": False, "reason": "Invalid 6-digit PIN"})
                    return
                write_control_packet(cli, {"type": "auth_result", "accepted": False, "awaitingUserApproval": True})
                decision_event = threading.Event()
                result_holder = {"duration": None}
                self.approval_requested.emit(
                    {"peerId": peer_id, "deviceName": hello["deviceName"], "fingerprint": peer_fp, "pinMatched": pin_ok},
                    (decision_event, result_holder),
                )
                decision_event.wait(timeout=45)
                if not result_holder["duration"]:
                    write_control_packet(cli, {"type": "auth_result", "accepted": False, "reason": "Host declined pairing"})
                    return
                self.trust_store.save_peer(
                    peer_id,
                    hello["deviceName"],
                    hello.get("platform", "ANDROID_PHONE"),
                    peer_fp,
                    addr[0],
                    addr[1],
                    result_holder["duration"],
                )
                self.pin = generate_six_digit_pin()

            self._client_sock = cli
            write_control_packet(
                cli,
                {"type": "auth_result", "accepted": True, "hostScreenSharing": self._sharing, "hostRemoteControlReady": True},
            )
            self.status_changed.emit(f"Connected controller: {hello['deviceName']}")
            while self._running:
                kind, msg = read_wire_packet(cli)
                if kind == "control":
                    t = msg.get("type")
                    if t == "ping":
                        write_control_packet(
                            cli,
                            {
                                "type": "pong",
                                "seq": msg["seq"],
                                "echoedSentAtMs": msg["sentAtMs"],
                                "hostScreenSharing": self._sharing,
                                "hostRemoteControlReady": True,
                            },
                        )
                    elif t and t.startswith("input_"):
                        self.injector.handle_command(msg)
                    elif t == "disconnect":
                        break
        except Exception:
            pass
        finally:
            if self._client_sock is cli:
                self._client_sock = None
            try:
                cli.close()
            except Exception:
                pass

    def _stream_screen_loop(self) -> None:
        with mss.mss() as sct:
            mon = sct.monitors[1]
            w = (mon["width"] // 2) * 2
            h = (mon["height"] // 2) * 2
            out_w = min(w, 1280)
            out_h = int(h * (out_w / w))
            out_h = (out_h // 2) * 2
            codec = av.CodecContext.create("libx264", "w")
            codec.width = out_w
            codec.height = out_h
            codec.pix_fmt = "yuv420p"
            codec.time_base = av.Fraction(1, 30)
            codec.options = {"preset": "ultrafast", "tune": "zerolatency"}
            codec.open()
            pts = 0
            while self._running and self._sharing:
                cli = self._client_sock
                if not cli:
                    time.sleep(0.2)
                    continue
                shot = sct.grab(mon)
                frame = av.VideoFrame.from_ndarray(shot.raw, format="bgra").reformat(out_w, out_h, "yuv420p")
                frame.pts = pts
                pts += 1
                for pkt in codec.encode(frame):
                    flags = 1 if pkt.is_keyframe else 0
                    try:
                        write_video_packet(cli, flags, pts * 33333, out_w, out_h, 0, bytes(pkt))
                    except Exception:
                        break
                time.sleep(1 / 30)


class RemoteViewerWindow(QtWidgets.QWidget):
    def __init__(self, identity: DesktopIdentity, trust_store: LocalTrustStore, device_name: str, target: dict) -> None:
        super().__init__()
        self.identity = identity
        self.trust_store = trust_store
        self.device_name = device_name
        self.target = target
        self.setWindowTitle(f"WiFiLink Viewer — {target['deviceName']}")
        self.resize(460, 820)
        self.setMouseTracking(True)

        self.video_label = QtWidgets.QLabel("Connecting via TLS 1.3…")
        self.video_label.setAlignment(QtCore.Qt.AlignCenter)
        self.video_label.setStyleSheet("background-color: #0B1117; color: #22D3EE;")
        layout = QtWidgets.QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.addWidget(self.video_label)

        self._sock: Optional[ssl.SSLSocket] = None
        self._running = True
        self._decoder = av.CodecContext.create("h264", "r")
        threading.Thread(target=self._connect_loop, daemon=True).start()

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
                sig = self.identity.sign_nonce(host_hello["nonce"])
                write_control_packet(
                    sock,
                    {"type": "auth_proof", "peerId": self.identity.peer_id, "signatureBase64": sig, "pinCode": self.target.get("pin")},
                )
                while self._running:
                    _, auth = read_wire_packet(sock)
                    if auth.get("awaitingUserApproval"):
                        continue
                    if not auth.get("accepted"):
                        return
                    break
                self._sock = sock
                attempt = 1
                write_control_packet(sock, {"type": "stream_control", "requestKeyframe": True})
                while self._running:
                    kind, payload = read_wire_packet(sock)
                    if kind == "video":
                        for frame in self._decoder.decode(av.Packet(payload["data"])):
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

    def mousePressEvent(self, event: QtGui.QMouseEvent) -> None:
        if self._sock:
            nx = max(0.0, min(1.0, event.position().x() / max(1, self.width())))
            ny = max(0.0, min(1.0, event.position().y() / max(1, self.height())))
            btn = 2 if event.button() == QtCore.Qt.RightButton else 1
            try:
                write_control_packet(self._sock, {"type": "input_tap", "xNorm": nx, "yNorm": ny, "button": btn})
            except Exception:
                pass

    def keyPressEvent(self, event: QtGui.QKeyEvent) -> None:
        if self._sock and event.text():
            try:
                write_control_packet(self._sock, {"type": "input_text", "text": event.text()})
            except Exception:
                pass

    def closeEvent(self, event: QtGui.QCloseEvent) -> None:
        self._running = False
        if self._sock:
            try:
                write_control_packet(self._sock, {"type": "disconnect", "reason": "Desktop closed viewer"})
                self._sock.close()
            except Exception:
                pass
        super().closeEvent(event)


class WiFiLinkDesktopWindow(QtWidgets.QMainWindow):
    def __init__(self) -> None:
        super().__init__()
        self.setWindowTitle("WiFiLink Desktop Companion")
        self.resize(840, 620)
        self.config_dir = Path.home() / ".wifilink"
        self.identity = load_or_create_identity(self.config_dir)
        self.trust_store = LocalTrustStore(self.config_dir / "trusted_peers.json")
        self.device_name = py_platform.node() or "WiFiLink Desktop"
        self.host_server = DesktopHostServer(self.identity, self.trust_store, self.device_name)
        self.browser = LanBrowser(self.identity.peer_id)
        self._viewers = []

        central = QtWidgets.QWidget()
        self.setCentralWidget(central)
        root = QtWidgets.QVBoxLayout(central)

        header = QtWidgets.QLabel(f"WiFiLink Desktop · {self.device_name} ({get_local_lan_ip()})")
        header.setStyleSheet("font-size: 18px; font-weight: bold;")
        root.addWidget(header)

        self.peers_list = QtWidgets.QListWidget()
        root.addWidget(QtWidgets.QLabel("Discovered LAN Devices (_wifilink._tcp):"))
        root.addWidget(self.peers_list)

        btn_row = QtWidgets.QHBoxLayout()
        connect_btn = QtWidgets.QPushButton("Connect Selected")
        connect_btn.clicked.connect(self.connect_selected)
        qr_btn = QtWidgets.QPushButton("Paste QR / Pair Link")
        qr_btn.clicked.connect(self.connect_qr_link)
        host_btn = QtWidgets.QPushButton("Toggle Host Mode + Share Screen")
        host_btn.setCheckable(True)
        host_btn.toggled.connect(self.toggle_host)
        btn_row.addWidget(connect_btn)
        btn_row.addWidget(qr_btn)
        btn_row.addWidget(host_btn)
        root.addLayout(btn_row)

        self.host_info_label = QtWidgets.QLabel("Host Mode offline")
        root.addWidget(self.host_info_label)

        self.browser.peers_updated.connect(self.refresh_peers)
        self.host_server.status_changed.connect(self.host_info_label.setText)
        self.host_server.approval_requested.connect(self.prompt_approval)

    def refresh_peers(self, peers: list) -> None:
        self.peers_list.clear()
        for p in peers:
            item = QtWidgets.QListWidgetItem(f"{p['deviceName']} ({p['platform']}) — {p['host']}:{p['port']}")
            item.setData(QtCore.Qt.UserRole, p)
            self.peers_list.addItem(item)

    def connect_selected(self) -> None:
        item = self.peers_list.currentItem()
        if not item:
            return
        peer = item.data(QtCore.Qt.UserRole)
        pin, ok = QtWidgets.QInputDialog.getText(self, "Pairing PIN", f"Enter 6-digit PIN for {peer['deviceName']} (leave blank if already trusted):")
        if not ok:
            return
        peer = dict(peer)
        if pin.strip():
            peer["pin"] = pin.strip()
        viewer = RemoteViewerWindow(self.identity, self.trust_store, self.device_name, peer)
        viewer.show()
        self._viewers.append(viewer)

    def connect_qr_link(self) -> None:
        raw, ok = QtWidgets.QInputDialog.getText(self, "Pair via QR URI", "Paste wifilink://pair?... URI:")
        if not ok:
            return
        parsed = parse_pairing_qr(raw)
        if not parsed:
            QtWidgets.QMessageBox.warning(self, "Invalid Link", "Expected a wifilink://pair?... URI.")
            return
        viewer = RemoteViewerWindow(self.identity, self.trust_store, self.device_name, parsed)
        viewer.show()
        self._viewers.append(viewer)

    def toggle_host(self, active: bool) -> None:
        if active:
            port = self.host_server.start()
            self.host_server.toggle_sharing(True)
            uri = build_pairing_qr_uri(
                self.identity.peer_id,
                self.device_name,
                get_local_lan_ip(),
                port,
                self.identity.fingerprint,
                self.host_server.pin,
            )
            self.host_info_label.setText(f"Host Active on port {port} · PIN: {self.host_server.pin} · URI: {uri}")
        else:
            self.host_server.stop()

    def prompt_approval(self, req: dict, sync: tuple) -> None:
        event, holder = sync
        reply = QtWidgets.QMessageBox.question(
            self,
            "Approve Controller",
            f"{req['deviceName']} wants to pair and control this desktop.\nFingerprint: {req['fingerprint'][:28]}…",
        )
        holder["duration"] = "TWENTY_FOUR_HOURS" if reply == QtWidgets.QMessageBox.Yes else None
        event.set()

    def closeEvent(self, event: QtGui.QCloseEvent) -> None:
        self.host_server.stop()
        self.browser.close()
        super().closeEvent(event)


def main() -> None:
    app = QtWidgets.QApplication(sys.argv)
    win = WiFiLinkDesktopWindow()
    win.show()
    sys.exit(app.exec())


if __name__ == "__main__":
    main()
