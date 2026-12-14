import base64
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import wifilink_desktop.app  # Ensure module imports cleanly even without PySide6/display
from wifilink_desktop.file_manager import LinuxFileManager
from wifilink_desktop.linux_capture import (
    DesktopScreenStreamer,
    is_h264_keyframe,
    parse_xrandr_monitors,
    split_annexb_access_units,
)
from wifilink_desktop.linux_input import (
    LinuxInputDispatcher,
    decode_meta_state_keycodes,
)
from wifilink_desktop.protocol import PermissionPolicyStore
from wifilink_desktop.relay_client import RelayConfig
from wifilink_desktop.system_info import (
    compute_cpu_percent,
    compute_process_cpu_percent,
    parse_meminfo,
    parse_os_release,
    parse_proc_stat_cpu,
)
from wifilink_desktop.window_manager import LinuxWindowManager, parse_desktop_entry


class _FakeBackend:
    available = True
    name = "FakeX11"

    def __init__(self) -> None:
        self.calls = []

    def move_abs(self, x_norm: float, y_norm: float) -> None:
        self.calls.append(("move", round(x_norm, 2), round(y_norm, 2)))

    def button_event(self, btn: int, down: bool) -> None:
        self.calls.append(("button", btn, down))

    def key_event(self, keycode: int, action: str, meta_state: int = 0) -> None:
        self.calls.append(("key_event", keycode, action, meta_state))

    def type_text(self, text: str) -> None:
        self.calls.append(("type_text", text))


class LinuxAgentUnitTests(unittest.TestCase):
    def test_permission_policy_defaults_and_gates(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            store = PermissionPolicyStore(Path(tmp) / "permissions.json")
            self.assertFalse(store.policy.allow_screen_share)
            self.assertFalse(store.policy.allow_remote_input)
            self.assertFalse(store.policy.allow_file_access)
            self.assertFalse(store.policy.allow_app_control)

            dispatcher = LinuxInputDispatcher(store)
            self.assertFalse(dispatcher.handle_command({"type": "input_move", "xNorm": 0.5, "yNorm": 0.5}))

            store.apply_update(setup_completed=True, allow_remote_input=True, allow_file_access=True)
            reloaded = PermissionPolicyStore(Path(tmp) / "permissions.json")
            self.assertTrue(reloaded.policy.setup_completed)
            self.assertTrue(reloaded.policy.allow_remote_input)
            self.assertTrue(reloaded.policy.allow_file_access)

    def test_input_drag_mask_metastate_and_click_chords(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            store = PermissionPolicyStore(Path(tmp) / "permissions.json")
            store.apply_update(setup_completed=True, allow_remote_input=True)
            dispatcher = LinuxInputDispatcher(store)
            fake = _FakeBackend()
            dispatcher.x11_backend = fake  # type: ignore[assignment]

            # Drag start via buttonsMask=1 then release via buttonsMask=0
            dispatcher.handle_command({"type": "input_move", "xNorm": 0.25, "yNorm": 0.4, "buttonsMask": 1})
            dispatcher.handle_command({"type": "input_move", "xNorm": 0.65, "yNorm": 0.7, "buttonsMask": 0})
            dispatcher.handle_command({"type": "input_key", "keyCode": 31, "metaState": 4096, "action": "CLICK"})
            self.assertEqual(
                fake.calls,
                [
                    ("move", 0.25, 0.4),
                    ("button", 1, True),
                    ("move", 0.65, 0.7),
                    ("button", 1, False),
                    ("key_event", 31, "CLICK", 4096),
                ],
            )

            # Ctrl+Alt meta_state decoding (META_CTRL_ON = 4096, META_ALT_ON = 2)
            self.assertEqual(decode_meta_state_keycodes(4096 | 2), [0x71, 0x39])

    def test_capture_annexb_keyframe_and_adaptive_bitrate(self) -> None:
        sps_idr = b"\x00\x00\x00\x01\x67\x42\x00\x1f\x00\x00\x00\x01\x65\x88\x84"
        p_frame = b"\x00\x00\x00\x01\x41\x9a\x22"
        frames, rem = split_annexb_access_units(bytearray(sps_idr + p_frame))
        self.assertGreaterEqual(len(frames), 1)
        self.assertTrue(is_h264_keyframe(sps_idr))
        self.assertFalse(is_h264_keyframe(p_frame))
        self.assertIsInstance(rem, bytearray)

        with tempfile.TemporaryDirectory() as tmp:
            store = PermissionPolicyStore(Path(tmp) / "permissions.json")
            streamer = DesktopScreenStreamer(store)
            streamer.target_bitrate_bps = 6_000_000
            streamer.adaptive_bitrate_bps = 6_000_000
            low_bitrate = streamer.compute_adaptive_target(send_latency_ms=110.0)
            self.assertLess(low_bitrate, 6_000_000)

            recovered = streamer.compute_adaptive_target(send_latency_ms=8.0)
            self.assertGreater(recovered, low_bitrate)

    def test_file_manager_crud_search_confinement_and_cancel(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "Downloads").mkdir()
            (root / "Documents").mkdir()
            (root / "Applications").mkdir()
            (root / "Documents" / "report_linux.txt").write_text("hello linux", encoding="utf-8")

            fm = LinuxFileManager(root)
            lst = fm.list_dir("")
            self.assertEqual(lst["error"], None)
            names = [e["name"] for e in lst["entries"]]
            self.assertIn("Downloads", names)
            self.assertIn("Documents", names)
            self.assertTrue(any(b["id"] == "applications" for b in lst["bookmarks"]))

            fm.perform_action({"action": "CREATE_FOLDER", "relativePath": "Documents", "argument": "Projects"})
            self.assertTrue((root / "Documents" / "Projects").is_dir())
            found = fm.search("report", "")
            self.assertEqual(len(found["entries"]), 1)
            self.assertEqual(found["entries"][0]["name"], "report_linux.txt")

            fm.perform_action({"action": "COPY", "relativePath": "Documents/report_linux.txt", "destinationPath": "Downloads"})
            self.assertTrue((root / "Downloads" / "report_linux.txt").is_file())
            fm.perform_action({"action": "DELETE", "relativePath": "Downloads/report_linux.txt"})
            self.assertFalse((root / "Downloads" / "report_linux.txt").exists())

            with self.assertRaises(PermissionError):
                fm.resolve_confined("../../etc/passwd")

            fm.begin_upload("tx-1", "sample.bin", "Downloads", 4)
            fm.write_upload_chunk("tx-1", base64.b64encode(b"abcd").decode("ascii"))
            fm.cancel_transfer("tx-1")
            self.assertTrue(fm.is_cancelled("tx-1"))
            self.assertFalse((root / "Downloads" / "sample.bin").exists())

    def test_system_info_and_xrandr_and_desktop_parsers(self) -> None:
        distro, ver = parse_os_release('NAME="Ubuntu"\nVERSION_ID="24.04"\n')
        self.assertEqual(distro, "Ubuntu")
        self.assertEqual(ver, "24.04")

        used, total = parse_meminfo("MemTotal:       16000000 kB\nMemAvailable:   12000000 kB\n")
        self.assertEqual(total, 16000000 * 1024)
        self.assertEqual(used, 4000000 * 1024)

        p1 = parse_proc_stat_cpu("cpu  100 0 50 850 0 0 0 0")
        p2 = parse_proc_stat_cpu("cpu  150 0 100 950 0 0 0 0")
        self.assertEqual(compute_cpu_percent(p1, p2), 50.0)
        self.assertEqual(
            compute_process_cpu_percent(prev_proc_ticks=100, curr_proc_ticks=140, prev_total_ticks=1000, curr_total_ticks=1200, cores=1),
            20.0,
        )

        xrandr = "HDMI-1 connected primary 1920x1080+0+0\nDP-1 connected 2560x1440+1920+0\nVGA-1 disconnected\n"
        mons = parse_xrandr_monitors(xrandr)
        self.assertEqual(len(mons), 2)
        self.assertEqual(mons[0]["name"], "HDMI-1")
        self.assertTrue(mons[0]["isPrimary"])
        self.assertEqual(mons[1]["x"], 1920)
        self.assertEqual(mons[1]["width"], 2560)

        with tempfile.TemporaryDirectory() as tmp:
            d = Path(tmp) / "apps"
            d.mkdir()
            desktop_file = d / "firefox.desktop"
            desktop_file.write_text("[Desktop Entry]\nName=Firefox\nExec=firefox %u\n", encoding="utf-8")
            parsed = parse_desktop_entry(desktop_file)
            self.assertIsNotNone(parsed)
            assert parsed is not None
            self.assertEqual(parsed["appName"], "Firefox")

            store = PermissionPolicyStore(Path(tmp) / "permissions.json")
            wm = LinuxWindowManager(store)
            apps = wm.list_desktop_apps([d])
            self.assertEqual(len(apps), 1)
            self.assertFalse(wm.launch_app("firefox"))

            # MINIMIZE uses xdotool before wmctrl when enabled
            store.apply_update(allow_app_control=True)
            with mock.patch("shutil.which", side_effect=lambda cmd: f"/usr/bin/{cmd}"), mock.patch("subprocess.run") as run_mock:
                ok = wm.perform_window_action("MINIMIZE", "0x0123")
                self.assertTrue(ok)
                run_mock.assert_called_once()
                self.assertEqual(run_mock.call_args[0][0][:2], ["xdotool", "windowminimize"])

    def test_relay_config_validation(self) -> None:
        self.assertFalse(RelayConfig(enabled=True, endpoint_host="relay.example.com", room_token="short").is_valid())
        self.assertTrue(RelayConfig(enabled=True, endpoint_host="relay.example.com", room_token="token-123456").is_valid())


if __name__ == "__main__":
    unittest.main()
