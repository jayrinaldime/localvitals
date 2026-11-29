"""Unit tests for Home Assistant MQTT discovery & BLE notification framing."""

from __future__ import annotations

from sync_server.ble_ops import build_notification_packets
from sync_server.config import SyncServerSettings
from sync_server.mqtt_bridge import build_discovery_payloads, parse_command_payload


def test_ha_discovery_contains_all_required_entities() -> None:
    settings = SyncServerSettings(
        watch_name="HK13_XXXX",
        watch_mac="AA:BB:CC:DD:EE:FF",
        mqtt_base_topic="watch/hk13_xxxx",
    )
    entries = dict(build_discovery_payloads(settings))

    expected_topics = {
        # Binary sensors
        "homeassistant/binary_sensor/hk13_xxxx_presence/config",
        "homeassistant/binary_sensor/hk13_xxxx_worn/config",
        "homeassistant/binary_sensor/hk13_xxxx_charging/config",
        "homeassistant/binary_sensor/hk13_xxxx_low_battery/config",
        "homeassistant/binary_sensor/hk13_xxxx_full_charge/config",
        "homeassistant/binary_sensor/hk13_xxxx_sleep_detected/config",
        "homeassistant/binary_sensor/hk13_xxxx_activity_detected/config",
        # Value sensors
        "homeassistant/sensor/hk13_xxxx_battery/config",
        "homeassistant/sensor/hk13_xxxx_heart_rate/config",
        "homeassistant/sensor/hk13_xxxx_stress/config",
        "homeassistant/sensor/hk13_xxxx_spo2/config",
        "homeassistant/sensor/hk13_xxxx_rssi/config",
        "homeassistant/sensor/hk13_xxxx_last_sync/config",
        # HA command buttons
        "homeassistant/button/hk13_xxxx_find_device/config",
        "homeassistant/button/hk13_xxxx_vibrate/config",
    }
    assert set(entries.keys()) == expected_topics

    # Verify shared device block and command topics
    find_cfg = entries["homeassistant/button/hk13_xxxx_find_device/config"]
    vib_cfg = entries["homeassistant/button/hk13_xxxx_vibrate/config"]
    assert find_cfg["command_topic"] == "watch/hk13_xxxx/cmd/find_device"
    assert vib_cfg["command_topic"] == "watch/hk13_xxxx/cmd/vibrate"
    assert find_cfg["device"]["model"] == "HK13_XXXX"


def test_parse_command_payload_variants() -> None:
    assert parse_command_payload(b"") == {}
    assert parse_command_payload(b"PRESS") == {}
    assert parse_command_payload(b'{"mode":"find","message":"Ping"}') == {
        "mode": "find",
        "message": "Ping",
    }
    assert parse_command_payload(b"Time for bed") == {"message": "Time for bed"}


def test_build_notification_packets_chunking() -> None:
    pkts = build_notification_packets("Home Assistant Alert Message")
    assert len(pkts) == 3
    for idx, pkt in enumerate(pkts):
        assert pkt[0] == 0x05
        assert pkt[1] == 3
        assert pkt[2] == idx
        assert len(pkt) <= 14  # fits inside 14-byte 16B command payload
