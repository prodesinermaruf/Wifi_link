from __future__ import annotations

import json
import os
import shlex
import shutil
import signal
import subprocess
from pathlib import Path
from typing import List, Optional

from wifilink_desktop.protocol import PermissionPolicyStore


def parse_desktop_entry(path: Path) -> Optional[dict]:
    try:
        text = path.read_text(encoding="utf-8", errors="ignore")
    except Exception:
        return None
    in_entry = False
    fields = {}
    for line in text.splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("["):
            in_entry = line == "[Desktop Entry]"
            continue
        if in_entry and "=" in line:
            k, v = line.split("=", 1)
            fields[k.strip()] = v.strip()
    if fields.get("NoDisplay", "").lower() == "true" or fields.get("Hidden", "").lower() == "true":
        return None
    name = fields.get("Name")
    exec_cmd = fields.get("Exec")
    if not name or not exec_cmd:
        return None
    return {
        "packageName": path.stem,
        "appName": name,
        "exec": exec_cmd,
        "dailyMinutesUsed": 0,
        "isBlocked": False,
    }


def _strip_desktop_field_codes(exec_cmd: str) -> List[str]:
    tokens = shlex.split(exec_cmd)
    return [tok for tok in tokens if not (tok.startswith("%") and len(tok) == 2)]


class LinuxWindowManager:
    """Permission-gated Linux window, application launcher, and process control (X11 & Wayland)."""

    def __init__(self, policy_store: PermissionPolicyStore) -> None:
        self.policy_store = policy_store
        self._app_exec_map: dict[str, List[str]] = {}

    def is_authorized(self) -> bool:
        p = self.policy_store.policy
        return bool(p.allow_app_control and not p.session_locked)

    def list_desktop_apps(self, search_dirs: Optional[List[Path]] = None) -> List[dict]:
        dirs = search_dirs or [
            Path("/usr/share/applications"),
            Path("/usr/local/share/applications"),
            Path.home() / ".local" / "share" / "applications",
            Path("/var/lib/flatpak/exports/share/applications"),
        ]
        apps: List[dict] = []
        seen = set()
        self._app_exec_map.clear()
        for d in dirs:
            if not d.exists():
                continue
            for entry in sorted(d.glob("*.desktop")):
                parsed = parse_desktop_entry(entry)
                if not parsed or parsed["packageName"] in seen:
                    continue
                seen.add(parsed["packageName"])
                argv = _strip_desktop_field_codes(parsed.pop("exec"))
                if argv:
                    self._app_exec_map[parsed["packageName"]] = argv
                    apps.append(parsed)
        apps.sort(key=lambda a: a["appName"].lower())
        return apps[:200]

    def launch_app(self, desktop_id: str) -> bool:
        if not self.is_authorized():
            return False
        if not self._app_exec_map:
            self.list_desktop_apps()
        argv = self._app_exec_map.get(desktop_id)
        if argv:
            try:
                subprocess.Popen(argv, start_new_session=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                return True
            except Exception:
                return False
        if shutil.which("gtk-launch"):
            try:
                subprocess.Popen(["gtk-launch", desktop_id], start_new_session=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                return True
            except Exception:
                return False
        return False

    def list_open_windows(self) -> List[dict]:
        # Wayland compositors with IPC (Hyprland / Sway) first when on Wayland
        if os.environ.get("WAYLAND_DISPLAY"):
            if shutil.which("hyprctl"):
                try:
                    out = subprocess.check_output(["hyprctl", "clients", "-j"], text=True, timeout=1.5, stderr=subprocess.DEVNULL)
                    items = json.loads(out)
                    return [
                        {
                            "windowId": f"hypr:{it.get('address', '')}",
                            "title": str(it.get("title", "")).strip(),
                            "appName": str(it.get("class", "App")).strip(),
                            "pid": int(it.get("pid", 0)),
                            "isMinimized": False,
                            "isActive": bool(it.get("focusHistoryID", 1) == 0),
                        }
                        for it in items
                        if it.get("mapped", True)
                    ]
                except Exception:
                    pass
            if shutil.which("swaymsg"):
                try:
                    out = subprocess.check_output(["swaymsg", "-t", "get_tree"], text=True, timeout=1.5, stderr=subprocess.DEVNULL)
                    tree = json.loads(out)
                    found: List[dict] = []

                    def walk(node: dict) -> None:
                        if node.get("type") in ("con", "floating_con") and node.get("name") and node.get("pid"):
                            found.append(
                                {
                                    "windowId": f"sway:{node.get('id')}",
                                    "title": str(node.get("name", "")),
                                    "appName": str(node.get("app_id") or "Window"),
                                    "pid": int(node.get("pid", 0)),
                                    "isMinimized": False,
                                    "isActive": bool(node.get("focused", False)),
                                }
                            )
                        for child in node.get("nodes", []) + node.get("floating_nodes", []):
                            walk(child)

                    walk(tree)
                    if found:
                        return found
                except Exception:
                    pass

        if not os.environ.get("DISPLAY") or not shutil.which("wmctrl"):
            return []
        windows: List[dict] = []
        active_id = self._get_active_window_hex()
        try:
            out = subprocess.check_output(["wmctrl", "-lp"], text=True, timeout=2.0, stderr=subprocess.DEVNULL)
            for line in out.splitlines():
                parts = line.split(None, 4)
                if len(parts) < 5:
                    continue
                win_id, _desk, pid_str, _host, title = parts
                pid = int(pid_str) if pid_str.isdigit() else 0
                windows.append(
                    {
                        "windowId": win_id,
                        "title": title.strip(),
                        "appName": self._proc_name(pid) or title.split("-")[-1].strip(),
                        "pid": pid,
                        "isMinimized": False,
                        "isActive": bool(active_id and win_id.lower() == active_id.lower()),
                    }
                )
        except Exception:
            pass
        return windows

    def perform_window_action(self, action: str, window_id: str) -> bool:
        if not self.is_authorized() or not window_id:
            return False
        if window_id.startswith("hypr:") and shutil.which("hyprctl"):
            addr = window_id.split(":", 1)[1]
            if action == "FOCUS":
                subprocess.run(["hyprctl", "dispatch", "focuswindow", f"address:{addr}"], check=False, timeout=2.0)
                return True
            if action == "MAXIMIZE":
                subprocess.run(["hyprctl", "dispatch", "fullscreen", "1"], check=False, timeout=2.0)
                return True
            if action == "CLOSE":
                subprocess.run(["hyprctl", "dispatch", "closewindow", f"address:{addr}"], check=False, timeout=2.0)
                return True
        if window_id.startswith("sway:") and shutil.which("swaymsg"):
            cid = window_id.split(":", 1)[1]
            if action == "FOCUS":
                subprocess.run(["swaymsg", f"[con_id={cid}] focus"], check=False, timeout=2.0)
                return True
            if action == "MAXIMIZE":
                subprocess.run(["swaymsg", f"[con_id={cid}] fullscreen toggle"], check=False, timeout=2.0)
                return True
            if action == "CLOSE":
                subprocess.run(["swaymsg", f"[con_id={cid}] kill"], check=False, timeout=2.0)
                return True

        if action == "MINIMIZE" and shutil.which("xdotool"):
            try:
                subprocess.run(["xdotool", "windowminimize", window_id], check=False, timeout=2.0)
                return True
            except Exception:
                return False

        if shutil.which("wmctrl"):
            try:
                if action == "FOCUS":
                    subprocess.run(["wmctrl", "-ia", window_id], check=False, timeout=2.0)
                    return True
                if action == "MAXIMIZE":
                    subprocess.run(
                        ["wmctrl", "-ir", window_id, "-b", "toggle,maximized_vert,maximized_horz"],
                        check=False,
                        timeout=2.0,
                    )
                    return True
                if action == "CLOSE":
                    subprocess.run(["wmctrl", "-ic", window_id], check=False, timeout=2.0)
                    return True
            except Exception:
                return False
        return False

    @staticmethod
    def terminate_user_process(pid: int) -> bool:
        if pid <= 1:
            return False
        try:
            os.kill(pid, signal.SIGTERM)
            return True
        except Exception:
            return False

    @staticmethod
    def _proc_name(pid: int) -> Optional[str]:
        if pid <= 0:
            return None
        comm = Path(f"/proc/{pid}/comm")
        if comm.exists():
            return comm.read_text(encoding="utf-8", errors="ignore").strip()
        return None

    @staticmethod
    def _get_active_window_hex() -> Optional[str]:
        if not shutil.which("xprop"):
            return None
        try:
            out = subprocess.check_output(["xprop", "-root", "_NET_ACTIVE_WINDOW"], text=True, timeout=1.0, stderr=subprocess.DEVNULL)
            if "#" in out:
                raw_hex = out.split("#", 1)[1].strip()
                return f"0x{int(raw_hex, 16):08x}"
        except Exception:
            pass
        return None
