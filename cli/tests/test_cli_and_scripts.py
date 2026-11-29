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
