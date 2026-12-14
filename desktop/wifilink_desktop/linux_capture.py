from __future__ import annotations

import os
import re
import shutil
import subprocess
import threading
import time
from typing import Callable, List, Optional, Tuple

from wifilink_desktop.protocol import PermissionPolicyStore, write_video_packet

try:
    import av
except Exception:  # pragma: no cover
    av = None  # type: ignore[assignment]

try:
    import mss
except Exception:  # pragma: no cover
    mss = None  # type: ignore[assignment]

try:
    import gi

    gi.require_version("Gio", "2.0")
    gi.require_version("GLib", "2.0")
    from gi.repository import Gio, GLib  # type: ignore[import-not-found]
except Exception:  # pragma: no cover
    Gio = None  # type: ignore[assignment]
    GLib = None  # type: ignore[assignment]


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
                "x": int(m.group(5)),
                "y": int(m.group(6)),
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
                            "x": int(m.get("left", 0)),
                            "y": int(m.get("top", 0)),
                            "isPrimary": idx == 0,
                        }
                    )
                if mons:
                    return mons
        except Exception:
            pass
    return [{"index": 0, "name": "Primary Display", "width": 1920, "height": 1080, "x": 0, "y": 0, "isPrimary": True}]


def split_annexb_access_units(buffer: bytearray) -> Tuple[List[bytes], bytearray]:
    """Splits an H.264 Annex-B byte stream into complete frame payloads (IDR/non-IDR slices)."""
    start_codes: List[int] = []
    i = 0
    n = len(buffer)
    while i <= n - 4:
        if buffer[i] == 0 and buffer[i + 1] == 0:
            if buffer[i + 2] == 1:
                start_codes.append(i)
                i += 3
                continue
            if buffer[i + 2] == 0 and buffer[i + 3] == 1:
                start_codes.append(i)
                i += 4
                continue
        i += 1
    if len(start_codes) < 2:
        return [], buffer

    frames: List[bytes] = []
    current_au = bytearray()
    consumed_until = 0
    for idx in range(len(start_codes) - 1):
        nal_start = start_codes[idx]
        nal_end = start_codes[idx + 1]
        sc_len = 4 if buffer[nal_start : nal_start + 4] == b"\x00\x00\x00\x01" else 3
        nal_header = buffer[nal_start + sc_len] & 0x1F
        current_au.extend(buffer[nal_start:nal_end])
        if nal_header in (1, 5):  # coded slice non-IDR or IDR
            frames.append(bytes(current_au))
            current_au.clear()
            consumed_until = nal_end
    remainder = bytearray(current_au)
    remainder.extend(buffer[start_codes[-1] :])
    if consumed_until == 0 and not frames:
        return [], buffer
    return frames, remainder


def is_h264_keyframe(au_bytes: bytes) -> bool:
    idx = 0
    limit = len(au_bytes) - 4
    while idx <= limit:
        if au_bytes[idx] == 0 and au_bytes[idx + 1] == 0:
            if au_bytes[idx + 2] == 1:
                if (au_bytes[idx + 3] & 0x1F) == 5:
                    return True
                idx += 3
                continue
            if au_bytes[idx + 2] == 0 and au_bytes[idx + 3] == 1 and idx + 4 < len(au_bytes):
                if (au_bytes[idx + 4] & 0x1F) == 5:
                    return True
                idx += 4
                continue
        idx += 1
    return False


class WaylandPortalScreenCast:
    """Full XDG Desktop Portal ScreenCast session negotiating PipeWire node IDs for Wayland."""

    PORTAL_BUS = "org.freedesktop.portal.Desktop"
    PORTAL_PATH = "/org/freedesktop/portal/desktop"
    SCREENCAST_IFACE = "org.freedesktop.portal.ScreenCast"
    REQUEST_IFACE = "org.freedesktop.portal.Request"

    def __init__(self) -> None:
        self.pipewire_node_ids: List[int] = []
        self.pipewire_node_id: Optional[int] = None
        self.session_handle: Optional[str] = None
        self.last_error: Optional[str] = None

    @staticmethod
    def is_supported() -> bool:
        return bool(os.environ.get("WAYLAND_DISPLAY")) and (Gio is not None or bool(shutil.which("gdbus")))

    def _portal_call_sync(self, bus: object, method: str, params: object, token: str, timeout_ms: int = 20000) -> Optional[Tuple[int, dict]]:
        if Gio is None or GLib is None:
            return None
        unique = bus.get_unique_name().lstrip(":").replace(".", "_")
        req_path = f"/org/freedesktop/portal/desktop/request/{unique}/{token}"
        loop = GLib.MainLoop()
        result_box: dict = {}

        def on_response(_conn, _sender, _path, _iface, _signal, parameters, *_args):
            code, results = parameters.unpack()
            result_box["code"] = int(code)
            result_box["results"] = dict(results)
            loop.quit()

        sub_id = bus.signal_subscribe(
            self.PORTAL_BUS,
            self.REQUEST_IFACE,
            "Response",
            req_path,
            None,
            Gio.DBusSignalFlags.NO_MATCH_RULE,
            on_response,
            None,
        )
        timed_out_id = GLib.timeout_add(timeout_ms, loop.quit)
        try:
            bus.call_sync(
                self.PORTAL_BUS,
                self.PORTAL_PATH,
                self.SCREENCAST_IFACE,
                method,
                params,
                None,
                Gio.DBusCallFlags.NONE,
                -1,
                None,
            )
            loop.run()
        except Exception as exc:
            self.last_error = str(exc)
            return None
        finally:
            GLib.source_remove(timed_out_id)
            bus.signal_unsubscribe(sub_id)

        if "code" not in result_box:
            return None
        return result_box["code"], result_box["results"]

    def start_portal_session(self) -> Optional[int]:
        if self.pipewire_node_id is not None:
            return self.pipewire_node_id
        if not self.is_supported():
            return None

        if Gio is not None and GLib is not None:
            try:
                bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
                nonce = int(time.time() * 1000)
                t1 = f"wl_req_{nonce}_1"
                resp = self._portal_call_sync(
                    bus,
                    "CreateSession",
                    GLib.Variant(
                        "(a{sv})",
                        ({
                            "handle_token": GLib.Variant("s", t1),
                            "session_handle_token": GLib.Variant("s", f"wl_sess_{nonce}"),
                        },),
                    ),
                    t1,
                )
                if not resp or resp[0] != 0:
                    return None
                sess = str(resp[1].get("session_handle", ""))
                if not sess:
                    return None
                self.session_handle = sess

                t2 = f"wl_req_{nonce}_2"
                sel = self._portal_call_sync(
                    bus,
                    "SelectSources",
                    GLib.Variant(
                        "(oa{sv})",
                        (
                            sess,
                            {
                                "handle_token": GLib.Variant("s", t2),
                                "types": GLib.Variant("u", 1),  # 1 = MONITOR (full desktop)
                                "multiple": GLib.Variant("b", True),
                                "cursor_mode": GLib.Variant("u", 2),  # 2 = embedded cursor
                            },
                        ),
                    ),
                    t2,
                )
                if not sel or sel[0] != 0:
                    return None

                t3 = f"wl_req_{nonce}_3"
                started = self._portal_call_sync(
                    bus,
                    "Start",
                    GLib.Variant("(osa{sv})", (sess, "", {"handle_token": GLib.Variant("s", t3)})),
                    t3,
                    timeout_ms=45000,
                )
                if not started or started[0] != 0:
                    return None
                streams = started[1].get("streams", [])
                node_ids = [int(item[0]) for item in streams if item]
                if node_ids:
                    self.pipewire_node_ids = node_ids
                    self.pipewire_node_id = node_ids[0]
                    return self.pipewire_node_id
            except Exception as exc:
                self.last_error = str(exc)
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
        self.adaptive_bitrate_bps = 2_500_000
        self.monitor_index = 0
        self._force_keyframe = False
        self._active = False
        self._thread: Optional[threading.Thread] = None
        self._subproc: Optional[subprocess.Popen] = None

    def backend_label(self) -> str:
        if self.session_type == "wayland":
            if shutil.which("gst-launch-1.0"):
                return "Wayland XDG Portal + PipeWire (GStreamer)"
            if shutil.which("ffmpeg"):
                return "Wayland XDG Portal + PipeWire (FFmpeg)"
            return "Wayland (PipeWire runtime missing)"
        if self.session_type == "x11":
            if mss is not None and av is not None:
                return "X11 Desktop Capture (libx264)"
            if shutil.which("ffmpeg"):
                return "X11 Desktop Capture (ffmpeg x11grab)"
        return "Headless (no active display server)"

    def compute_adaptive_target(self, send_latency_ms: float) -> int:
        """Dynamically tunes bitrate for network speed while respecting configured ceiling."""
        if send_latency_ms > 90.0:
            self.adaptive_bitrate_bps = max(450_000, int(self.adaptive_bitrate_bps * 0.8))
        elif send_latency_ms < 22.0:
            self.adaptive_bitrate_bps = min(self.target_bitrate_bps, int(self.adaptive_bitrate_bps * 1.12))
        return self.adaptive_bitrate_bps

    def update_stream_control(self, msg: dict) -> None:
        if msg.get("targetFps"):
            self.target_fps = max(10, min(60, int(msg["targetFps"])))
        if msg.get("maxWidth"):
            self.max_width = max(320, min(3840, int(msg["maxWidth"])))
        if msg.get("maxHeight"):
            self.max_height = max(240, min(2160, int(msg["maxHeight"])))
        if msg.get("targetBitrateBps"):
            self.target_bitrate_bps = max(300_000, min(20_000_000, int(msg["targetBitrateBps"])))
            self.adaptive_bitrate_bps = self.target_bitrate_bps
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
        proc = self._subproc
        if proc and proc.poll() is None:
            try:
                proc.terminate()
            except Exception:
                pass

    def _loop(self, get_client_sock: Callable[[], object]) -> None:
        if self.session_type == "headless":
            return

        if self.session_type == "wayland":
            self._run_wayland_pipewire_loop(get_client_sock)
            return

        if mss is not None and av is not None:
            self._run_x11_mss_loop(get_client_sock)
        elif shutil.which("ffmpeg") and os.environ.get("DISPLAY"):
            self._run_ffmpeg_x11grab_loop(get_client_sock)

    def _run_wayland_pipewire_loop(self, get_client_sock: Callable[[], object]) -> None:
        while self._active:
            p = self.policy_store.policy
            cli = get_client_sock()
            if not p.allow_screen_share or p.session_locked or not cli:
                time.sleep(0.25)
                continue
            node_id = self.portal.start_portal_session()
            if node_id is None:
                if os.environ.get("DISPLAY") and shutil.which("ffmpeg"):
                    self._run_ffmpeg_x11grab_loop(get_client_sock)
                    return
                time.sleep(1.5)
                continue
            if self.portal.pipewire_node_ids:
                idx = min(self.monitor_index, len(self.portal.pipewire_node_ids) - 1)
                node_id = self.portal.pipewire_node_ids[idx]
            if not shutil.which("gst-launch-1.0"):
                time.sleep(1.0)
                continue
            kbps = max(400, self.adaptive_bitrate_bps // 1000)
            cmd = [
                "gst-launch-1.0",
                "-q",
                "pipewiresrc",
                f"path={node_id}",
                "do-timestamp=true",
                "!",
                "videoconvert",
                "!",
                "videoscale",
                "!",
                f"video/x-raw,format=I420,framerate={self.target_fps}/1",
                "!",
                "x264enc",
                "tune=zerolatency",
                "speed-preset=ultrafast",
                f"bitrate={kbps}",
                f"key-int-max={self.target_fps}",
                "!",
                "video/x-h264,stream-format=byte-stream,alignment=au",
                "!",
                "fdsink",
                "fd=1",
            ]
            self._stream_h264_subprocess(cmd, self.max_width, self.max_height, get_client_sock)

    def _run_ffmpeg_x11grab_loop(self, get_client_sock: Callable[[], object]) -> None:
        while self._active:
            p = self.policy_store.policy
            cli = get_client_sock()
            if not p.allow_screen_share or p.session_locked or not cli:
                time.sleep(0.25)
                continue
            mons = enumerate_monitors()
            mon = mons[min(self.monitor_index, len(mons) - 1)]
            src_w = max(2, (int(mon["width"]) // 2) * 2)
            src_h = max(2, (int(mon["height"]) // 2) * 2)
            scale = min(1.0, self.max_width / src_w, self.max_height / src_h)
            out_w = max(2, (int(src_w * scale) // 2) * 2)
            out_h = max(2, (int(src_h * scale) // 2) * 2)
            disp = os.environ.get("DISPLAY", ":0")
            ox = int(mon.get("x", 0))
            oy = int(mon.get("y", 0))
            cmd = [
                "ffmpeg",
                "-loglevel",
                "error",
                "-f",
                "x11grab",
                "-framerate",
                str(self.target_fps),
                "-video_size",
                f"{src_w}x{src_h}",
                "-i",
                f"{disp}+{ox},{oy}",
                "-vf",
                f"scale={out_w}:{out_h}",
                "-c:v",
                "libx264",
                "-preset",
                "ultrafast",
                "-tune",
                "zerolatency",
                "-pix_fmt",
                "yuv420p",
                "-b:v",
                str(self.adaptive_bitrate_bps),
                "-g",
                str(self.target_fps),
                "-f",
                "h264",
                "pipe:1",
            ]
            self._stream_h264_subprocess(cmd, out_w, out_h, get_client_sock)

    def _stream_h264_subprocess(
        self,
        cmd: List[str],
        out_w: int,
        out_h: int,
        get_client_sock: Callable[[], object],
    ) -> None:
        proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        self._subproc = proc
        buf = bytearray()
        pts = 0
        start_fps = self.target_fps
        start_mon = self.monitor_index
        try:
            assert proc.stdout is not None
            while self._active and proc.poll() is None:
                p = self.policy_store.policy
                cli = get_client_sock()
                if not p.allow_screen_share or p.session_locked or not cli:
                    break
                if self.target_fps != start_fps or self.monitor_index != start_mon:
                    break
                chunk = proc.stdout.read(16384)
                if not chunk:
                    break
                buf.extend(chunk)
                frames, buf = split_annexb_access_units(buf)
                for au in frames:
                    pts += 1
                    pts_us = int(pts * (1_000_000 / self.target_fps))
                    flags = 1 if is_h264_keyframe(au) else 0
                    t0 = time.monotonic()
                    try:
                        write_video_packet(cli, flags, pts_us, out_w, out_h, 0, au)  # type: ignore[arg-type]
                        self.compute_adaptive_target((time.monotonic() - t0) * 1000.0)
                    except Exception:
                        return
        finally:
            try:
                proc.terminate()
                proc.wait(timeout=1.5)
            except Exception:
                pass
            self._subproc = None

    def _run_x11_mss_loop(self, get_client_sock: Callable[[], object]) -> None:
        assert mss is not None and av is not None
        with mss.mss() as sct:
            pts = 0
            codec = None
            last_w, last_h, last_fps, last_bitrate = 0, 0, 0, 0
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

                if (
                    codec is None
                    or out_w != last_w
                    or out_h != last_h
                    or self.target_fps != last_fps
                    or abs(self.adaptive_bitrate_bps - last_bitrate) > 350_000
                ):
                    codec = av.CodecContext.create("libx264", "w")
                    codec.width = out_w
                    codec.height = out_h
                    codec.pix_fmt = "yuv420p"
                    codec.bit_rate = self.adaptive_bitrate_bps
                    codec.time_base = av.Fraction(1, self.target_fps)
                    codec.options = {"preset": "ultrafast", "tune": "zerolatency", "g": str(self.target_fps)}
                    codec.open()
                    last_w, last_h, last_fps, last_bitrate = out_w, out_h, self.target_fps, self.adaptive_bitrate_bps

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
                    t0 = time.monotonic()
                    try:
                        write_video_packet(cli, flags, pts_us, out_w, out_h, 0, bytes(pkt))  # type: ignore[arg-type]
                        self.compute_adaptive_target((time.monotonic() - t0) * 1000.0)
                    except Exception:
                        break
                elapsed = time.monotonic() - started
                sleep_s = max(0.0, (1.0 / self.target_fps) - elapsed)
                if sleep_s > 0:
                    time.sleep(sleep_s)
