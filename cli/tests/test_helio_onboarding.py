"""CLI tests for Story 24.3: watchctl device add --driver zepp_helio_strap & config."""

from __future__ import annotations

import stat
from pathlib import Path

import pytest

from cli.main import main
from core.ble.secret_store import DeviceSecretStore
from core.ble.zepp.constants import DRIVER_ID_ZEPP_HELIO_STRAP, ZEPP_SECRET_PREFIX
from core.db.connection import build_engine
from core.db.repository import WatchRepository

HELIO_MAC = "AA:BB:CC:DD:EE:99"
AUTH_KEY_HEX = "00112233445566778899aabbccddeeff"


def _run_cli(argv: list[str]) -> int:
    with pytest.raises(SystemExit) as exc_info:
        main(argv)
    code = exc_info.value.code
    assert isinstance(code, int)
    return code


def test_cli_helio_strap_onboarding_stores_key_in_secret_store_not_sqlite(
    tmp_path: Path, capsys: object
) -> None:
    _ = capsys
    db_path = tmp_path / "watch_health.db"
    secrets_dir = tmp_path / "secrets"

    # Create default profile first
    assert _run_cli(["--db", str(db_path), "profile", "create", "Alice", "--default"]) == 0

    # Onboard Amazfit Helio Strap with --driver, --sync-interval, and --auth-key
    assert (
        _run_cli(
            [
                "--db",
                str(db_path),
                "--secrets-dir",
                str(secrets_dir),
                "device",
                "add",
                HELIO_MAC,
                "--driver",
                DRIVER_ID_ZEPP_HELIO_STRAP,
                "--sync-interval",
                "15",
                "--auth-key",
                AUTH_KEY_HEX,
                "--label",
                "Helio",
            ]
        )
        == 0
    )

    # Verify authKey saved in chmod 600 secret store file
    store = DeviceSecretStore(secrets_dir)
    key_path = store.key_path(HELIO_MAC, prefix=ZEPP_SECRET_PREFIX)
    assert key_path.is_file()
    assert stat.S_IMODE(key_path.stat().st_mode) == 0o600
    assert store.load_key(HELIO_MAC, prefix=ZEPP_SECRET_PREFIX) == bytes.fromhex(AUTH_KEY_HEX)

    # Verify authKey NEVER appears inside the SQLite database file
    raw_db_bytes = db_path.read_bytes()
    assert AUTH_KEY_HEX.encode("ascii") not in raw_db_bytes
    assert bytes.fromhex(AUTH_KEY_HEX) not in raw_db_bytes

    # Verify DB device metadata
    engine = build_engine(db_path=db_path)
    repo = WatchRepository(engine)
    dev = repo.get_device(HELIO_MAC)
    assert dev is not None
    assert dev.driver_id == DRIVER_ID_ZEPP_HELIO_STRAP
    assert dev.sync_interval_minutes == 15
    assert dev.config_schema_json is not None

    # Queue a desired config via `watchctl device config --set`
    assert (
        _run_cli(
            [
                "--db",
                str(db_path),
                "device",
                "config",
                HELIO_MAC,
                "--set",
                "spo2_auto=true",
            ]
        )
        == 0
    )
    desired = repo.get_desired_device_configs(HELIO_MAC)
    assert "spo2_auto" in desired

    # Verify `watchctl device list` runs cleanly
    assert _run_cli(["--db", str(db_path), "device", "list"]) == 0
    engine.dispose()
