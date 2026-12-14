from __future__ import annotations

import json
import socket
import ssl
import threading
import time
from dataclasses import dataclass, asdict
from pathlib import Path
from typing import Callable, Optional

from wifilink_desktop.protocol import DesktopIdentity, exponential_backoff_ms, read_wire_packet, write_control_packet


@dataclass
class RelayConfig:
    enabled: bool = False
    endpoint_host: str = ""
    endpoint_port: int = 443
    room_token: str = ""

    def is_valid(self) -> bool:
        return bool(self.enabled and self.endpoint_host.strip() and len(self.room_token.strip()) >= 8 and 1 <= self.endpoint_port <= 65535)


class RelayConfigStore:
    def __init__(self, path: Path) -> None:
        self.path = path
        self.config = RelayConfig()
        self._load()

    def _load(self) -> None:
        if not self.path.exists():
            return
        try:
            data = json.loads(self.path.read_text(encoding="utf-8"))
            self.config = RelayConfig(
                enabled=bool(data.get("enabled", False)),
                endpoint_host=str(data.get("endpoint_host", "")),
                endpoint_port=int(data.get("endpoint_port", 443)),
                room_token=str(data.get("room_token", "")),
            )
        except Exception:
            self.config = RelayConfig()

    def save(self, cfg: RelayConfig) -> None:
        self.config = cfg
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.path.write_text(json.dumps(asdict(cfg), indent=2), encoding="utf-8")


class EncryptedRelayTunnel:
    """Optional authenticated TLS relay fallback for remote access when direct LAN is unreachable."""

    def __init__(self, identity: DesktopIdentity, store: RelayConfigStore) -> None:
        self.identity = identity
        self.store = store
        self._running = False
        self._sock: Optional[ssl.SSLSocket] = None
        self.status = "Relay disabled (LAN only)"

    def start(self, on_status: Optional[Callable[[str], None]] = None) -> None:
        if not self.store.config.is_valid() or self._running:
            self.status = "Relay disabled or missing pairing token"
            if on_status:
                on_status(self.status)
            return
        self._running = True
        threading.Thread(target=self._run, args=(on_status,), daemon=True).start()

    def stop(self) -> None:
        self._running = False
        if self._sock:
            try:
                self._sock.close()
            except Exception:
                pass
            self._sock = None
        self.status = "Relay disconnected"

    def _run(self, on_status: Optional[Callable[[str], None]]) -> None:
        attempt = 1
        while self._running and self.store.config.is_valid():
            cfg = self.store.config
            try:
                ctx = ssl.create_default_context()
                ctx.minimum_version = ssl.TLSVersion.TLSv1_2
                raw = socket.create_connection((cfg.endpoint_host.strip(), cfg.endpoint_port), timeout=8)
                sock = ctx.wrap_socket(raw, server_hostname=cfg.endpoint_host.strip())
                self._sock = sock
                write_control_packet(
                    sock,
                    {
                        "type": "relay_register",
                        "peerId": self.identity.peer_id,
                        "fingerprint": self.identity.fingerprint,
                        "roomToken": cfg.room_token.strip(),
                    },
                )
                self.status = f"Authenticated relay active ({cfg.endpoint_host}:{cfg.endpoint_port})"
                if on_status:
                    on_status(self.status)
                attempt = 1
                while self._running:
                    kind, msg = read_wire_packet(sock)
                    if kind == "control" and isinstance(msg, dict) and msg.get("type") == "ping":
                        write_control_packet(sock, {"type": "pong", "seq": msg.get("seq", 0), "echoedSentAtMs": msg.get("sentAtMs", 0)})
            except Exception as exc:
                self.status = f"Relay reconnecting: {exc}"
                if on_status:
                    on_status(self.status)
                delay = exponential_backoff_ms(attempt) / 1000.0
                attempt += 1
                time.sleep(delay)
