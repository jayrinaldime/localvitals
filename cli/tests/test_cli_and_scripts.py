"""Tests for the `cli` package (`watchctl`) and thin `scripts/_ble_common.py` delegation."""

from __future__ import annotations

import importlib.util
from pathlib import Path

from cli.main import build_parser
from core.ble.discovery import discover_watch
from core.ble.framer import build_16b_cmd, build_bigdata_cmd, crc16_modbus, verify_16b_packet
from core.protocol.bcd import from_bcd, to_bcd


def test_watchctl_parser_exposes_expected_subcommands() -> None:
    parser = build_parser()
    args = parser.parse_args(["sync", "--days", "7"])
    assert args.command == "sync"
    assert args.days == 7

    mig = parser.parse_args(["db", "migrate", "--dry-run", "--default-user-name", "Alex"])
    assert mig.command == "db" and mig.db_action == "migrate" and mig.dry_run is True

    prof = parser.parse_args(["profile", "create", "Alex", "--timezone", "Asia/Tokyo"])
    assert prof.command == "profile" and prof.profile_action == "create"

    dev = parser.parse_args(["--user", "alex", "device", "add", "AA:BB:CC:DD:EE:FF", "--no-probe"])
    assert dev.command == "device" and dev.device_action == "add" and dev.user == "alex"


def test_watchctl_profile_and_device_lifecycle(tmp_path: Path) -> None:
    import asyncio

    from cli.main import _cmd_device, _cmd_profile

    db_file = tmp_path / "cli_multi.db"
    parser = build_parser()

    assert _cmd_profile(parser.parse_args(["--db", str(db_file), "profile", "create", "Alex"])) == 0
    assert _cmd_profile(parser.parse_args(["--db", str(db_file), "profile", "create", "Sam"])) == 0
    assert _cmd_profile(parser.parse_args(["--db", str(db_file), "profile", "list"])) == 0
    assert _cmd_profile(parser.parse_args(["--db", str(db_file), "profile", "use", "sam"])) == 0
    assert (
        asyncio.run(
            _cmd_device(
                parser.parse_args(
                    [
                        "--db",
                        str(db_file),
                        "--user",
                        "alex",
                        "device",
                        "add",
                        "AA:BB:CC:DD:EE:FF",
                        "--no-probe",
                        "--label",
                        "Daily",
                    ]
                )
            )
        )
        == 0
    )
    assert (
        asyncio.run(
            _cmd_device(
                parser.parse_args(
                    [
                        "--db",
                        str(db_file),
                        "device",
                        "remove",
                        "AA:BB:CC:DD:EE:FF",
                        "--force-without-reset",
                    ]
                )
            )
        )
        == 0
    )
    assert (
        _cmd_profile(
            parser.parse_args(["--db", str(db_file), "profile", "delete", "alex", "--yes"])
        )
        == 0
    )


def test_scripts_ble_common_delegates_directly_to_core() -> None:
    repo_root = Path(__file__).resolve().parents[2]
    script_path = repo_root / "scripts" / "_ble_common.py"
    spec = importlib.util.spec_from_file_location("_ble_common_test", script_path)
    assert spec is not None and spec.loader is not None
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)

    # Confirm zero duplicated logic: functions are the exact objects from `core`
    assert mod.find_watch is discover_watch
    assert mod.build_16b_cmd is build_16b_cmd
    assert mod.verify_16b_packet is verify_16b_packet
    assert mod.crc16_modbus is crc16_modbus
    assert mod.build_bigdata_cmd is build_bigdata_cmd
    assert mod.to_bcd is to_bcd
    assert mod.from_bcd is from_bcd
