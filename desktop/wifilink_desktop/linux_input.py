from __future__ import annotations

import ctypes
import ctypes.util
import os
import shutil
import subprocess
import time
from typing import Dict, List, Optional, Tuple

from wifilink_desktop.protocol import PermissionPolicyStore

try:
    from pynput import keyboard as pynput_kb
    from pynput import mouse as pynput_mouse
except Exception:  # pragma: no cover
    pynput_kb = None  # type: ignore[assignment]
    pynput_mouse = None  # type: ignore[assignment]

try:
    import gi

    gi.require_version("Gio", "2.0")
    gi.require_version("GLib", "2.0")
    from gi.repository import Gio, GLib  # type: ignore[import-not-found]
except Exception:  # pragma: no cover
    Gio = None  # type: ignore[assignment]
    GLib = None  # type: ignore[assignment]


# Android KeyEvent metaState flags
META_SHIFT_ON = 1
META_ALT_ON = 2
META_CTRL_ON = 4096
META_META_ON = 65536

# Map Android KeyEvent keycodes / wire codes used by WiFiLink Android to X11 keysym names
ANDROID_TO_X11_KEYSYM: Dict[int, str] = {
    4: "Escape",
    61: "Tab",
    62: "space",
    66: "Return",
    67: "BackSpace",
    68: "grave",
    69: "minus",
    70: "equal",
    71: "bracketleft",
    72: "bracketright",
    73: "backslash",
    74: "semicolon",
    75: "apostrophe",
    76: "slash",
    55: "comma",
    56: "period",
    111: "Escape",
    112: "Delete",
    113: "Control_L",
    114: "Control_R",
    115: "Caps_Lock",
    57: "Alt_L",
    58: "Alt_R",
    59: "Shift_L",
    60: "Shift_R",
    117: "Super_L",
    118: "Super_R",
    120: "Print",
    121: "Pause",
    124: "Insert",
    160: "KP_Enter",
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

# Evdev keycodes for Wayland XDG RemoteDesktop NotifyKeyboardKeycode / ydotool
ANDROID_TO_EVDEV: Dict[int, int] = {
    4: 1,
    111: 1,  # KEY_ESC
    61: 15,  # KEY_TAB
    62: 57,  # KEY_SPACE
    66: 28,  # KEY_ENTER
    160: 96,  # KEY_KPENTER
    67: 14,  # KEY_BACKSPACE
    112: 111,  # KEY_DELETE
    113: 29,  # KEY_LEFTCTRL
    114: 97,  # KEY_RIGHTCTRL
    57: 56,  # KEY_LEFTALT
    58: 100,  # KEY_RIGHTALT
    59: 42,  # KEY_LEFTSHIFT
    60: 54,  # KEY_RIGHTSHIFT
    117: 125,  # KEY_LEFTMETA
    118: 126,  # KEY_RIGHTMETA
    19: 103,  # KEY_UP
    20: 108,  # KEY_DOWN
    21: 105,  # KEY_LEFT
    22: 106,  # KEY_RIGHT
    122: 102,  # KEY_HOME
    123: 107,  # KEY_END
    92: 104,  # KEY_PAGEUP
    93: 109,  # KEY_PAGEDOWN
    131: 59,
    132: 60,
    133: 61,
    134: 62,
    135: 63,
    136: 64,
    137: 65,
    138: 66,
    139: 67,
    140: 68,
    141: 87,
    142: 88,
    7: 11,
    8: 2,
    9: 3,
    10: 4,
    11: 5,
    12: 6,
    13: 7,
    14: 8,
    15: 9,
    16: 10,
    29: 30,
    30: 48,
    31: 46,
    32: 32,
    33: 18,
    34: 33,
    35: 34,
    36: 35,
    37: 23,
    38: 36,
    39: 37,
    40: 38,
    41: 50,
    42: 49,
    43: 24,
    44: 25,
    45: 16,
    46: 19,
    47: 31,
    48: 20,
    49: 22,
    50: 47,
    51: 17,
    52: 45,
    53: 21,
    54: 44,
}


def decode_meta_state_keycodes(meta_state: int) -> List[int]:
    """Converts Android KeyEvent metaState bitmask to modifier Android keycodes."""
    mods: List[int] = []
    if meta_state & META_CTRL_ON:
        mods.append(113)
    if meta_state & META_ALT_ON:
        mods.append(57)
    if meta_state & META_SHIFT_ON:
        mods.append(59)
    if meta_state & META_META_ON:
        mods.append(117)
    return mods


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

    def _keysym_press(self, sym_name: str, is_press: bool) -> bool:
        if not self.display:
            return False
        keysym = self.x11.XStringToKeysym(sym_name.encode("ascii", errors="ignore"))
        if not keysym:
            return False
        xkeycode = self.x11.XKeysymToKeycode(self.display, keysym)
        if not xkeycode:
            return False
        self.xtst.XTestFakeKeyEvent(self.display, xkeycode, 1 if is_press else 0, 0)
        self.x11.XFlush(self.display)
        return True

    def key_event(self, key_code: int, action: str, meta_state: int = 0) -> None:
        if not self.display:
            return
        sym_name = ANDROID_TO_X11_KEYSYM.get(key_code)
        if not sym_name:
            return
        mods = [ANDROID_TO_X11_KEYSYM[m] for m in decode_meta_state_keycodes(meta_state) if m in ANDROID_TO_X11_KEYSYM]
        if action in ("DOWN", "LONG_PRESS", "CLICK"):
            for m in mods:
                self._keysym_press(m, True)
            self._keysym_press(sym_name, True)
        if action in ("UP", "LONG_PRESS", "CLICK"):
            self._keysym_press(sym_name, False)
            for m in reversed(mods):
                self._keysym_press(m, False)

    def type_text(self, text: str) -> None:
        if not self.display or not text:
            return
        for ch in text:
            if ch == "\n":
                self._keysym_press("Return", True)
                self._keysym_press("Return", False)
            elif ch == " ":
                self._keysym_press("space", True)
                self._keysym_press("space", False)
            else:
                need_shift = ch.isupper()
                sym = ch
                if sym == "_":
                    sym = "underscore"
                    need_shift = True
                elif sym == "-":
                    sym = "minus"
                elif sym == ".":
                    sym = "period"
                elif sym == "/":
                    sym = "slash"
                if need_shift:
                    self._keysym_press("Shift_L", True)
                if self._keysym_press(sym, True):
                    self._keysym_press(sym, False)
                if need_shift:
                    self._keysym_press("Shift_L", False)


class WaylandRemoteDesktopBackend:
    """Wayland XDG Desktop Portal RemoteDesktop backend via Gio D-Bus (+ ydotool/wtype fallback)."""

    name = "Wayland XDG Portal RemoteDesktop"
    PORTAL_BUS = "org.freedesktop.portal.Desktop"
    PORTAL_PATH = "/org/freedesktop/portal/desktop"
    RD_IFACE = "org.freedesktop.portal.RemoteDesktop"
    REQUEST_IFACE = "org.freedesktop.portal.Request"
    BTN_LEFT = 0x110
    BTN_RIGHT = 0x111

    def __init__(self) -> None:
        self.session_handle: Optional[str] = None
        self.stream_node_id: Optional[int] = None
        self._bus = None
        self._has_wayland = bool(os.environ.get("WAYLAND_DISPLAY"))
        self._has_ydotool = bool(shutil.which("ydotool"))
        self._has_wtype = bool(shutil.which("wtype"))

    @property
    def available(self) -> bool:
        return self._has_wayland and (Gio is not None or self._has_ydotool or self._has_wtype or bool(shutil.which("gdbus")))

    def _portal_call(self, bus: object, method: str, params: object, token: str, timeout_ms: int = 20000) -> Optional[Tuple[int, dict]]:
        if Gio is None or GLib is None:
            return None
        unique = bus.get_unique_name().lstrip(":").replace(".", "_")
        req_path = f"/org/freedesktop/portal/desktop/request/{unique}/{token}"
        loop = GLib.MainLoop()
        box: dict = {}

        def on_resp(_c, _s, _p, _i, _sig, parameters, *_args):
            code, res = parameters.unpack()
            box["code"] = int(code)
            box["results"] = dict(res)
            loop.quit()

        sub_id = bus.signal_subscribe(
            self.PORTAL_BUS,
            self.REQUEST_IFACE,
            "Response",
            req_path,
            None,
            Gio.DBusSignalFlags.NO_MATCH_RULE,
            on_resp,
            None,
        )
        tid = GLib.timeout_add(timeout_ms, loop.quit)
        try:
            bus.call_sync(self.PORTAL_BUS, self.PORTAL_PATH, self.RD_IFACE, method, params, None, Gio.DBusCallFlags.NONE, -1, None)
            loop.run()
        except Exception:
            return None
        finally:
            GLib.source_remove(tid)
            bus.signal_unsubscribe(sub_id)
        if "code" not in box:
            return None
        return box["code"], box["results"]

    def ensure_session(self) -> Optional[str]:
        if self.session_handle:
            return self.session_handle
        if not self._has_wayland or Gio is None or GLib is None:
            return None
        try:
            bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
            self._bus = bus
            nonce = int(time.time() * 1000)
            t1 = f"wl_rd_{nonce}_1"
            created = self._portal_call(
                bus,
                "CreateSession",
                GLib.Variant("(a{sv})", ({"handle_token": GLib.Variant("s", t1), "session_handle_token": GLib.Variant("s", f"wl_rds_{nonce}")},)),
                t1,
            )
            if not created or created[0] != 0:
                return None
            sess = str(created[1].get("session_handle", ""))
            if not sess:
                return None
            t2 = f"wl_rd_{nonce}_2"
            sel = self._portal_call(
                bus,
                "SelectDevices",
                GLib.Variant("(oa{sv})", (sess, {"handle_token": GLib.Variant("s", t2), "types": GLib.Variant("u", 3)})),
                t2,
            )
            if not sel or sel[0] != 0:
                return None
            t3 = f"wl_rd_{nonce}_3"
            started = self._portal_call(
                bus,
                "Start",
                GLib.Variant("(osa{sv})", (sess, "", {"handle_token": GLib.Variant("s", t3)})),
                t3,
                timeout_ms=45000,
            )
            if started and started[0] == 0:
                self.session_handle = sess
        except Exception:
            pass
        return self.session_handle

    def move_abs(self, x_norm: float, y_norm: float, width: int = 1920, height: int = 1080) -> bool:
        sess = self.ensure_session()
        if sess and self._bus and GLib is not None:
            try:
                self._bus.call_sync(
                    self.PORTAL_BUS,
                    self.PORTAL_PATH,
                    self.RD_IFACE,
                    "NotifyPointerMotionAbsolute",
                    GLib.Variant("(oa{sv}udd)", (sess, {}, self.stream_node_id or 0, float(x_norm * width), float(y_norm * height))),
                    None,
                    Gio.DBusCallFlags.NONE,
                    -1,
                    None,
                )
                return True
            except Exception:
                pass
        if self._has_ydotool:
            subprocess.Popen(["ydotool", "mousemove", "--absolute", "-x", str(int(x_norm * width)), "-y", str(int(y_norm * height))])
            return True
        return False

    def button_event(self, button: int, is_press: bool) -> bool:
        sess = self.ensure_session()
        ev_btn = self.BTN_RIGHT if button == 2 else self.BTN_LEFT
        if sess and self._bus and GLib is not None:
            try:
                self._bus.call_sync(
                    self.PORTAL_BUS,
                    self.PORTAL_PATH,
                    self.RD_IFACE,
                    "NotifyPointerButton",
                    GLib.Variant("(oa{sv}iu)", (sess, {}, ev_btn, 1 if is_press else 0)),
                    None,
                    Gio.DBusCallFlags.NONE,
                    -1,
                    None,
                )
                return True
            except Exception:
                pass
        if self._has_ydotool:
            code = "0x41" if button == 2 else "0x40"
            flag = "0x80" if is_press else "0xC0"
            subprocess.Popen(["ydotool", "click", f"{code}", flag])
            return True
        return False

    def scroll(self, dx: float, dy: float) -> bool:
        sess = self.ensure_session()
        if sess and self._bus and GLib is not None:
            try:
                self._bus.call_sync(
                    self.PORTAL_BUS,
                    self.PORTAL_PATH,
                    self.RD_IFACE,
                    "NotifyPointerAxis",
                    GLib.Variant("(oa{sv}dd)", (sess, {}, float(-dx * 30.0), float(-dy * 30.0))),
                    None,
                    Gio.DBusCallFlags.NONE,
                    -1,
                    None,
                )
                return True
            except Exception:
                pass
        return False

    def key_event(self, key_code: int, action: str, meta_state: int = 0) -> bool:
        sess = self.ensure_session()
        ev_key = ANDROID_TO_EVDEV.get(key_code)
        if not ev_key:
            return False
        mods = [ANDROID_TO_EVDEV[m] for m in decode_meta_state_keycodes(meta_state) if m in ANDROID_TO_EVDEV]
        if sess and self._bus and GLib is not None:
            try:
                if action in ("DOWN", "LONG_PRESS", "CLICK"):
                    for m in mods:
                        self._bus.call_sync(self.PORTAL_BUS, self.PORTAL_PATH, self.RD_IFACE, "NotifyKeyboardKeycode", GLib.Variant("(oa{sv}iu)", (sess, {}, m, 1)), None, Gio.DBusCallFlags.NONE, -1, None)
                    self._bus.call_sync(self.PORTAL_BUS, self.PORTAL_PATH, self.RD_IFACE, "NotifyKeyboardKeycode", GLib.Variant("(oa{sv}iu)", (sess, {}, ev_key, 1)), None, Gio.DBusCallFlags.NONE, -1, None)
                if action in ("UP", "LONG_PRESS", "CLICK"):
                    self._bus.call_sync(self.PORTAL_BUS, self.PORTAL_PATH, self.RD_IFACE, "NotifyKeyboardKeycode", GLib.Variant("(oa{sv}iu)", (sess, {}, ev_key, 0)), None, Gio.DBusCallFlags.NONE, -1, None)
                    for m in reversed(mods):
                        self._bus.call_sync(self.PORTAL_BUS, self.PORTAL_PATH, self.RD_IFACE, "NotifyKeyboardKeycode", GLib.Variant("(oa{sv}iu)", (sess, {}, m, 0)), None, Gio.DBusCallFlags.NONE, -1, None)
                return True
            except Exception:
                pass
        return False

    def type_text(self, text: str) -> bool:
        if not text:
            return False
        if self._has_wtype:
            subprocess.Popen(["wtype", text])
            return True
        if self._has_ydotool:
            subprocess.Popen(["ydotool", "type", text])
            return True
        return False


class LinuxInputDispatcher:
    """Dispatches authorized remote mouse and keyboard events to the real Linux desktop."""

    def __init__(self, policy_store: PermissionPolicyStore) -> None:
        self.policy_store = policy_store
        self.x11_backend = X11XTestBackend()
        self.wayland_backend = WaylandRemoteDesktopBackend()
        self._pynput_mouse = None
        self._pynput_kb = None
        self._left_drag_active = False
        self._right_drag_active = False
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

    def _sync_drag_buttons(self, buttons_mask: int) -> None:
        want_left = bool(buttons_mask & 1)
        want_right = bool(buttons_mask & 2)
        if want_left != self._left_drag_active:
            if self.x11_backend.available:
                self.x11_backend.button_event(1, want_left)
            elif self.wayland_backend.available:
                self.wayland_backend.button_event(1, want_left)
            elif self._pynput_mouse is not None:
                if want_left:
                    self._pynput_mouse.press(pynput_mouse.Button.left)
                else:
                    self._pynput_mouse.release(pynput_mouse.Button.left)
            self._left_drag_active = want_left
        if want_right != self._right_drag_active:
            if self.x11_backend.available:
                self.x11_backend.button_event(2, want_right)
            elif self.wayland_backend.available:
                self.wayland_backend.button_event(2, want_right)
            elif self._pynput_mouse is not None:
                if want_right:
                    self._pynput_mouse.press(pynput_mouse.Button.right)
                else:
                    self._pynput_mouse.release(pynput_mouse.Button.right)
            self._right_drag_active = want_right

    def handle_command(self, msg: dict) -> bool:
        if not self.is_authorized():
            return False

        t = msg.get("type")
        if t == "input_move":
            x = float(msg.get("xNorm", 0.5))
            y = float(msg.get("yNorm", 0.5))
            mask = int(msg.get("buttonsMask", 0))
            if self.x11_backend.available:
                self.x11_backend.move_abs(x, y)
            elif self.wayland_backend.available and self.wayland_backend.move_abs(x, y):
                pass
            elif self._pynput_mouse is not None:
                w, h = self.x11_backend.screen_size()
                self._pynput_mouse.position = (int(x * w), int(y * h))
            self._sync_drag_buttons(mask)
            return True

        if t == "input_tap":
            self._sync_drag_buttons(0)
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
            elif self.wayland_backend.available and self.wayland_backend.move_abs(x, y):
                for _ in range(clicks):
                    self.wayland_backend.button_event(btn, True)
                    time.sleep(0.015)
                    self.wayland_backend.button_event(btn, False)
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
            elif self.wayland_backend.available and self.wayland_backend.move_abs(sx, sy):
                self.wayland_backend.button_event(1, True)
                time.sleep(0.03)
                self.wayland_backend.move_abs(ex, ey)
                self.wayland_backend.button_event(1, False)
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
            elif self.wayland_backend.available and self.wayland_backend.scroll(dx, dy):
                pass
            elif self._pynput_mouse is not None:
                self._pynput_mouse.scroll(dx * 10, dy * 10)
            return True

        if t == "input_key":
            key_code = int(msg.get("keyCode", 0))
            meta_state = int(msg.get("metaState", 0))
            action = str(msg.get("action", "CLICK"))
            if self.x11_backend.available:
                self.x11_backend.key_event(key_code, action, meta_state)
            elif self.wayland_backend.available:
                self.wayland_backend.key_event(key_code, action, meta_state)
            return True

        if t == "input_text":
            txt = str(msg.get("text", ""))
            if txt:
                if self.wayland_backend.available and self.wayland_backend.type_text(txt):
                    return True
                if self._pynput_kb is not None:
                    self._pynput_kb.type(txt)
                elif shutil.which("xdotool"):
                    subprocess.Popen(["xdotool", "type", "--clearmodifiers", "--", txt])
                elif self.x11_backend.available:
                    self.x11_backend.type_text(txt)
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
        elif action == "BACK":
            if self.x11_backend.available:
                self.x11_backend.key_event(111, "CLICK")
            elif self.wayland_backend.available:
                self.wayland_backend.key_event(111, "CLICK")
        elif action == "HOME":
            if self.x11_backend.available:
                self.x11_backend.key_event(117, "CLICK")
            elif self.wayland_backend.available:
                self.wayland_backend.key_event(117, "CLICK")
