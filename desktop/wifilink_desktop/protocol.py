from __future__ import annotations

import base64
import datetime
import hashlib
import hmac
import json
import os
import secrets
import socket
import ssl
import struct
import time
import urllib.parse
import uuid
from dataclasses import dataclass, asdict
from pathlib import Path
from typing import Dict, Optional, Tuple

try:
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID
except ImportError:  # pragma: no cover
    x509 = None  # type: ignore[assignment]
    hashes = None  # type: ignore[assignment]
    serialization = None  # type: ignore[assignment]
    ec = None  # type: ignore[assignment]
    NameOID = None  # type: ignore[assignment]

WIRE_MAGIC = 0x574C
TYPE_CONTROL = 0x01
TYPE_VIDEO = 0x02
MAX_PACKET_BYTES = 8 * 1024 * 1024

TRUST_DURATIONS_MS = {
    "ONE_HOUR": 60 * 60 * 1000,
    "TWENTY_FOUR_HOURS": 24 * 60 * 60 * 1000,
    "SEVEN_DAYS": 7 * 24 * 60 * 60 * 1000,
    "UNTIL_REVOKED": None,
}


def compute_cert_fingerprint(cert_der: bytes) -> str:
    digest = hashlib.sha256(cert_der).hexdigest().upper()
    return ":".join(digest[i : i + 2] for i in range(0, len(digest), 2))


def generate_six_digit_pin() -> str:
    return f"{secrets.randbelow(1_000_000):06d}"


def constant_time_pin_equals(expected: str, candidate: Optional[str]) -> bool:
    if candidate is None or len(expected) != len(candidate):
        return False
    return hmac.compare_digest(expected.encode("utf-8"), candidate.encode("utf-8"))


def exponential_backoff_ms(attempt: int, initial_ms: int = 1000, max_ms: int = 30000) -> int:
    if attempt <= 1:
        return initial_ms
    delay = initial_ms * (2 ** (attempt - 1))
    return min(delay, max_ms)


def parse_pairing_qr(raw: str) -> Optional[Dict[str, object]]:
    raw = raw.strip()
    if not raw.startswith("wifilink://pair?"):
        return None
    parsed = urllib.parse.urlparse(raw)
    qs = urllib.parse.parse_qs(parsed.query)
    try:
        peer_id = qs["id"][0]
        host = qs["host"][0]
        port = int(qs["port"][0])
        fp = qs["fp"][0]
        pin = qs["pin"][0]
        name = qs.get("name", ["WiFiLink Device"])[0]
        plat = qs.get("plat", ["ANDROID_PHONE"])[0]
    except (KeyError, ValueError):
        return None
    if not (1 <= port <= 65535) or len(pin) != 6 or not pin.isdigit():
        return None
    return {
        "peerId": peer_id,
        "deviceName": name,
        "platform": plat,
        "host": host,
        "port": port,
        "fingerprint": fp,
        "pin": pin,
    }


def build_pairing_qr_uri(
    peer_id: str,
    device_name: str,
    host: str,
    port: int,
    fingerprint: str,
    pin: str,
) -> str:
    encoded_name = urllib.parse.quote(device_name, safe="")
    return (
        f"wifilink://pair?id={peer_id}&name={encoded_name}&plat=DESKTOP"
        f"&host={host}&port={port}&fp={fingerprint}&pin={pin}"
    )


@dataclass
class DesktopIdentity:
    peer_id: str
    cert_path: Path
    key_path: Path
    fingerprint: str
    private_key: object

    def sign_nonce(self, nonce: str) -> str:
        sig = self.private_key.sign(nonce.encode("utf-8"), ec.ECDSA(hashes.SHA256()))  # type: ignore[attr-defined]
        return base64.b64encode(sig).decode("ascii")


def load_or_create_identity(config_dir: Path) -> DesktopIdentity:
    config_dir.mkdir(parents=True, exist_ok=True)
    id_file = config_dir / "identity.json"
    cert_path = config_dir / "device_cert.pem"
    key_path = config_dir / "device_key.pem"

    if id_file.exists() and cert_path.exists() and key_path.exists():
        meta = json.loads(id_file.read_text(encoding="utf-8"))
        priv = serialization.load_pem_private_key(key_path.read_bytes(), password=None)
        cert = x509.load_pem_x509_certificate(cert_path.read_bytes())
        fp = compute_cert_fingerprint(cert.public_bytes(serialization.Encoding.DER))
        return DesktopIdentity(
            peer_id=meta["peer_id"],
            cert_path=cert_path,
            key_path=key_path,
            fingerprint=fp,
            private_key=priv,
        )

    peer_id = str(uuid.uuid4())
    priv = ec.generate_private_key(ec.SECP256R1())
    subject = issuer = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, f"WiFiLink-{peer_id[:12]}")])
    now = datetime.datetime.now(datetime.timezone.utc)
    cert = (
        x509.CertificateBuilder()
        .subject_name(subject)
        .issuer_name(issuer)
        .public_key(priv.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - datetime.timedelta(minutes=1))
        .not_valid_after(now + datetime.timedelta(days=3650))
        .sign(priv, hashes.SHA256())
    )

    key_path.write_bytes(
        priv.private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.PKCS8,
            encryption_algorithm=serialization.NoEncryption(),
        )
    )
    os.chmod(key_path, 0o600)
    cert_path.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    fp = compute_cert_fingerprint(cert.public_bytes(serialization.Encoding.DER))
    id_file.write_text(json.dumps({"peer_id": peer_id, "fingerprint": fp}, indent=2), encoding="utf-8")
    return DesktopIdentity(peer_id=peer_id, cert_path=cert_path, key_path=key_path, fingerprint=fp, private_key=priv)


@dataclass
class TrustedPeerRecord:
    peer_id: str
    device_name: str
    platform: str
    fingerprint: str
    host: str
    port: int
    duration_key: str
    trusted_at_ms: int
    expires_at_ms: Optional[int]
    is_revoked: bool = False


class LocalTrustStore:
    def __init__(self, path: Path) -> None:
        self.path = path
        self.peers: Dict[str, TrustedPeerRecord] = {}
        self._load()

    def _load(self) -> None:
        if not self.path.exists():
            return
        raw = json.loads(self.path.read_text(encoding="utf-8"))
        for item in raw:
            rec = TrustedPeerRecord(**item)
            self.peers[rec.peer_id] = rec

    def _save(self) -> None:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.path.write_text(
            json.dumps([asdict(p) for p in self.peers.values()], indent=2),
            encoding="utf-8",
        )

    def save_peer(
        self,
        peer_id: str,
        device_name: str,
        platform: str,
        fingerprint: str,
        host: str,
        port: int,
        duration_key: str,
        now_ms: Optional[int] = None,
    ) -> TrustedPeerRecord:
        now = now_ms if now_ms is not None else int(time.time() * 1000)
        ttl = TRUST_DURATIONS_MS.get(duration_key)
        expires = now + ttl if ttl is not None else None
        rec = TrustedPeerRecord(
            peer_id=peer_id,
            device_name=device_name,
            platform=platform,
            fingerprint=fingerprint,
            host=host,
            port=port,
            duration_key=duration_key,
            trusted_at_ms=now,
            expires_at_ms=expires,
            is_revoked=False,
        )
        self.peers[peer_id] = rec
        self._save()
        return rec

    def is_trusted_valid(self, peer_id: str, fingerprint: str, now_ms: Optional[int] = None) -> bool:
        rec = self.peers.get(peer_id)
        if not rec or rec.is_revoked:
            return False
        if rec.fingerprint.upper() != fingerprint.upper():
            return False
        now = now_ms if now_ms is not None else int(time.time() * 1000)
        if rec.expires_at_ms is not None and now >= rec.expires_at_ms:
            return False
        return True

    def revoke_peer(self, peer_id: str) -> None:
        if peer_id in self.peers:
            self.peers[peer_id].is_revoked = True
            self._save()

    def remove_peer(self, peer_id: str) -> None:
        if peer_id in self.peers:
            del self.peers[peer_id]
            self._save()

    def revoke_all(self) -> None:
        for rec in self.peers.values():
            rec.is_revoked = True
        self._save()


@dataclass
class PermissionPolicy:
    setup_completed: bool = False
    allow_screen_share: bool = False
    allow_remote_input: bool = False
    allow_file_access: bool = False
    allow_app_control: bool = False
    session_locked: bool = False

    def to_wire_status(self) -> dict:
        return {
            "type": "permission_policy_status",
            "allowScreenShare": self.allow_screen_share and not self.session_locked,
            "allowRemoteInput": self.allow_remote_input and not self.session_locked,
            "allowFileAccess": self.allow_file_access and not self.session_locked,
            "allowAppControl": self.allow_app_control and not self.session_locked,
            "sessionLocked": self.session_locked,
        }


class PermissionPolicyStore:
    """Explicit consent store for WiFiLink Desktop capabilities (opt-in by default)."""

    def __init__(self, path: Path) -> None:
        self.path = path
        self.policy = PermissionPolicy()
        self._load()

    def _load(self) -> None:
        if not self.path.exists():
            return
        try:
            data = json.loads(self.path.read_text(encoding="utf-8"))
            self.policy = PermissionPolicy(
                setup_completed=bool(data.get("setup_completed", False)),
                allow_screen_share=bool(data.get("allow_screen_share", False)),
                allow_remote_input=bool(data.get("allow_remote_input", False)),
                allow_file_access=bool(data.get("allow_file_access", False)),
                allow_app_control=bool(data.get("allow_app_control", False)),
                session_locked=bool(data.get("session_locked", False)),
            )
        except Exception:
            self.policy = PermissionPolicy()

    def save(self) -> None:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.path.write_text(json.dumps(asdict(self.policy), indent=2), encoding="utf-8")

    def apply_update(
        self,
        *,
        setup_completed: Optional[bool] = None,
        allow_screen_share: Optional[bool] = None,
        allow_remote_input: Optional[bool] = None,
        allow_file_access: Optional[bool] = None,
        allow_app_control: Optional[bool] = None,
        session_locked: Optional[bool] = None,
    ) -> PermissionPolicy:
        if setup_completed is not None:
            self.policy.setup_completed = setup_completed
        if allow_screen_share is not None:
            self.policy.allow_screen_share = allow_screen_share
        if allow_remote_input is not None:
            self.policy.allow_remote_input = allow_remote_input
        if allow_file_access is not None:
            self.policy.allow_file_access = allow_file_access
        if allow_app_control is not None:
            self.policy.allow_app_control = allow_app_control
        if session_locked is not None:
            self.policy.session_locked = session_locked
        self.save()
        return self.policy


def write_control_packet(sock: socket.socket, payload: dict) -> None:
    raw = json.dumps(payload, separators=(",", ":")).encode("utf-8")
    header = struct.pack(">HBI", WIRE_MAGIC, TYPE_CONTROL, len(raw))
    sock.sendall(header + raw)


def write_video_packet(
    sock: socket.socket,
    flags: int,
    pts_us: int,
    width: int,
    height: int,
    rotation: int,
    nal_bytes: bytes,
) -> None:
    header = struct.pack(">HBIQHHBI", WIRE_MAGIC, TYPE_VIDEO, flags, pts_us, width, height, rotation, len(nal_bytes))
    sock.sendall(header + nal_bytes)


def _recv_exact(sock: socket.socket, n: int) -> bytes:
    buf = bytearray()
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise EOFError("Socket closed")
        buf.extend(chunk)
    return bytes(buf)


def read_wire_packet(sock: socket.socket) -> Tuple[str, object]:
    magic, pkt_type = struct.unpack(">HB", _recv_exact(sock, 3))
    if magic != WIRE_MAGIC:
        raise ValueError(f"Invalid magic {magic:#x}")
    if pkt_type == TYPE_CONTROL:
        (length,) = struct.unpack(">I", _recv_exact(sock, 4))
        if length <= 0 or length > MAX_PACKET_BYTES:
            raise ValueError(f"Invalid control packet size {length}")
        data = _recv_exact(sock, length)
        return ("control", json.loads(data.decode("utf-8")))
    if pkt_type == TYPE_VIDEO:
        flags, pts_us, width, height, rotation, length = struct.unpack(">IQHHBI", _recv_exact(sock, 21))
        if length < 0 or length > MAX_PACKET_BYTES:
            raise ValueError(f"Invalid video packet size {length}")
        data = _recv_exact(sock, length)
        return ("video", {"flags": flags, "ptsUs": pts_us, "width": width, "height": height, "rotation": rotation, "data": data})
    raise EOFError(f"Unknown wire packet type {pkt_type}")


def verify_ecdsa_signature(cert_der: bytes, nonce: str, signature_b64: str) -> bool:
    try:
        cert = x509.load_der_x509_certificate(cert_der)
        sig = base64.b64decode(signature_b64)
        cert.public_key().verify(sig, nonce.encode("utf-8"), ec.ECDSA(hashes.SHA256()))
        return True
    except Exception:
        return False


def create_server_ssl_context(identity: DesktopIdentity) -> ssl.SSLContext:
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain(certfile=str(identity.cert_path), keyfile=str(identity.key_path))
    ctx.verify_mode = ssl.CERT_OPTIONAL
    return ctx


def create_client_ssl_context(identity: DesktopIdentity) -> ssl.SSLContext:
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain(certfile=str(identity.cert_path), keyfile=str(identity.key_path))
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    return ctx
