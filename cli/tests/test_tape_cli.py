"""CLI unit tests for `watchctl body tape {add,list,delete}`."""

from __future__ import annotations

from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest

from cli.main import main
from core.ble.tape import TapeAdvertisement, TapeScanHit, build_frame
from core.db.connection import build_app_write_engine
from core.db.repository import WatchRepository
from core.queries.tape import query_body_measurement_sessions


def test_cli_body_tape_add_list_delete(tmp_path: Path, capsys) -> None:
    db_path = tmp_path / "cli_tape.db"
    db_url = f"sqlite:///{db_path}"
    repo = WatchRepository(build_app_write_engine(db_url=db_url))
    repo.create_user(
        slug="alex",
        display_name="Alex",
        unit_system="imperial",
        tape_unit="in",
        is_default=True,
    )

    with pytest.raises(SystemExit) as exc_add:
        main(
            [
                "--db-url",
                db_url,
                "body",
                "tape",
                "add",
                "--date",
                "2026-12-01",
                "--part",
                "waist=32.0",
                "--part",
                "hip=38.0",
                "--notes",
                "Morning",
            ]
        )
    assert exc_add.value.code == 0
    out_add = capsys.readouterr().out
    assert "Logged tape session #1" in out_add

    with pytest.raises(SystemExit) as exc_list:
        main(["--db-url", db_url, "body", "tape", "list"])
    assert exc_list.value.code == 0
    out_list = capsys.readouterr().out
    assert "2026-12-01" in out_list
    assert "32.0in" in out_list

    with pytest.raises(SystemExit) as exc_del:
        main(["--db-url", db_url, "body", "tape", "delete", "1"])
    assert exc_del.value.code == 0
    out_del = capsys.readouterr().out
    assert "Deleted tape session #1" in out_del


class _FakeBleakClient:
    """Minimal async BleakClient double that replays scripted 55 AA notifications."""

    def __init__(self, frames_to_emit: list[bytes]) -> None:
        self._frames = frames_to_emit
        self.is_connected = True
        self.writes: list[tuple[str, bytes]] = []
        self._callback = None

    async def __aenter__(self) -> _FakeBleakClient:
        return self

    async def __aexit__(self, *_args: object) -> None:
        self.is_connected = False

    async def start_notify(self, _uuid: str, callback) -> None:
        self._callback = callback
        for raw in self._frames:
            callback(None, bytearray(raw))

    async def stop_notify(self, _uuid: str) -> None:
        self._callback = None

    async def write_gatt_char(self, uuid: str, data: bytes, response: bool = True) -> None:
        self.writes.append((uuid, bytes(data)))


def test_cli_body_tape_scan(capsys) -> None:
    hit = TapeScanHit(
        device=SimpleNamespace(address="00000000-0000-0000-0000-000000000000", name="R-Y002"),
        adv=SimpleNamespace(local_name="R-Y002", rssi=-52, manufacturer_data={}, service_uuids=[]),
        is_renpho_tape=True,
        mfg_mac="AA:BB:CC:DD:EE:FF",
        parsed=TapeAdvertisement(
            device_name="R-Y002",
            mac_address="AA:BB:CC:DD:EE:FF",
            hardware_version=2,
            firmware_version=0x50,
        ),
    )
    with (
        patch("cli.tape.scan_renpho_tapes", new=AsyncMock(return_value=[hit])),
        pytest.raises(SystemExit) as exc,
    ):
        main(["body", "tape", "scan", "--timeout", "1"])
    assert exc.value.code == 0
    out = capsys.readouterr().out
    assert "[RENPHO-TAPE]" in out
    assert "AA:BB:CC:DD:EE:FF" in out


def test_cli_body_tape_capture_persists_ble_session(tmp_path: Path, capsys) -> None:
    db_path = tmp_path / "cli_tape_ble.db"
    db_url = f"sqlite:///{db_path}"
    repo = WatchRepository(build_app_write_engine(db_url=db_url))
    user = repo.create_user(
        slug="alex",
        display_name="Alex",
        unit_system="metric",
        tape_unit="cm",
        is_default=True,
    )

    waist_live = build_frame(0x14, bytes([0x20, 0x3A, 0, 6, 0, 1, 1, 0, 0, 0, 80, 0]))
    waist_save = build_frame(0x14, bytes([0x20, 0x3A, 0, 6, 1, 1, 1, 0, 0, 0, 80, 0]))
    waist_save_dup = build_frame(0x14, bytes([0x20, 0x3A, 0, 6, 1, 1, 1, 0, 0, 0, 80, 0]))
    hip_live = build_frame(0x14, bytes([0x25, 0x80, 0, 8, 0, 1, 1, 0, 0, 0, 80, 0]))
    hip_save = build_frame(0x14, bytes([0x25, 0x80, 0, 8, 1, 1, 1, 0, 0, 0, 80, 0]))
    fake_client = _FakeBleakClient([waist_live, waist_save, waist_save_dup, hip_live, hip_save])
    fake_dev = SimpleNamespace(address="00000000-0000-0000-0000-000000000000", name="R-Y002")

    with (
        patch(
            "cli.tape.resolve_renpho_tape",
            new=AsyncMock(return_value=(fake_dev, "AA:BB:CC:DD:EE:FF")),
        ),
        patch("cli.tape.resolve_ble_adapter", new=AsyncMock(return_value=None)),
        patch("cli.tape.BleakClient", return_value=fake_client),
        patch("sys.stdin.isatty", return_value=False),
        pytest.raises(SystemExit) as exc,
    ):
        main(
            [
                "--db-url",
                db_url,
                "--user",
                "alex",
                "body",
                "tape",
                "capture",
                "--parts",
                "waist,hip",
                "--date",
                "2026-12-19",
                "--notes",
                "Morning BLE",
            ]
        )
    assert exc.value.code == 0
    out = capsys.readouterr().out
    assert "Saved BLE tape session #1" in out
    assert "source=ble_tape_measure" in out

    # Verify init (0x9A) and LED jump (0x93) were sent.
    written_cmds = [pkt[2] for _uuid, pkt in fake_client.writes]
    assert 0x9A in written_cmds
    assert 0x93 in written_cmds

    with repo.session() as sess:
        sessions, _ = query_body_measurement_sessions(sess, user.user_id)
    assert len(sessions) == 1
    assert sessions[0].source == "ble_tape_measure"
    assert sessions[0].local_date == "2026-12-19"
    assert sessions[0].parts["waist"] == 82.5
    assert sessions[0].parts["hip"] == 96.0


def test_cli_body_tape_capture_save_all_and_dry_run(tmp_path: Path, capsys) -> None:
    db_path = tmp_path / "cli_tape_dry.db"
    db_url = f"sqlite:///{db_path}"
    repo = WatchRepository(build_app_write_engine(db_url=db_url))
    user = repo.create_user(slug="alex", display_name="Alex", is_default=True)

    waist_save = build_frame(0x14, bytes([0x20, 0x3A, 0, 6, 1, 1, 1, 0, 0, 0, 80, 0]))
    back_live = build_frame(0x14, bytes([0x20, 0x3A, 0, 6, 0, 1, 1, 0, 0, 0, 80, 0]))
    save_all = build_frame(0x14, bytes([0xFF, 0xFF, 0, 8, 2, 1, 1, 0, 0, 0, 80, 0]))
    fake_client = _FakeBleakClient([waist_save, back_live, save_all])
    fake_dev = SimpleNamespace(address="00000000-0000-0000-0000-000000000000", name="R-Y002")

    with (
        patch(
            "cli.tape.resolve_renpho_tape",
            new=AsyncMock(return_value=(fake_dev, "AA:BB:CC:DD:EE:FF")),
        ),
        patch("cli.tape.resolve_ble_adapter", new=AsyncMock(return_value=None)),
        patch("cli.tape.BleakClient", return_value=fake_client),
        patch("sys.stdin.isatty", return_value=False),
        pytest.raises(SystemExit) as exc,
    ):
        main(
            [
                "--db-url",
                db_url,
                "--user",
                "alex",
                "body",
                "tape",
                "capture",
                "--parts",
                "waist,hip",
                "--dry-run",
            ]
        )
    assert exc.value.code == 0
    out = capsys.readouterr().out
    dry_line = next(line for line in out.splitlines() if line.startswith("DRY RUN"))
    assert "waist=82.50 cm" in dry_line
    assert "hip" not in dry_line

    with repo.session() as sess:
        sessions, _ = query_body_measurement_sessions(sess, user.user_id)
    assert sessions == []


def test_cli_body_tape_preset_crud_and_capture_order(tmp_path: Path, capsys) -> None:
    db_path = tmp_path / "cli_tape_presets.db"
    db_url = f"sqlite:///{db_path}"
    repo = WatchRepository(build_app_write_engine(db_url=db_url))
    user = repo.create_user(slug="alex", display_name="Alex", is_default=True)

    # Create preset with non-default order: hip, right_arm, custom_1
    with pytest.raises(SystemExit) as exc_add:
        main(
            [
                "--db-url",
                db_url,
                "--user",
                "alex",
                "body",
                "tape",
                "preset",
                "add",
                "--name",
                "Upper Lower",
                "--parts",
                "hip,right_arm,custom_1",
            ]
        )
    assert exc_add.value.code == 0
    out_add = capsys.readouterr().out
    assert "Saved tape preset #1: Upper Lower" in out_add
    assert "hip, right_arm, custom_1" in out_add

    # List presets
    with pytest.raises(SystemExit) as exc_list:
        main(["--db-url", db_url, "--user", "alex", "body", "tape", "preset", "list"])
    assert exc_list.value.code == 0
    out_list = capsys.readouterr().out
    assert "Upper Lower" in out_list
    assert "hip, right_arm, custom_1" in out_list

    # Capture using --preset (case-insensitive name match) and verify order + custom slot
    hip_save = build_frame(0x14, bytes([0x25, 0x80, 0, 8, 1, 1, 1, 0, 0, 0, 80, 0]))
    arm_live = build_frame(0x14, bytes([0x0D, 0xAC, 0, 3, 0, 1, 1, 0, 0, 0, 80, 0]))
    arm_save = build_frame(0x14, bytes([0x0D, 0xAC, 0, 3, 1, 1, 1, 0, 0, 0, 80, 0]))
    c1_live = build_frame(0x14, bytes([0x0C, 0x1C, 0, 13, 0, 1, 1, 0, 0, 0, 80, 0]))
    c1_save = build_frame(0x14, bytes([0x0C, 0x1C, 0, 13, 1, 1, 1, 0, 0, 0, 80, 0]))
    fake_client = _FakeBleakClient([hip_save, arm_live, arm_save, c1_live, c1_save])
    fake_dev = SimpleNamespace(address="00000000-0000-0000-0000-000000000000", name="R-Y002")

    with (
        patch(
            "cli.tape.resolve_renpho_tape",
            new=AsyncMock(return_value=(fake_dev, "AA:BB:CC:DD:EE:FF")),
        ),
        patch("cli.tape.resolve_ble_adapter", new=AsyncMock(return_value=None)),
        patch("cli.tape.BleakClient", return_value=fake_client),
        patch("sys.stdin.isatty", return_value=False),
        pytest.raises(SystemExit) as exc_cap,
    ):
        main(
            [
                "--db-url",
                db_url,
                "--user",
                "alex",
                "body",
                "tape",
                "capture",
                "--preset",
                "upper lower",
            ]
        )
    assert exc_cap.value.code == 0
    out_cap = capsys.readouterr().out
    assert "preset='Upper Lower'" in out_cap
    assert out_cap.index("Active [1/3]: hip") < out_cap.index("Next [2/3]: right_arm")
    assert out_cap.index("Next [2/3]: right_arm") < out_cap.index("Next [3/3]: custom_1")

    # Verify LED jumps were sent ONLY for hip (bit 7 = 0x80) and right_arm (bit 2 = 0x04),
    # and NOT for custom_1.
    led_masks = [
        int.from_bytes(pkt[6:9], "big") for _u, pkt in fake_client.writes if pkt[2] == 0x93
    ]
    assert led_masks == [1 << (8 - 1), 1 << (3 - 1)]

    with repo.session() as sess:
        sessions, _ = query_body_measurement_sessions(sess, user.user_id)
    assert len(sessions) == 1
    assert sessions[0].parts == {"hip": 96.0, "right_arm": 35.0, "custom_1": 31.0}

    # Delete preset by name
    with pytest.raises(SystemExit) as exc_del:
        main(
            [
                "--db-url",
                db_url,
                "--user",
                "alex",
                "body",
                "tape",
                "preset",
                "delete",
                "Upper Lower",
            ]
        )
    assert exc_del.value.code == 0
    assert "Deleted tape preset #1: Upper Lower." in capsys.readouterr().out

    # Confirm preset list is empty after delete
    with pytest.raises(SystemExit) as exc_list2:
        main(["--db-url", db_url, "--user", "alex", "body", "tape", "preset", "list"])
    assert exc_list2.value.code == 0
    assert "No tape presets found" in capsys.readouterr().out
