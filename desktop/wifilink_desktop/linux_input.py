from __future__ import annotations

import ctypes
import ctypes.util
import os
import shutil
import subprocess
import time
from typing import Dict, Optional, Tuple

from wifilink_desktop.protocol import PermissionPolicyStore

try:
    from pynput import keyboard as pynput_kb
    from pynput import mouse as pynput_mouse
except Exception:  # pragma: no cover
    pynput_kb = None  # type: ignore[assignment]
    pynput_mouse = None  # type: ignore[assignment]


# Map Android KeyEvent keycodes / wire codes used by WiFiLink Android to X11 keysym names
ANDROID_TO_X11_KEYSYM: Dict[int, str] = {
    4: "Escape",
    61: "Tab",
    62: "space",
    66: "Return",
    67: "BackSpace",
    111: "Escape",
    112: "Delete",
    113: "Control_L",
    114: "Control_R",
    57: "Alt_L",
    58: "Alt_R",
    59: "Shift_L",
    60: "Shift_R",
    117: "Super_L",
    118: "Super_R",
    19: "Up",
    20: "Down",
    21: "Left",
    22: "Right",
    122: "Home",
    123: "End",
    92: "Prior",
    93: "Next",
    131: "F1",
    132: "F2",
    133: "F3",
    134: "F4",
    135: "F5",
    136: "F6",
    137: "F7",
    138: "F8",
    139: "F9",
    140: "F10",
    141: "F11",
    142: "F12",
}
for _idx, _ch in enumerate("abcdefghijklmnopqrstuvwxyz", start=29):
    ANDROID_TO_X11_KEYSYM[_idx] = _ch
for _idx, _ch in enumerate("0123456789", start=7):
    ANDROID_TO_X11_KEYSYM[_idx] = _ch


class X11XTestBackend:
    """Real X11 desktop mouse & keyboard injection using libX11 + libXtst."""

    name = "X11 XTest (libXtst)"

    def __init__(self) -> None:
        self.display = None
        self.x11 = None
        self.xtst = None
        if os.environ.get("DISPLAY"):
            self._init_libs()

    def _init_libs(self) -> None:
        x11_name = ctypes.util.find_library("X11") or "libX11.so.6"
        xtst_name = ctypes.util.find_library("Xtst") or "libXtst.so.6"
        try:
            x11 = ctypes.CDLL(x11_name)
            xtst = ctypes.CDLL(xtst_name)
            x11.XOpenDisplay.restype = ctypes.c_void_p
            x11.XOpenDisplay.argtypes = [ctypes.c_char_p]
            x11.XDefaultScreen.argtypes = [ctypes.c_void_p]
            x11.XDisplayWidth.argtypes = [ctypes.c_void_p, ctypes.c_int]
            x11.XDisplayHeight.argtypes = [ctypes.c_void_p, ctypes.c_int]
            x11.XStringToKeysym.argtypes = [ctypes.c_char_p]
            x11.XStringToKeysym.restype = ctypes.c_ulong
            x11.XKeysymToKeycode.argtypes = [ctypes.c_void_p, ctypes.c_ulong]
            x11.XKeysymToKeycode.restype = ctypes.c_uint
            x11.XFlush.argtypes = [ctypes.c_void_p]

            xtst.XTestFakeMotionEvent.argtypes = [ctypes.c_void_p, ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_ulong]
            xtst.XTestFakeButtonEvent.argtypes = [ctypes.c_void_p, ctypes.c_uint, ctypes.c_int, ctypes.c_ulong]
            xtst.XTestFakeKeyEvent.argtypes = [ctypes.c_void_p, ctypes.c_uint, ctypes.c_int, ctypes.c_ulong]

            disp = x11.XOpenDisplay(None)
            if disp:
                self.x11 = x11
                self.xtst = xtst
                self.display = disp
        except Exception:
            self.display = None

    @property
    def available(self) -> bool:
        return self.display is not None

    def screen_size(self) -> Tuple[int, int]:
        if not self.display:
            return 1920, 1080
        scr = self.x11.XDefaultScreen(self.display)
        return max(1, int(self.x11.XDisplayWidth(self.display, scr))), max(1, int(self.x11.XDisplayHeight(self.display, scr)))

    def move_abs(self, x_norm: float, y_norm: float) -> None:
        if not self.display:
            return
        w, h = self.screen_size()
        px = max(0, min(w - 1, int(x_norm * w)))
        py = max(0, min(h - 1, int(y_norm * h)))
        self.xtst.XTestFakeMotionEvent(self.display, -1, px, py, 0)
        self.x11.XFlush(self.display)

    def button_event(self, button: int, is_press: bool) -> None:
        if not self.display:
            return
        x_btn = 3 if button == 2 else (2 if button == 3 else button)
        self.xtst.XTestFakeButtonEvent(self.display, x_btn, 1 if is_press else 0, 0)
        self.x11.XFlush(self.display)

    def key_event(self, key_code: int, action: str) -> None:
        if not self.display:
            return
        sym_name = ANDROID_TO_X11_KEYSYM.get(key_code)
        if not sym_name:
            return
        keysym = self.x11.XStringToKeysym(sym_name.encode("ascii"))
        if not keysym:
            return
        xkeycode = self.x11.XKeysymToKeycode(self.display, keysym)
        if not xkeycode:
            return
        if action in ("DOWN", "LONG_PRESS"):
            self.xtst.XTestFakeKeyEvent(self.display, xkeycode, 1, 0)
        if action == "UP":
            self.xtst.XTestFakeKeyEvent(self.display, xkeycode, 0, 0)
        elif action == "LONG_PRESS":
            self.xtst.XTestFakeKeyEvent(self.display, xkeycode, 0, 0)
        self.x11.XFlush(self.display)


class WaylandRemoteDesktopBackend:
    """Wayland XDG Desktop Portal RemoteDesktop backend via Gio/gdbus."""

    name = "Wayland XDG Portal RemoteDesktop"

    def __init__(self) -> None:
        self.session_handle: Optional[str] = None
        self._has_wayland = bool(os.environ.get("WAYLAND_DISPLAY"))
        self._has_gdbus = bool(shutil.which("gdbus"))

    @property
    def available(self) -> bool:
        return self._has_wayland and self._has_gdbus

    def ensure_session(self) -> Optional[str]:
        if self.session_handle or not self.available:
            return self.session_handle
        try:
            token = f"wifilink_rd_{int(time.time())}"
            out = subprocess.check_output(
                [
                    "gdbus",
                    "call",
                    "--session",
                    "--dest",
                    "org.freedesktop.portal.Desktop",
                    "--object-path",
                    "/org/freedesktop/portal/desktop",
                    "--method",
                    "org.freedesktop.portal.RemoteDesktop.CreateSession",
                    f"{{'session_handle_token': <'{token}'>, 'handle_token': <'{token}_req'>}}",
                ],
                text=True,
                timeout=3.0,
                stderr=subprocess.DEVNULL,
            )
            if "/org/freedesktop/portal/desktop/session/" in out:
                self.session_handle = token
        except Exception:
            pass
        return self.session_handle


class LinuxInputDispatcher:
    """Dispatches authorized remote mouse and keyboard events to the real Linux desktop."""

    def __init__(self, policy_store: PermissionPolicyStore) -> None:
        self.policy_store = policy_store
        self.x11_backend = X11XTestBackend()
        self.wayland_backend = WaylandRemoteDesktopBackend()
        self._pynput_mouse = None
        self._pynput_kb = None
        if os.environ.get("DISPLAY") or os.environ.get("WAYLAND_DISPLAY"):
            try:
                if pynput_mouse and pynput_kb:
                    self._pynput_mouse = pynput_mouse.Controller()
                    self._pynput_kb = pynput_kb.Controller()
            except Exception:
                pass

    def backend_label(self) -> str:
        if self.wayland_backend.available:
            return self.wayland_backend.name
        if self.x11_backend.available:
            return self.x11_backend.name
        if self._pynput_mouse is not None:
            return "pynput Desktop Controller"
        return "Headless (no active X11/Wayland display)"

    def is_authorized(self) -> bool:
        p = self.policy_store.policy
        return bool(p.allow_remote_input and not p.session_locked)

    def handle_command(self, msg: dict) -> bool:
        if not self.is_authorized():
            return False

        t = msg.get("type")
        if t == "input_move":
            x = float(msg.get("xNorm", 0.5))
            y = float(msg.get("yNorm", 0.5))
            if self.x11_backend.available:
                self.x11_backend.move_abs(x, y)
            elif self._pynput_mouse is not None:
                w, h = self.x11_backend.screen_size()
                self._pynput_mouse.position = (int(x * w), int(y * h))
            return True

        if t == "input_tap":
            x = float(msg.get("xNorm", 0.5))
            y = float(msg.get("yNorm", 0.5))
            btn = int(msg.get("button", 1))
            clicks = max(1, int(msg.get("clickCount", 1)))
            if self.x11_backend.available:
                self.x11_backend.move_abs(x, y)
                for _ in range(clicks):
                    self.x11_backend.button_event(btn, True)
                    time.sleep(0.015)
                    self.x11_backend.button_event(btn, False)
                    if clicks > 1:
                        time.sleep(0.05)
            elif self._pynput_mouse is not None:
                w, h = self.x11_backend.screen_size()
                self._pynput_mouse.position = (int(x * w), int(y * h))
                target_btn = pynput_mouse.Button.right if btn == 2 else pynput_mouse.Button.left
                self._pynput_mouse.click(target_btn, clicks)
            return True

        if t == "input_drag":
            sx = float(msg.get("startXNorm", 0.5))
            sy = float(msg.get("startYNorm", 0.5))
            ex = float(msg.get("endXNorm", sx))
            ey = float(msg.get("endYNorm", sy))
            if self.x11_backend.available:
                self.x11_backend.move_abs(sx, sy)
                self.x11_backend.button_event(1, True)
                time.sleep(0.03)
                self.x11_backend.move_abs(ex, ey)
                self.x11_backend.button_event(1, False)
            elif self._pynput_mouse is not None:
                w, h = self.x11_backend.screen_size()
                self._pynput_mouse.position = (int(sx * w), int(sy * h))
                self._pynput_mouse.press(pynput_mouse.Button.left)
                time.sleep(0.03)
                self._pynput_mouse.position = (int(ex * w), int(ey * h))
                self._pynput_mouse.release(pynput_mouse.Button.left)
            return True

        if t == "input_scroll":
            dx = float(msg.get("deltaXNorm", 0.0))
            dy = float(msg.get("deltaYNorm", 0.0))
            if self.x11_backend.available:
                if abs(dy) > 0.001:
                    btn = 4 if dy > 0 else 5
                    steps = max(1, min(8, int(abs(dy) * 12) or 1))
                    for _ in range(steps):
                        self.x11_backend.button_event(btn, True)
                        self.x11_backend.button_event(btn, False)
                if abs(dx) > 0.001:
                    btn = 6 if dx < 0 else 7
                    steps = max(1, min(6, int(abs(dx) * 10) or 1))
                    for _ in range(steps):
                        self.x11_backend.button_event(btn, True)
                        self.x11_backend.button_event(btn, False)
            elif self._pynput_mouse is not None:
                self._pynput_mouse.scroll(dx * 10, dy * 10)
            return True

        if t == "input_key":
            key_code = int(msg.get("keyCode", 0))
            action = str(msg.get("action", "DOWN"))
            if self.x11_backend.available:
                self.x11_backend.key_event(key_code, action)
            return True

        if t == "input_text":
            txt = str(msg.get("text", ""))
            if txt and self._pynput_kb is not None:
                self._pynput_kb.type(txt)
            elif txt and shutil.which("xdotool"):
                subprocess.Popen(["xdotool", "type", "--clearmodifiers", "--", txt])
            return True

        if t == "input_system_action":
            self._handle_system_action(str(msg.get("action", "")))
            return True

        return False

    def _handle_system_action(self, action: str) -> None:
        if action == "VOLUME_UP" and shutil.which("pactl"):
            subprocess.Popen(["pactl", "set-sink-volume", "@DEFAULT_SINK@", "+5%"])
        elif action == "VOLUME_DOWN" and shutil.which("pactl"):
            subprocess.Popen(["pactl", "set-sink-volume", "@DEFAULT_SINK@", "-5%"])
        elif action == "VOLUME_MUTE" and shutil.which("pactl"):
            subprocess.Popen(["pactl", "set-sink-mute", "@DEFAULT_SINK@", "toggle"])
        elif action == "LOCK_SCREEN" and shutil.which("loginctl"):
            subprocess.Popen(["loginctl", "lock-session"])
        elif action == "BACK" and self.x11_backend.available:
            self.x11_backend.key_event(111, "LONG_PRESS")
        elif action == "HOME" and self.x11_backend.available:
            self.x11_backend.key_event(117, "LONG_PRESS")
