import tempfile
import unittest
from pathlib import Path

from wifilink_desktop.protocol import (
    LocalTrustStore,
    build_pairing_qr_uri,
    constant_time_pin_equals,
    exponential_backoff_ms,
    parse_pairing_qr,
)


class DesktopProtocolTests(unittest.TestCase):
    def test_qr_roundtrip(self) -> None:
        uri = build_pairing_qr_uri(
            peer_id="desk-1",
            device_name="MacBook Pro",
            host="192.168.1.99",
            port=49152,
            fingerprint="AA:BB:CC",
            pin="654321",
        )
        parsed = parse_pairing_qr(uri)
        self.assertIsNotNone(parsed)
        assert parsed is not None
        self.assertEqual(parsed["peerId"], "desk-1")
        self.assertEqual(parsed["deviceName"], "MacBook Pro")
        self.assertEqual(parsed["port"], 49152)
        self.assertEqual(parsed["pin"], "654321")

    def test_pin_and_backoff(self) -> None:
        self.assertTrue(constant_time_pin_equals("012345", "012345"))
        self.assertFalse(constant_time_pin_equals("012345", "012346"))
        self.assertEqual(exponential_backoff_ms(1), 1000)
        self.assertEqual(exponential_backoff_ms(4), 8000)
        self.assertEqual(exponential_backoff_ms(10), 30000)

    def test_trust_expiration_and_revocation(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            store = LocalTrustStore(Path(tmp) / "trust.json")
            now = 1_700_000_000_000
            store.save_peer("p1", "Phone", "ANDROID_PHONE", "AA:BB", "192.168.1.2", 49152, "ONE_HOUR", now_ms=now)
            self.assertTrue(store.is_trusted_valid("p1", "AA:BB", now_ms=now + 1000))
            self.assertFalse(store.is_trusted_valid("p1", "AA:BB", now_ms=now + 3_600_001))

            store.save_peer("p2", "DeX", "ANDROID_DEX", "CC:DD", "192.168.1.3", 49152, "UNTIL_REVOKED", now_ms=now)
            self.assertTrue(store.is_trusted_valid("p2", "CC:DD", now_ms=now + 999_999_999))
            store.revoke_peer("p2")
            self.assertFalse(store.is_trusted_valid("p2", "CC:DD", now_ms=now + 1000))


if __name__ == "__main__":
    unittest.main()
