from __future__ import annotations

import os
import platform
import shutil
import socket
import subprocess
from pathlib import Path
from typing import Dict, List, Optional, Tuple


def parse_os_release(text: str) -> Tuple[str, str]:
    values: Dict[str, str] = {}
    for line in text.splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, val = line.split("=", 1)
        values[key.strip()] = val.strip().strip('"').strip("'")
    distro = values.get("NAME") or values.get("ID") or "Linux"
    version = values.get("VERSION_ID") or values.get("VERSION") or values.get("PRETTY_NAME") or platform.release()
    return distro, version


def parse_meminfo(text: str) -> Tuple[int, int]:
    fields: Dict[str, int] = {}
    for line in text.splitlines():
        if ":" not in line:
            continue
        key, rest = line.split(":", 1)
        parts = rest.strip().split()
        if not parts:
            continue
        try:
            kb = int(parts[0])
        except ValueError:
            continue
        fields[key.strip()] = kb * 1024
    total = fields.get("MemTotal", 0)
    avail = fields.get("MemAvailable", fields.get("MemFree", 0))
    used = max(0, total - avail)
    return used, total


def parse_proc_stat_cpu(line: str) -> Optional[Tuple[int, int]]:
    parts = line.strip().split()
    if len(parts) < 5 or parts[0] != "cpu":
        return None
    nums: List[int] = []
    for p in parts[1:]:
        try:
            nums.append(int(p))
        except ValueError:
            break
    if len(nums) < 4:
        return None
    idle = nums[3] + (nums[4] if len(nums) > 4 else 0)
    total = sum(nums)
    return idle, total


def compute_cpu_percent(prev: Optional[Tuple[int, int]], curr: Optional[Tuple[int, int]]) -> float:
    if prev is None or curr is None:
        return 0.0
    idle_delta = curr[0] - prev[0]
    total_delta = curr[1] - prev[1]
    if total_delta <= 0:
        return 0.0
    busy = max(0, total_delta - max(0, idle_delta))
    return round((busy / total_delta) * 100.0, 1)


def compute_process_cpu_percent(
    prev_proc_ticks: Optional[int],
    curr_proc_ticks: int,
    prev_total_ticks: Optional[int],
    curr_total_ticks: int,
    cores: int = 1,
) -> float:
    if prev_proc_ticks is None or prev_total_ticks is None:
        return 0.0
    proc_delta = max(0, curr_proc_ticks - prev_proc_ticks)
    total_delta = curr_total_ticks - prev_total_ticks
    if total_delta <= 0:
        return 0.0
    return round((proc_delta / total_delta) * 100.0 * max(1, cores), 1)


def collect_battery_info(power_supply_dir: Path = Path("/sys/class/power_supply")) -> Tuple[Optional[int], bool]:
    if not power_supply_dir.exists():
        return None, False
    percent: Optional[int] = None
    charging = False
    for entry in sorted(power_supply_dir.iterdir()):
        name = entry.name.upper()
        if name.startswith("BAT"):
            cap_file = entry / "capacity"
            status_file = entry / "status"
            if cap_file.exists():
                try:
                    percent = max(0, min(100, int(cap_file.read_text(encoding="utf-8").strip())))
                except ValueError:
                    pass
            if status_file.exists():
                st = status_file.read_text(encoding="utf-8").strip().lower()
                if st in ("charging", "full"):
                    charging = True
        elif name.startswith("AC") or name.startswith("ADP"):
            online_file = entry / "online"
            if online_file.exists() and online_file.read_text(encoding="utf-8").strip() == "1":
                charging = True
    return percent, charging


def collect_network_info() -> Tuple[Optional[str], Optional[str], List[str]]:
    ips: List[str] = []
    iface: Optional[str] = None
    wifi_ssid: Optional[str] = None

    try:
        out = subprocess.check_output(["ip", "-o", "-4", "addr", "show"], text=True, timeout=1.5)
        for line in out.splitlines():
            parts = line.split()
            if len(parts) >= 4:
                dev = parts[1]
                cidr = parts[3].split("/")[0]
                if cidr.startswith("127."):
                    continue
                if iface is None:
                    iface = dev
                ips.append(cidr)
    except Exception:
        pass

    if not ips:
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            s.connect(("192.0.2.1", 80))
            ips.append(s.getsockname()[0])
            s.close()
        except Exception:
            pass

    if shutil.which("nmcli"):
        try:
            ssid_out = subprocess.check_output(
                ["nmcli", "-t", "-f", "active,ssid", "dev", "wifi"],
                text=True,
                timeout=1.5,
                stderr=subprocess.DEVNULL,
            )
            for line in ssid_out.splitlines():
                if line.startswith("yes:"):
                    wifi_ssid = line.split(":", 1)[1].strip() or None
                    break
        except Exception:
            pass

    return wifi_ssid, iface, ips


_PREV_TOTAL_PROC_TICKS: Optional[int] = None
_PREV_PID_TICKS: Dict[int, int] = {}


def list_processes(limit: int = 80) -> List[dict]:
    global _PREV_TOTAL_PROC_TICKS, _PREV_PID_TICKS
    proc_dir = Path("/proc")
    if not proc_dir.exists():
        return []
    cores = os.cpu_count() or 1
    page_size = os.sysconf("SC_PAGE_SIZE") if hasattr(os, "sysconf") else 4096

    total_ticks = 0
    proc_stat = proc_dir / "stat"
    if proc_stat.exists():
        parsed = parse_proc_stat_cpu(proc_stat.read_text(encoding="utf-8", errors="ignore").splitlines()[0])
        if parsed:
            total_ticks = parsed[1]

    new_pid_ticks: Dict[int, int] = {}
    results: List[dict] = []
    for entry in proc_dir.iterdir():
        if not entry.name.isdigit():
            continue
        pid = int(entry.name)
        try:
            stat_text = (entry / "stat").read_text(encoding="utf-8", errors="ignore")
            rparen = stat_text.rfind(")")
            lparen = stat_text.find("(")
            if lparen < 0 or rparen <= lparen:
                continue
            comm = stat_text[lparen + 1 : rparen]
            rest = stat_text[rparen + 2 :].split()
            utime = int(rest[11]) if len(rest) > 11 else 0
            stime = int(rest[12]) if len(rest) > 12 else 0
            proc_ticks = utime + stime
            new_pid_ticks[pid] = proc_ticks
            cpu_pct = compute_process_cpu_percent(
                _PREV_PID_TICKS.get(pid),
                proc_ticks,
                _PREV_TOTAL_PROC_TICKS,
                total_ticks,
                cores=cores,
            )
            rss_pages = int(rest[21]) if len(rest) > 21 else 0
            rss_bytes = max(0, rss_pages * page_size)
            cmd = comm
            cmdline_file = entry / "cmdline"
            if cmdline_file.exists():
                raw_cmd = cmdline_file.read_bytes().replace(b"\x00", b" ").decode("utf-8", errors="ignore").strip()
                if raw_cmd:
                    cmd = raw_cmd[:96]
            results.append(
                {
                    "pid": pid,
                    "name": comm,
                    "cpuPercent": cpu_pct,
                    "memoryBytes": rss_bytes,
                    "command": cmd,
                }
            )
        except Exception:
            continue

    _PREV_TOTAL_PROC_TICKS = total_ticks
    _PREV_PID_TICKS = new_pid_ticks
    results.sort(key=lambda item: (item["cpuPercent"], item["memoryBytes"]), reverse=True)
    return results[:limit]


def _read_system_ram() -> Tuple[int, int]:
    mem_file = Path("/proc/meminfo")
    if not mem_file.exists():
        return 0, 0
    return parse_meminfo(mem_file.read_text(encoding="utf-8", errors="ignore"))


class SystemTelemetryCollector:
    def __init__(self) -> None:
        self._prev_cpu: Optional[Tuple[int, int]] = None

    def snapshot(
        self,
        *,
        monitors: Optional[List[dict]] = None,
        running_apps_count: int = 0,
        capture_backend: str = "",
        input_backend: str = "",
    ) -> dict:
        os_rel = Path("/etc/os-release")
        distro, os_ver = parse_os_release(os_rel.read_text(encoding="utf-8", errors="ignore")) if os_rel.exists() else (platform.system(), platform.release())

        cpu_pct = 0.0
        proc_stat = Path("/proc/stat")
        if proc_stat.exists():
            first_line = proc_stat.read_text(encoding="utf-8", errors="ignore").splitlines()[0]
            curr = parse_proc_stat_cpu(first_line)
            if self._prev_cpu is None:
                self._prev_cpu = curr
            else:
                cpu_pct = compute_cpu_percent(self._prev_cpu, curr)
                self._prev_cpu = curr

        ram_used, ram_total = _read_system_ram()
        try:
            disk = shutil.disk_usage(str(Path.home()))
            disk_used, disk_total = disk.used, disk.total
        except Exception:
            disk_used, disk_total = 0, 0

        battery_pct, is_charging = collect_battery_info()
        wifi_ssid, iface, ips = collect_network_info()

        uptime_sec = 0
        uptime_file = Path("/proc/uptime")
        if uptime_file.exists():
            try:
                uptime_sec = int(float(uptime_file.read_text(encoding="utf-8").split()[0]))
            except Exception:
                uptime_sec = 0

        return {
            "type": "system_info_response",
            "hostname": socket.gethostname(),
            "distro": distro,
            "osVersion": os_ver,
            "kernelVersion": platform.release(),
            "cpuPercent": cpu_pct,
            "cpuCores": os.cpu_count() or 1,
            "ramUsedBytes": ram_used,
            "ramTotalBytes": ram_total,
            "diskUsedBytes": disk_used,
            "diskTotalBytes": disk_total,
            "batteryPercent": battery_pct,
            "isCharging": is_charging,
            "wifiSsid": wifi_ssid,
            "interfaceName": iface,
            "ipAddresses": ips,
            "uptimeSeconds": uptime_sec,
            "monitors": monitors or [],
            "runningAppsCount": running_apps_count,
            "captureBackend": capture_backend,
            "inputBackend": input_backend,
        }
