"""Unit tests for Story 24.1: DeviceSecretStore, Device additive columns, WearableDriverRegistry."""

from __future__ import annotations

import stat
from pathlib import Path

import pytest
from sqlalchemy import create_engine, inspect, text

from core.ble.scales.secret_store import ScaleSecretStore
from core.ble.secret_store import DeviceSecretStore, sanitize_mac_for_filename
from core.ble.wearables import (
    DEFAULT_WEARABLE_DRIVER_ID,
    DRIVER_ID_QCWIRELESS_HK13,
    QcWirelessHk13Driver,
    UnknownWearableDriverError,
    WearableDriverPort,
    WearableDriverRegistry,
)
from core.db.migrations.v002_multi_user import ensure_schema_v2
from core.db.models import Base, Device, SchemaMigration


def test_device_secret_store_roundtrip_and_permissions(tmp_path: Path) -> None:
    secrets_dir = tmp_path / "secrets"
    store = DeviceSecretStore(secrets_dir)
    key = bytes.fromhex("00112233445566778899aabbccddeeff")
    mac = "AA:BB:CC:DD:EE:FF"

    assert not store.has_key(mac, prefix="zepp")
    assert store.load_key(mac, prefix="zepp") is None

    saved = store.save_key(mac, key, prefix="zepp")
    assert saved == secrets_dir / "zepp_aabbccddeeff.key"
    assert store.has_key(mac, prefix="zepp")
    assert store.load_key(mac, prefix="zepp") == key

    # Verify chmod 700 on directory and chmod 600 on keyfile
    dir_mode = stat.S_IMODE(secrets_dir.stat().st_mode)
    file_mode = stat.S_IMODE(saved.stat().st_mode)
    assert dir_mode == 0o700
    assert file_mode == 0o600

    assert store.delete_key(mac, prefix="zepp") is True
    assert store.delete_key(mac, prefix="zepp") is False
    assert not store.has_key(mac, prefix="zepp")


def test_device_secret_store_validates_key_length_and_prefix(tmp_path: Path) -> None:
    store = DeviceSecretStore(tmp_path / "secrets")
    with pytest.raises(ValueError, match="16 bytes"):
        store.save_key("AA:BB:CC:DD:EE:FF", b"\x01\x02", prefix="zepp")
    with pytest.raises(ValueError, match="Invalid secret store prefix"):
        store.key_path("AA:BB:CC:DD:EE:FF", prefix="../bad")
    assert sanitize_mac_for_filename("AA:BB:CC:DD:EE:FF") == "aabbccddeeff"


def test_scale_secret_store_backwards_compatibility(tmp_path: Path) -> None:
    scale_store = ScaleSecretStore(tmp_path / "secrets")
    key = bytes.fromhex("ffeeddccbbaa99887766554433221100")
    mac = "11:22:33:44:55:66"

    path = scale_store.save_key(mac, key)
    assert path.name == "scale_112233445566.key"
    assert scale_store.load_key(mac) == key

    generic = DeviceSecretStore(tmp_path / "secrets")
    assert generic.load_key(mac, prefix="scale") == key
    assert isinstance(scale_store, DeviceSecretStore)


def test_ensure_schema_v2_adds_additive_device_twin_columns(tmp_path: Path) -> None:
    db_path = tmp_path / "legacy_v3.db"
    engine = create_engine(f"sqlite:///{db_path}", future=True)

    # Create a pre-Epic-24 devices table without the 3 new additive columns
    with engine.begin() as conn:
        conn.execute(
            text(
                "CREATE TABLE schema_migrations ("
                "version INTEGER PRIMARY KEY, name VARCHAR(128) NOT NULL, "
                "applied_utc INTEGER NOT NULL, checksum VARCHAR(64))"
            )
        )
        conn.execute(
            text(
                "INSERT INTO schema_migrations (version, name, applied_utc) "
                "VALUES (3, 'ble_scale', 1700000000)"
            )
        )
        conn.execute(
            text(
                "CREATE TABLE devices ("
                "device_mac VARCHAR(32) PRIMARY KEY, name VARCHAR(128), "
                "device_type VARCHAR(24) NOT NULL DEFAULT 'watch', "
                "driver_id VARCHAR(48), os_ble_address VARCHAR(64), "
                "firmware_rev VARCHAR(128), hardware_rev VARCHAR(128), "
                "cap_primary_hex VARCHAR(64), cap_extended_hex VARCHAR(64), "
                "capabilities_json TEXT, is_archived INTEGER NOT NULL DEFAULT 0, "
                "first_seen_utc INTEGER NOT NULL, last_seen_utc INTEGER NOT NULL)"
            )
        )
        conn.execute(
            text(
                "INSERT INTO devices (device_mac, name, first_seen_utc, last_seen_utc) "
                "VALUES ('AA:BB:CC:DD:EE:FF', 'HK13_XXXX', 1700000000, 1700000000)"
            )
        )

    ensure_schema_v2(engine, create_if_empty=True)

    cols = {c["name"] for c in inspect(engine).get_columns("devices")}
    assert "config_schema_json" in cols
    assert "sync_interval_minutes" in cols
    assert "last_gdsp_cursors_json" in cols

    # Verify idempotency on second run
    ensure_schema_v2(engine, create_if_empty=True)
    engine.dispose()


def test_fresh_schema_has_device_twin_columns(tmp_path: Path) -> None:
    engine = create_engine(f"sqlite:///{tmp_path / 'fresh.db'}", future=True)
    Base.metadata.create_all(engine)
    cols = {c["name"] for c in inspect(engine).get_columns(Device.__tablename__)}
    assert {"config_schema_json", "sync_interval_minutes", "last_gdsp_cursors_json"} <= cols
    assert SchemaMigration.__tablename__ in inspect(engine).get_table_names()
    engine.dispose()


def test_wearable_driver_registry_resolution() -> None:
    registry = WearableDriverRegistry()
    assert DEFAULT_WEARABLE_DRIVER_ID == DRIVER_ID_QCWIRELESS_HK13
    assert DRIVER_ID_QCWIRELESS_HK13 in registry.supported_drivers()

    default_drv = registry.get(None)
    empty_drv = registry.get("")
    explicit_drv = registry.get("qcwireless_hk13")

    assert isinstance(default_drv, QcWirelessHk13Driver)
    assert isinstance(default_drv, WearableDriverPort)
    assert default_drv is empty_drv
    assert default_drv is explicit_drv
    assert default_drv.driver_id == DRIVER_ID_QCWIRELESS_HK13
    assert "fields" in default_drv.config_schema()

    with pytest.raises(UnknownWearableDriverError, match="unknown_watch"):
        registry.get("unknown_watch")
