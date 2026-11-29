"""Tests for shared 0x72 notification packets and BLE presence/matching helpers."""

from __future__ import annotations

from types import SimpleNamespace

from core.ble.discovery import PresenceResult, matches_watch
from core.protocol.notifications import (
    CMD_NOTIFICATION_PUSH,
    DEFAULT_NOTIFY_TYPE,
    build_notification_packets,
)


def test_notification_packet_chunking_and_defaults() -> None:
    assert CMD_NOTIFICATION_PUSH == 0x72

    short = build_notification_packets("Door open")
    assert len(short) == 1
    assert short[0][0] == DEFAULT_NOTIFY_TYPE
    assert short[0][1] == 1
    assert short[0][2] == 0
    assert short[0][3:] == b"Door open"

    empty = build_notification_packets("   ")
    assert len(empty) == 1
    assert empty[0][3:] == b"Alert"

    long_pkts = build_notification_packets("X" * 100)
    assert len(long_pkts) == 4
    for idx, pkt in enumerate(long_pkts):
        assert pkt[1] == 4
        assert pkt[2] == idx
        assert len(pkt[3:]) == 11


def test_matches_watch_by_name_address_and_mfg_mac() -> None:
    dev_name = SimpleNamespace(name="HK13_XXXX", address="AA:BB:CC:DD:EE:FF")
    adv_empty = SimpleNamespace(local_name=None, manufacturer_data={}, service_data={})
    assert matches_watch(dev_name, adv_empty, "HK13_XXXX", "AA:BB:CC:DD:EE:FF") is True

    dev_other = SimpleNamespace(name="OtherDevice", address="11:22:33:44:55:66")
    adv_mfg = SimpleNamespace(
        local_name=None,
        manufacturer_data={0xFFFF: b"\x00\x01\xaa\xbb\xcc\xdd\xee\xff\x99"},
        service_data={},
    )
    assert matches_watch(dev_other, adv_mfg, "HK13_XXXX", "AA:BB:CC:DD:EE:FF") is True
    assert matches_watch(dev_other, adv_empty, "HK13_XXXX", "AA:BB:CC:DD:EE:FF") is False

    res = PresenceResult(detected=True, rssi=-62, address="AA:BB:CC:DD:EE:FF", checked_at_utc=100)
    assert res.detected is True
    assert res.rssi == -62
