from __future__ import annotations

import secrets
import socket
import ssl
import threading
import time
from typing import Callable, Dict, Optional

from wifilink_desktop.file_manager import LinuxFileManager
from wifilink_desktop.linux_capture import DesktopScreenStreamer, enumerate_monitors
from wifilink_desktop.linux_input import LinuxInputDispatcher
from wifilink_desktop.protocol import (
    DesktopIdentity,
    LocalTrustStore,
    PermissionPolicyStore,
    compute_cert_fingerprint,
    constant_time_pin_equals,
    generate_six_digit_pin,
    create_server_ssl_context,
    read_wire_packet,
    verify_ecdsa_signature,
    write_control_packet,
)
from wifilink_desktop.system_info import SystemTelemetryCollector, list_processes
from wifilink_desktop.window_manager import LinuxWindowManager

try:
    from zeroconf import ServiceInfo, Zeroconf
except Exception:  # pragma: no cover
    ServiceInfo = None  # type: ignore[assignment]
    Zeroconf = None  # type: ignore[assignment]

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


class DesktopHostServer:
    """GUI-independent TLS + mDNS Linux desktop remote control & file server."""

    def __init__(
        self,
        identity: DesktopIdentity,
        trust_store: LocalTrustStore,
        policy_store: PermissionPolicyStore,
        device_name: str,
        file_manager: Optional[LinuxFileManager] = None,
        on_status: Optional[Callable[[str], None]] = None,
        on_session_change: Optional[Callable[[Optional[str]], None]] = None,
        on_approval_request: Optional[Callable[[dict, tuple], None]] = None,
    ) -> None:
        self.identity = identity
        self.trust_store = trust_store
        self.policy_store = policy_store
        self.device_name = device_name
        self.file_manager = file_manager or LinuxFileManager()
        self.input_dispatcher = LinuxInputDispatcher(policy_store)
        self.streamer = DesktopScreenStreamer(policy_store)
        self.window_manager = LinuxWindowManager(policy_store)
        self.telemetry = SystemTelemetryCollector()

        self.on_status = on_status
        self.on_session_change = on_session_change
        self.on_approval_request = on_approval_request

        self.pin = generate_six_digit_pin()
        self.port = 49152
        self._running = False
        self._server_sock: Optional[socket.socket] = None
        self._client_sock: Optional[ssl.SSLSocket] = None
        self._active_client_name: Optional[str] = None
        self._write_lock = threading.Lock()
        self._zc = None
        self._service_info = None

    def _emit_status(self, text: str) -> None:
        if self.on_status:
            self.on_status(text)

    def _emit_session(self, client_name: Optional[str]) -> None:
        self._active_client_name = client_name
        if self.on_session_change:
            self.on_session_change(client_name)

    def _send_control(self, cli: socket.socket, payload: dict) -> None:
        with self._write_lock:
            write_control_packet(cli, payload)

    def start(self, preferred_port: int = 49152) -> int:
        if self._running:
            return self.port
        self._running = True
        ctx = create_server_ssl_context(self.identity)
        raw_srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        raw_srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            raw_srv.bind(("0.0.0.0", preferred_port))
        except OSError:
            raw_srv.bind(("0.0.0.0", 0))
        self.port = raw_srv.getsockname()[1]
        raw_srv.listen(4)
        self._server_sock = ctx.wrap_socket(raw_srv, server_side=True)

        local_ip = get_local_lan_ip()
        if Zeroconf is not None and ServiceInfo is not None:
            try:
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
            except Exception:
                pass

        self.streamer.start(lambda: self._client_sock)
        threading.Thread(target=self._accept_loop, daemon=True).start()
        self._emit_status(f"Listening on {local_ip}:{self.port} (TLS)")
        return self.port

    def stop(self) -> None:
        self._running = False
        self.streamer.stop()
        self.disconnect_all_clients(reason="Host stopped")
        if self._server_sock:
            try:
                self._server_sock.close()
            except Exception:
                pass
            self._server_sock = None
        if self._zc and self._service_info:
            try:
                self._zc.unregister_service(self._service_info)
                self._zc.close()
            except Exception:
                pass
            self._zc = None
            self._service_info = None
        self._emit_status("Host stopped")

    def disconnect_all_clients(self, reason: str = "Disconnected all devices") -> None:
        cli = self._client_sock
        if cli:
            try:
                self._send_control(cli, {"type": "disconnect", "reason": reason, "revoked": False})
            except Exception:
                pass
            try:
                cli.close()
            except Exception:
                pass
            self._client_sock = None
        self._emit_session(None)

    def push_policy_status(self) -> None:
        cli = self._client_sock
        if cli:
            try:
                self._send_control(cli, self.policy_store.policy.to_wire_status())
            except Exception:
                pass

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
            if not isinstance(hello, dict):
                cli.close()
                return
            host_nonce = generate_six_digit_pin() + secrets.token_hex(8)
            self._send_control(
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
            if not isinstance(proof, dict) or not verify_ecdsa_signature(cert_der, host_nonce, proof.get("signatureBase64", "")):
                self._send_control(cli, {"type": "auth_result", "accepted": False, "reason": "Signature verification failed"})
                return

            peer_id = str(hello["peerId"])
            peer_name = str(hello.get("deviceName", "Android Device"))
            if not self.trust_store.is_trusted_valid(peer_id, peer_fp):
                pin_ok = constant_time_pin_equals(self.pin, proof.get("pinCode"))
                if proof.get("pinCode") and not pin_ok:
                    self._send_control(cli, {"type": "auth_result", "accepted": False, "reason": "Invalid 6-digit PIN"})
                    return
                self._send_control(cli, {"type": "auth_result", "accepted": False, "awaitingUserApproval": True})
                if not self.on_approval_request:
                    self._send_control(cli, {"type": "auth_result", "accepted": False, "reason": "Host pairing handler unavailable"})
                    return
                decision_event = threading.Event()
                result_holder: Dict[str, Optional[str]] = {"duration": None}
                self.on_approval_request(
                    {"peerId": peer_id, "deviceName": peer_name, "fingerprint": peer_fp, "pinMatched": pin_ok},
                    (decision_event, result_holder),
                )
                decision_event.wait(timeout=45)
                if not result_holder["duration"]:
                    self._send_control(cli, {"type": "auth_result", "accepted": False, "reason": "Host declined pairing"})
                    return
                self.trust_store.save_peer(
                    peer_id,
                    peer_name,
                    str(hello.get("platform", "ANDROID_PHONE")),
                    peer_fp,
                    addr[0],
                    addr[1],
                    result_holder["duration"],
                )
                self.pin = generate_six_digit_pin()

            self._client_sock = cli
            policy = self.policy_store.policy
            self._send_control(
                cli,
                {
                    "type": "auth_result",
                    "accepted": True,
                    "hostScreenSharing": policy.allow_screen_share and not policy.session_locked,
                    "hostRemoteControlReady": policy.allow_remote_input and not policy.session_locked,
                },
            )
            self._send_control(cli, policy.to_wire_status())
            self._emit_session(peer_name)
            self._emit_status(f"Active remote session: {peer_name}")

            while self._running:
                kind, msg = read_wire_packet(cli)
                if kind == "control" and isinstance(msg, dict):
                    if not self._dispatch_control(cli, msg):
                        break
        except Exception:
            pass
        finally:
            if self._client_sock is cli:
                self._client_sock = None
                self._emit_session(None)
                self._emit_status("Ready · No active remote session")
            try:
                cli.close()
            except Exception:
                pass

    def _dispatch_control(self, cli: socket.socket, msg: dict) -> bool:
        t = msg.get("type")
        policy = self.policy_store.policy

        if t == "ping":
            self._send_control(
                cli,
                {
                    "type": "pong",
                    "seq": msg.get("seq", 0),
                    "echoedSentAtMs": msg.get("sentAtMs", 0),
                    "hostScreenSharing": policy.allow_screen_share and not policy.session_locked,
                    "hostRemoteControlReady": policy.allow_remote_input and not policy.session_locked,
                },
            )
            return True

        if t == "stream_control":
            self.streamer.update_stream_control(msg)
            return True

        if t and t.startswith("input_"):
            self.input_dispatcher.handle_command(msg)
            return True

        if t == "system_info_request":
            monitors = enumerate_monitors()
            windows = self.window_manager.list_open_windows()
            info = self.telemetry.snapshot(
                monitors=monitors,
                running_apps_count=len(windows),
                capture_backend=self.streamer.backend_label(),
                input_backend=self.input_dispatcher.backend_label(),
            )
            self._send_control(cli, info)
            return True

        if t == "window_list_request":
            self._send_control(cli, {"type": "window_list_response", "windows": self.window_manager.list_open_windows()})
            return True

        if t == "window_action_request":
            self.window_manager.perform_window_action(str(msg.get("action", "")), str(msg.get("windowId", "")))
            self._send_control(cli, {"type": "window_list_response", "windows": self.window_manager.list_open_windows()})
            return True

        if t == "process_list_request":
            self._send_control(cli, {"type": "process_list_response", "processes": list_processes()})
            return True

        if t == "installed_apps_request":
            self._send_control(cli, {"type": "installed_apps_response", "apps": self.window_manager.list_desktop_apps()})
            return True

        if t == "launch_app_request":
            self.window_manager.launch_app(str(msg.get("packageName", "")))
            return True

        if t in ("file_list_request", "file_search_request", "file_action_request", "file_download_request", "file_transfer_start", "file_transfer_chunk", "file_transfer_complete", "file_transfer_cancel"):
            if not (policy.allow_file_access and not policy.session_locked):
                self._send_control(
                    cli,
                    {
                        "type": "file_list_response",
                        "relativePath": msg.get("relativePath", ""),
                        "rootLabel": "Linux File Access Disabled",
                        "entries": [],
                        "error": "Enable File Access on WiFiLink Desktop to browse or transfer files.",
                    },
                )
                return True
            if t == "file_list_request":
                self._send_control(cli, self.file_manager.list_dir(str(msg.get("relativePath", ""))))
            elif t == "file_search_request":
                self._send_control(cli, self.file_manager.search(str(msg.get("query", "")), str(msg.get("relativePath", ""))))
            elif t == "file_action_request":
                lst, preview = self.file_manager.perform_action(msg)
                self._send_control(cli, lst)
                if preview is not None:
                    self._send_control(cli, preview)
            elif t == "file_download_request":
                rel = str(msg.get("relativePath", ""))
                threading.Thread(target=self._send_download, args=(cli, rel), daemon=True).start()
            elif t == "file_transfer_start":
                self.file_manager.begin_upload(
                    str(msg["transferId"]),
                    str(msg["fileName"]),
                    str(msg.get("destinationDirPath", "")),
                    int(msg.get("totalBytes", 0)),
                )
            elif t == "file_transfer_chunk":
                self.file_manager.write_upload_chunk(str(msg["transferId"]), str(msg["dataBase64"]))
            elif t == "file_transfer_complete":
                self.file_manager.finish_upload(str(msg["transferId"]), bool(msg.get("success", False)))
                self._send_control(cli, self.file_manager.list_dir(""))
            elif t == "file_transfer_cancel":
                self.file_manager.cancel_transfer(str(msg.get("transferId", "")))
            return True

        if t == "permission_policy_update":
            updated = self.policy_store.apply_update(
                allow_screen_share=msg.get("allowScreenShare"),
                allow_remote_input=msg.get("allowRemoteInput"),
                allow_file_access=msg.get("allowFileAccess"),
                allow_app_control=msg.get("allowAppControl"),
                session_locked=msg.get("sessionLocked"),
            )
            self._send_control(cli, updated.to_wire_status())
            return True

        if t in ("disconnect", "disconnect_all"):
            return False

        return True

    def _send_download(self, cli: socket.socket, rel_path: str) -> None:
        for pkt in self.file_manager.iter_download_packets(rel_path):
            try:
                self._send_control(cli, pkt)
            except Exception:
                break
