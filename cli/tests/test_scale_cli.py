"""Unit tests for `watchctl scale` CLI subcommands."""

from __future__ import annotations

from pathlib import Path
from unittest.mock import AsyncMock, patch

from cli.main import build_parser, main
from core.ble.scales.base import (
    ScaleDeviceInfo,
    ScaleIndexBlock,
    ScaleInspectResult,
    ScaleSyncResult,
)
from core.db.connection import build_app_write_engine
from core.db.repository import WatchRepository

DUMMY_SCALE_MAC = "AA:BB:CC:DD:EE:FF"


def test_scale_cli_help_and_subparsers() -> None:
    parser = build_parser()
    args = parser.parse_args(["scale", "settings", "--interval", "30", "--cooldown", "240"])
    assert args.command == "scale"
    assert args.scale_action == "settings"
    assert args.interval == 30
    assert args.cooldown == 240


def test_scale_cli_map_slot_settings_and_mocked_ble(tmp_path: Path, capsys: object) -> None:
    db_path = tmp_path / "cli_scale.db"
    repo = WatchRepository(build_app_write_engine(db_url=f"sqlite:///{db_path}"))
    user = repo.create_user("Bob", "bob", birth_date="1992-03-15", sex="male", height_cm=180.0)
    repo.register_scale_device(DUMMY_SCALE_MAC, name="BLESmart_0001")

    # map-slot
    try:
        main(
            [
                "--db-url",
                f"sqlite:///{db_path}",
                "scale",
                "map-slot",
                "1",
                "--mac",
                DUMMY_SCALE_MAC,
                "--user",
                user.slug,
                "--since",
                "2026-12-01",
            ]
        )
    except SystemExit as exc:
        assert exc.code == 0

    mappings = repo.get_scale_slot_mappings(DUMMY_SCALE_MAC)
    assert len(mappings) == 1
    assert mappings[0].user_id == user.user_id
    assert mappings[0].ignore_before_utc is not None

    # settings update
    try:
        main(
            [
                "--db-url",
                f"sqlite:///{db_path}",
                "scale",
                "settings",
                "--mac",
                DUMMY_SCALE_MAC,
                "--interval",
                "45",
                "--cooldown",
                "360",
                "--max-attempts",
                "6",
            ]
        )
    except SystemExit as exc:
        assert exc.code == 0

    settings = repo.get_scale_sync_settings(DUMMY_SCALE_MAC)
    assert settings.sync_interval_minutes == 45
    assert settings.post_data_cooldown_minutes == 360
    assert settings.max_daily_attempts == 6

    # scan (mocked)
    with patch(
        "cli.scale.scan_scales",
        new=AsyncMock(
            return_value=[
                {
                    "address": DUMMY_SCALE_MAC,
                    "name": "BLESmart_0001",
                    "rssi": -58,
                    "driver_id": "omron_krd703t_wlp",
                    "display_name": "Omron KRD-703T / HBF-702T",
                }
            ]
        ),
    ):
        try:
            main(["--db", str(db_path), "scale", "scan"])
        except SystemExit as exc:
            assert exc.code == 0

    # inspect (mocked transport)
    class _FakeCtx:
        async def __aenter__(self) -> object:
            return object()

        async def __aexit__(self, *args: object) -> None:
            return None

    fake_inspect = ScaleInspectResult(
        device_mac=DUMMY_SCALE_MAC,
        driver_id="omron_krd703t_wlp",
        services=["0000181d-0000-1000-8000-00805f9b34fb"],
        battery_pct=90,
        device_info=ScaleDeviceInfo(model_number="KRD-703T"),
        unlock_ok=True,
        index_block=ScaleIndexBlock(
            write_pointers=[1, 0, 0, 0], unread_counts=[0, 0, 0, 0], raw_hex="0100000000000000"
        ),
    )
    with (
        patch("cli.scale._connect_scale", new=AsyncMock(return_value=_FakeCtx())),
        patch(
            "core.ble.scales.omron_wlp.OmronWlpDriver.inspect",
            new=AsyncMock(return_value=fake_inspect),
        ),
    ):
        try:
            main(["--db", str(db_path), "scale", "inspect", "--mac", DUMMY_SCALE_MAC])
        except SystemExit as exc:
            assert exc.code == 0

    # sync (mocked)
    fake_sync = ScaleSyncResult(
        device_mac=DUMMY_SCALE_MAC,
        driver_id="omron_krd703t_wlp",
        battery_pct=89,
    )
    with (
        patch("cli.scale._connect_scale", new=AsyncMock(return_value=_FakeCtx())),
        patch(
            "core.ble.scales.omron_wlp.OmronWlpDriver.sync", new=AsyncMock(return_value=fake_sync)
        ),
    ):
        try:
            main(["--db", str(db_path), "scale", "sync", "--mac", DUMMY_SCALE_MAC])
        except SystemExit as exc:
            assert exc.code == 0
