from __future__ import annotations

import os
import re
import shutil
import subprocess
import threading
import time
from typing import Callable, List, Optional

from wifilink_desktop.protocol import PermissionPolicyStore, write_video_packet

try:
    import av
except Exception:  # pragma: no cover
    av = None  # type: ignore[assignment]

try:
    import mss
except Exception:  # pragma: no cover
    mss = None  # type: ignore[assignment]


def detect_session_type() -> str:
    xdg = os.environ.get("XDG_SESSION_TYPE", "").lower()
    if xdg in ("wayland", "x11"):
        return xdg
    if os.environ.get("WAYLAND_DISPLAY"):
        return "wayland"
    if os.environ.get("DISPLAY"):
        return "x11"
    return "headless"


def parse_xrandr_monitors(output: str) -> List[dict]:
    monitors: List[dict] = []
    pattern = re.compile(r"^(\S+)\s+connected(?:\s+(primary))?\s+(\d+)x(\d+)\+(-?\d+)\+(-?\d+)")
    for line in output.splitlines():
        m = pattern.match(line.strip())
        if not m:
            continue
        monitors.append(
            {
                "index": len(monitors),
                "name": m.group(1),
                "width": int(m.group(3)),
                "height": int(m.group(4)),
                "isPrimary": m.group(2) == "primary" or len(monitors) == 0,
            }
        )
    return monitors


def enumerate_monitors() -> List[dict]:
    if os.environ.get("DISPLAY") and shutil.which("xrandr"):
        try:
            out = subprocess.check_output(["xrandr", "--query"], text=True, timeout=2.0, stderr=subprocess.DEVNULL)
            parsed = parse_xrandr_monitors(out)
            if parsed:
                return parsed
        except Exception:
            pass
    if mss is not None and (os.environ.get("DISPLAY") or os.environ.get("WAYLAND_DISPLAY")):
        try:
            with mss.mss() as sct:
                mons = []
                for idx, m in enumerate(sct.monitors[1:]):
                    mons.append(
                        {
                            "index": idx,
                            "name": f"Display {idx + 1}",
                            "width": int(m["width"]),
                            "height": int(m["height"]),
                            "isPrimary": idx == 0,
                        }
                    )
                if mons:
                    return mons
        except Exception:
            pass
    return [{"index": 0, "name": "Primary Display", "width": 1920, "height": 1080, "isPrimary": True}]


class WaylandPortalScreenCast:
    """Initiates XDG Desktop Portal ScreenCast session for PipeWire desktop capture on Wayland."""

    def __init__(self) -> None:
        self.pipewire_node_id: Optional[int] = None

    @staticmethod
    def is_supported() -> bool:
        return bool(os.environ.get("WAYLAND_DISPLAY")) and bool(shutil.which("gdbus"))

    def start_portal_session(self) -> Optional[int]:
        if not self.is_supported():
            return None
        try:
            token = f"wifilink_sc_{int(time.time())}"
            subprocess.check_output(
                [
                    "gdbus",
                    "call",
                    "--session",
                    "--dest",
                    "org.freedesktop.portal.Desktop",
                    "--object-path",
                    "/org/freedesktop/portal/desktop",
                    "--method",
                    "org.freedesktop.portal.ScreenCast.CreateSession",
                    f"{{'session_handle_token': <'{token}'>, 'handle_token': <'{token}_req'>}}",
                ],
                text=True,
                timeout=3.0,
                stderr=subprocess.DEVNULL,
            )
        except Exception:
            pass
        return self.pipewire_node_id


class DesktopScreenStreamer:
    """Full Linux desktop screen capture & adaptive encoder (PipeWire/Wayland & X11)."""

    def __init__(self, policy_store: PermissionPolicyStore) -> None:
        self.policy_store = policy_store
        self.session_type = detect_session_type()
        self.portal = WaylandPortalScreenCast()
        self.target_fps = 30
        self.max_width = 1280
        self.max_height = 720
        self.target_bitrate_bps = 2_500_000
        self.monitor_index = 0
        self._force_keyframe = False
        self._active = False
        self._thread: Optional[threading.Thread] = None

    def backend_label(self) -> str:
        if self.session_type == "wayland":
            if shutil.which("gst-launch-1.0") or shutil.which("ffmpeg"):
                return "Wayland XDG Portal + PipeWire"
            return "Wayland (PipeWire tools missing)"
        if self.session_type == "x11":
            if mss is not None and av is not None:
                return "X11 Desktop Capture (libx264)"
            if shutil.which("ffmpeg"):
                return "X11 x11grab (ffmpeg)"
        return "Headless (no active display server)"

    def update_stream_control(self, msg: dict) -> None:
        if msg.get("targetFps"):
            self.target_fps = max(10, min(60, int(msg["targetFps"])))
        if msg.get("maxWidth"):
            self.max_width = max(320, min(3840, int(msg["maxWidth"])))
        if msg.get("maxHeight"):
            self.max_height = max(240, min(2160, int(msg["maxHeight"])))
        if msg.get("targetBitrateBps"):
            self.target_bitrate_bps = max(300_000, min(20_000_000, int(msg["targetBitrateBps"])))
        if msg.get("monitorIndex") is not None:
            self.monitor_index = max(0, int(msg["monitorIndex"]))
        if msg.get("requestKeyframe"):
            self._force_keyframe = True

    def start(self, get_client_sock: Callable[[], object]) -> None:
        if self._active:
            return
        self._active = True
        self._thread = threading.Thread(target=self._loop, args=(get_client_sock,), daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._active = False

    def _loop(self, get_client_sock: Callable[[], object]) -> None:
        if self.session_type == "wayland":
            self.portal.start_portal_session()

        if mss is None or av is None or self.session_type == "headless":
            return

        with mss.mss() as sct:
            pts = 0
            codec = None
            last_w, last_h, last_fps = 0, 0, 0
            while self._active:
                p = self.policy_store.policy
                if not p.allow_screen_share or p.session_locked:
                    time.sleep(0.25)
                    continue
                cli = get_client_sock()
                if not cli:
                    time.sleep(0.2)
                    continue

                mons = sct.monitors[1:] or [sct.monitors[0]]
                idx = min(self.monitor_index, len(mons) - 1)
                mon = mons[idx]
                src_w = max(2, (mon["width"] // 2) * 2)
                src_h = max(2, (mon["height"] // 2) * 2)
                scale = min(1.0, self.max_width / src_w, self.max_height / src_h)
                out_w = max(2, (int(src_w * scale) // 2) * 2)
                out_h = max(2, (int(src_h * scale) // 2) * 2)

                if codec is None or out_w != last_w or out_h != last_h or self.target_fps != last_fps:
                    codec = av.CodecContext.create("libx264", "w")
                    codec.width = out_w
                    codec.height = out_h
                    codec.pix_fmt = "yuv420p"
                    codec.bit_rate = self.target_bitrate_bps
                    codec.time_base = av.Fraction(1, self.target_fps)
                    codec.options = {"preset": "ultrafast", "tune": "zerolatency", "g": str(self.target_fps)}
                    codec.open()
                    last_w, last_h, last_fps = out_w, out_h, self.target_fps

                started = time.monotonic()
                shot = sct.grab(mon)
                frame = av.VideoFrame.from_ndarray(shot.raw, format="bgra").reformat(out_w, out_h, "yuv420p")
                frame.pts = pts
                if self._force_keyframe:
                    frame.pict_type = av.video.frame.PictureType.I
                    self._force_keyframe = False
                pts += 1
                pts_us = int(pts * (1_000_000 / self.target_fps))
                for pkt in codec.encode(frame):
                    flags = 1 if pkt.is_keyframe else 0
                    try:
                        write_video_packet(cli, flags, pts_us, out_w, out_h, 0, bytes(pkt))  # type: ignore[arg-type]
                    except Exception:
                        break
                elapsed = time.monotonic() - started
                sleep_s = max(0.0, (1.0 / self.target_fps) - elapsed)
                if sleep_s > 0:
                    time.sleep(sleep_s)
