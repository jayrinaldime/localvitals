"""Tests for Epic 29: Helio Strap BLE scan classification, authKey API, and driver wiring."""

from __future__ import annotations

import stat
from pathlib import Path
from unittest.mock import AsyncMock

import pytest
from fastapi.testclient import TestClient

from core.ble.discovery import DiscoveredWatch, classify_watch_driver
from core.ble.secret_store import DeviceSecretStore
from core.ble.wearables import WearableDriverRegistry
from core.ble.zepp.constants import DRIVER_ID_ZEPP_HELIO_STRAP, ZEPP_SECRET_PREFIX
from core.db.models import Device
from web_dashboard.config import VizSettings
from web_dashboard.main import create_app
from web_dashboard.sync_runner import BleOperationService, SyncJobManager, parse_auth_key_hex

DUMMY_MAC = "AA:BB:CC:DD:EE:11"
DUMMY_KEY = "00112233445566778899aabbccddeeff"


@pytest.fixture
def helio_app(tmp_path: Path):
    db_file = tmp_path / "watch_health.db"
    cfg = VizSettings(
        db_url=f"sqlite:///{db_file}",
        ble_secrets_dir=tmp_path / "secrets",
    )
    app = create_app(cfg, db_path=db_file, ensure_schema=True)
    return app


def test_classify_watch_driver_and_parse_auth_key() -> None:
    assert classify_watch_driver("Amazfit Helio Strap", set()) == "zepp_helio_strap"
    assert classify_watch_driver("Stuttgart_1234", set()) == "zepp_helio_strap"
    assert (
        classify_watch_driver("Unknown", {"0000fee0-0000-1000-8000-00805f9b34fb"})
        == "zepp_helio_strap"
    )
    assert classify_watch_driver("HK13_XXXX", set()) == "qcwireless_hk13"

    parsed = parse_auth_key_hex("0x0011 2233-4455:6677 8899 aabb ccddeeff")
    assert parsed == bytes.fromhex(DUMMY_KEY)
    with pytest.raises(ValueError, match="16 bytes"):
        parse_auth_key_hex("0123456789abcdef")
    with pytest.raises(ValueError, match="hexadecimal"):
        parse_auth_key_hex("z" * 32)


def test_ble_scan_reports_driver_id(helio_app) -> None:
    helio_app.state.ble_service.scan = AsyncMock(
        return_value=[
            DiscoveredWatch(
                device_mac=DUMMY_MAC,
                os_address=DUMMY_MAC,
                name="Amazfit Helio Strap",
                rssi=-58,
                is_likely_watch=True,
                driver_id=DRIVER_ID_ZEPP_HELIO_STRAP,
            ),
            DiscoveredWatch(
                device_mac="11:22:33:44:55:66",
                os_address="11:22:33:44:55:66",
                name="HK13_XXXX",
                rssi=-64,
                is_likely_watch=True,
                driver_id="qcwireless_hk13",
            ),
        ]
    )
    client = TestClient(helio_app)
    resp = client.post("/api/v1/ble/scan")
    assert resp.status_code == 200
    devices = resp.json()["devices"]
    assert devices[0]["driver_id"] == DRIVER_ID_ZEPP_HELIO_STRAP
    assert devices[1]["driver_id"] == "qcwireless_hk13"


def test_assign_helio_saves_0600_secret_without_sqlite_leak(helio_app) -> None:
    client = TestClient(helio_app)
    u = client.post("/api/v1/users", json={"display_name": "Alex", "slug": "alex"}).json()
    uid = u["user_id"]

    # Bad hex rejected with 422
    bad = client.post(
        f"/api/v1/users/{uid}/devices",
        json={
            "device_mac": DUMMY_MAC,
            "driver_id": DRIVER_ID_ZEPP_HELIO_STRAP,
            "auth_key": "not-hex",
        },
    )
    assert bad.status_code == 422

    # Unknown driver rejected with 422
    bad_drv = client.post(
        f"/api/v1/users/{uid}/devices",
        json={
            "device_mac": DUMMY_MAC,
            "driver_id": "unknown_driver",
        },
    )
    assert bad_drv.status_code == 422

    # Valid assign saves chmod 600 keyfile and never returns the key
    resp = client.post(
        f"/api/v1/users/{uid}/devices",
        json={
            "device_mac": DUMMY_MAC,
            "device_name": "Amazfit Helio Strap",
            "driver_id": DRIVER_ID_ZEPP_HELIO_STRAP,
            "auth_key": f"0x{DUMMY_KEY}",
        },
    )
    assert resp.status_code == 201
    body = resp.json()
    assert body["driver_id"] == DRIVER_ID_ZEPP_HELIO_STRAP
    assert body["sync_interval_minutes"] == 15
    assert body["has_auth_key"] is True
    assert DUMMY_KEY not in resp.text

    store: DeviceSecretStore = helio_app.state.secret_store
    key_path = store.key_path(DUMMY_MAC, prefix=ZEPP_SECRET_PREFIX)
    assert key_path.is_file()
    mode = stat.S_IMODE(key_path.stat().st_mode)
    assert mode == 0o600

    # Key must not appear anywhere in SQLite Device row
    with helio_app.state.session_factory() as sess:
        dev = sess.get(Device, DUMMY_MAC)
        assert dev is not None
        assert DUMMY_KEY not in repr(dev.__dict__)


def test_update_and_delete_auth_key_endpoint(helio_app) -> None:
    client = TestClient(helio_app)
    u = client.post("/api/v1/users", json={"display_name": "Sam", "slug": "sam"}).json()
    uid = u["user_id"]

    client.post(
        f"/api/v1/users/{uid}/devices",
        json={
            "device_mac": DUMMY_MAC,
            "device_name": "Amazfit Helio Strap",
            "driver_id": DRIVER_ID_ZEPP_HELIO_STRAP,
        },
    )

    devices = client.get(f"/api/v1/users/{uid}/devices").json()
    assert devices[0]["has_auth_key"] is False

    # Bad hex rejected
    bad = client.put(f"/api/v1/devices/{DUMMY_MAC}/auth-key", json={"auth_key": "1234"})
    assert bad.status_code == 422

    # Valid update with mocked live BLE verification
    helio_app.state.ble_service.verify_helio_auth_key = AsyncMock(return_value=(True, None))
    ok = client.put(
        f"/api/v1/devices/{DUMMY_MAC}/auth-key",
        json={"auth_key": DUMMY_KEY, "verify_ble": True},
    )
    assert ok.status_code == 200
    assert ok.json() == {
        "device_mac": DUMMY_MAC,
        "has_auth_key": True,
        "verified": True,
    }
    assert DUMMY_KEY not in ok.text

    devices_after = client.get(f"/api/v1/users/{uid}/devices").json()
    assert devices_after[0]["has_auth_key"] is True

    # GET returns key with Cache-Control: no-store for trusted client key sync
    fetched = client.get(f"/api/v1/devices/{DUMMY_MAC}/auth-key")
    assert fetched.status_code == 200
    assert fetched.headers.get("cache-control") == "no-store"
    assert fetched.json() == {
        "device_mac": DUMMY_MAC,
        "has_auth_key": True,
        "auth_key": DUMMY_KEY,
    }

    # Unknown device returns 404
    assert client.get("/api/v1/devices/FF:EE:DD:CC:BB:AA/auth-key").status_code == 404

    # Delete removes secret file and flips flag
    deleted = client.delete(f"/api/v1/devices/{DUMMY_MAC}/auth-key")
    assert deleted.status_code == 200
    assert deleted.json()["deleted"] is True
    assert deleted.json()["has_auth_key"] is False
    assert client.get(f"/api/v1/users/{uid}/devices").json()[0]["has_auth_key"] is False
    fetched_missing = client.get(f"/api/v1/devices/{DUMMY_MAC}/auth-key")
    assert fetched_missing.status_code == 200
    assert fetched_missing.json() == {
        "device_mac": DUMMY_MAC,
        "has_auth_key": False,
        "auth_key": None,
    }


def test_get_auth_key_respects_optional_api_token(tmp_path: Path) -> None:
    db_file = tmp_path / "token_watch.db"
    secret = "test-api-token-123"  # noqa: S105
    cfg = VizSettings(
        db_url=f"sqlite:///{db_file}",
        ble_secrets_dir=tmp_path / "secrets",
        api_token=secret,
    )
    app = create_app(cfg, db_path=db_file, ensure_schema=True)
    client = TestClient(app)

    headers = {"Authorization": f"Bearer {secret}"}
    u = client.post(
        "/api/v1/users", json={"display_name": "Pat", "slug": "pat"}, headers=headers
    ).json()
    client.post(
        f"/api/v1/users/{u['user_id']}/devices",
        json={
            "device_mac": DUMMY_MAC,
            "device_name": "Amazfit Helio Strap",
            "driver_id": DRIVER_ID_ZEPP_HELIO_STRAP,
            "auth_key": DUMMY_KEY,
        },
        headers=headers,
    )

    assert client.get(f"/api/v1/devices/{DUMMY_MAC}/auth-key").status_code == 401
    ok = client.get(f"/api/v1/devices/{DUMMY_MAC}/auth-key", headers=headers)
    assert ok.status_code == 200
    assert ok.json()["auth_key"] == DUMMY_KEY
    assert ok.headers.get("cache-control") == "no-store"


def test_sync_runner_and_ble_service_missing_auth_key_and_probe(tmp_path: Path) -> None:
    store = DeviceSecretStore(tmp_path / "secrets")
    registry = WearableDriverRegistry()
    mgr = SyncJobManager(secret_store=store, registry=registry)
    status = mgr.trigger(device_mac=DUMMY_MAC, driver_id=DRIVER_ID_ZEPP_HELIO_STRAP)
    assert status.state == "failed"
    assert status.error is not None
    assert "authKey" in status.error

    svc = BleOperationService(secret_store=store, registry=registry)
    import asyncio

    probe = asyncio.run(svc.probe_history(DUMMY_MAC, driver_id=DRIVER_ID_ZEPP_HELIO_STRAP))
    assert probe.reachable is True
    assert probe.has_prior_data is False

    ok, msg = asyncio.run(svc.find_device(DUMMY_MAC, driver_id=DRIVER_ID_ZEPP_HELIO_STRAP))
    assert ok is False
    assert "authKey" in msg
