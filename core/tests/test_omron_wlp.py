"""Anonymized golden unit tests for Omron WLP driver, secret store, and registry."""

from __future__ import annotations

import asyncio
import os
import stat
from collections.abc import Callable
from pathlib import Path

import pytest

from core.ble.scales import (
    OMRON_COMPANY_ID,
    OmronWlpDriver,
    OmronWlpError,
    ScaleSecretStore,
    WlpUnlockError,
    decode_record_703t,
    encode_uds_dob,
    encode_uds_gender,
    encode_uds_height,
    get_scale_driver,
    match_scale_driver,
    parse_index_block,
    parse_slot_profiles,
    wlp_bcc,
    wlp_parse_response,
    wlp_seal,
)
from core.ble.scales.omron_wlp import (
    ADDR_HEADER_PROFILE_BASE,
    ADDR_INDEX_BLOCK,
    CHR_BATTERY_LEVEL_UUID,
    CHR_DIS_MODEL_UUID,
    CHR_UDS_DB_CHANGE_INC_UUID,
    CHR_UDS_DOB_UUID,
    CHR_UDS_GENDER_UUID,
    CHR_UDS_HEIGHT_UUID,
    CHR_UDS_UCP_UUID,
    CHR_UNLOCK_UUID,
    SVC_WEIGHT_SCALE_UUID,
    WLP_RX_CHARS,
    WLP_SLOT_BASES_703T,
    WLP_TX_CHARS,
)

DUMMY_SCALE_MAC = "AA:BB:CC:DD:EE:FF"


def _write_bits(
    buf: bytearray, offset: int, size: int, start_bit: int, bit_size: int, value: int
) -> None:
    cur = int.from_bytes(buf[offset : offset + size], "big")
    mask = ((1 << bit_size) - 1) << start_bit
    cur = (cur & ~mask) | ((value << start_bit) & mask)
    buf[offset : offset + size] = cur.to_bytes(size, "big")


def _build_golden_48b_record(
    *,
    year: int = 2026,
    month: int = 12,
    day: int = 1,
    hour: int = 7,
    minute: int = 30,
    second: int = 15,
    weight_kg: float = 72.50,
    body_fat_pct: float = 18.4,
    skeletal_muscle_pct: float = 38.2,
    bmi: float = 23.1,
    bmr_kcal: int = 1650,
    visceral_fat: float = 6.5,
    body_age: int = 31,
    subcutaneous_fat_pct: float = 13.6,
    skeletal_muscle_arms_pct: float = 41.5,
    skeletal_muscle_trunk_pct: float = 31.4,
    skeletal_muscle_legs_pct: float = 52.8,
    subcutaneous_fat_arms_pct: float = 17.2,
    subcutaneous_fat_trunk_pct: float = 12.1,
    subcutaneous_fat_legs_pct: float = 18.0,
    bmi_rating_code: int = 6,
    body_fat_rating_code: int = 9,
    visceral_fat_rating_code: int = 6,
    skeletal_muscle_rating_code: int = 3,
    muscle_arms_rating_code: int = 3,
    muscle_trunk_rating_code: int = 3,
    muscle_legs_rating_code: int = 6,
    subcut_rating_code: int = 9,
    subcut_arms_rating_code: int = 9,
    subcut_trunk_rating_code: int = 12,
    subcut_legs_rating_code: int = 9,
) -> bytes:
    rec = bytearray(48)
    _write_bits(rec, 26, 2, 4, 12, round(weight_kg / 0.05))
    _write_bits(rec, 7, 1, 0, 6, year - 2000)
    _write_bits(rec, 11, 1, 0, 4, month)
    _write_bits(rec, 12, 1, 3, 5, day)
    _write_bits(rec, 12, 2, 6, 5, hour)
    _write_bits(rec, 9, 1, 0, 6, minute)
    _write_bits(rec, 13, 1, 0, 6, second)
    _write_bits(rec, 2, 2, 6, 10, round(body_fat_pct * 10))
    _write_bits(rec, 2, 2, 0, 6, round(visceral_fat / 0.5))
    _write_bits(rec, 4, 2, 4, 12, bmr_kcal)
    _write_bits(rec, 6, 2, 6, 10, round(skeletal_muscle_pct * 10))
    _write_bits(rec, 8, 2, 6, 10, round(bmi * 10))
    _write_bits(rec, 10, 1, 0, 7, body_age)
    _write_bits(rec, 28, 2, 6, 10, round(skeletal_muscle_arms_pct * 10))
    _write_bits(rec, 30, 2, 6, 10, round(skeletal_muscle_trunk_pct * 10))
    _write_bits(rec, 32, 2, 6, 10, round(skeletal_muscle_legs_pct * 10))
    _write_bits(rec, 34, 2, 6, 10, round(subcutaneous_fat_pct * 10))
    _write_bits(rec, 36, 2, 6, 10, round(subcutaneous_fat_arms_pct * 10))
    _write_bits(rec, 38, 2, 6, 10, round(subcutaneous_fat_trunk_pct * 10))
    _write_bits(rec, 40, 2, 6, 10, round(subcutaneous_fat_legs_pct * 10))
    _write_bits(rec, 22, 1, 4, 4, bmi_rating_code)
    _write_bits(rec, 0, 2, 0, 4, body_fat_rating_code)
    _write_bits(rec, 4, 2, 0, 4, visceral_fat_rating_code)
    _write_bits(rec, 11, 1, 4, 4, skeletal_muscle_rating_code)
    _write_bits(rec, 28, 2, 2, 4, muscle_arms_rating_code)
    _write_bits(rec, 30, 2, 2, 4, muscle_trunk_rating_code)
    _write_bits(rec, 32, 2, 2, 4, muscle_legs_rating_code)
    _write_bits(rec, 34, 2, 2, 4, subcut_rating_code)
    _write_bits(rec, 36, 2, 2, 4, subcut_arms_rating_code)
    _write_bits(rec, 38, 2, 2, 4, subcut_trunk_rating_code)
    _write_bits(rec, 40, 2, 2, 4, subcut_legs_rating_code)
    return bytes(rec)


class MockOmronWlpTransport:
    """In-memory mock BLE GATT transport simulating an Omron KRD-703T EEPROM."""

    def __init__(
        self,
        *,
        eeprom: bytearray | None = None,
        battery_pct: int = 87,
        expected_key: bytes | None = None,
        fail_read_addr: int | None = None,
    ) -> None:
        self.address = DUMMY_SCALE_MAC
        self.is_connected = True
        self.battery_pct = battery_pct
        self.expected_key = expected_key
        self.fail_read_addr = fail_read_addr
        self.eeprom = eeprom if eeprom is not None else bytearray(b"\xff" * 0x2000)
        self._callbacks: dict[str, Callable[[bytes], None]] = {}
        self._tx_chunks: list[bytes | None] = [None] * 4
        self.writes_after_unlock: list[tuple[str, bytes]] = []
        self.unlocked = False
        self.end_transmission_count = 0
        self.paired = False
        self.uds_consent_status = 0x01
        self.uds_db_inc = 4
        self.uds_writes: dict[str, bytes] = {}

    async def start_notify(self, char_uuid: str, callback: Callable[[bytes], None]) -> None:
        self._callbacks[char_uuid.lower()] = callback

    async def stop_notify(self, char_uuid: str) -> None:
        self._callbacks.pop(char_uuid.lower(), None)

    async def pair(self) -> None:
        self.paired = True

    def get_service_uuids(self) -> list[str]:
        return [SVC_WEIGHT_SCALE_UUID, "0000180f-0000-1000-8000-00805f9b34fb"]

    async def read_gatt_char(self, char_uuid: str) -> bytes:
        cu = char_uuid.lower()
        if cu == CHR_BATTERY_LEVEL_UUID:
            return bytes([self.battery_pct])
        if cu == CHR_DIS_MODEL_UUID:
            return b"KRD-703T"
        if cu == CHR_UDS_DB_CHANGE_INC_UUID:
            return self.uds_db_inc.to_bytes(4, "little")
        return b""

    async def write_gatt_char(self, char_uuid: str, data: bytes, response: bool = True) -> None:
        cu = char_uuid.lower()
        if self.unlocked and cu != WLP_TX_CHARS[0]:
            self.writes_after_unlock.append((cu, data))

        if cu == CHR_UNLOCK_UUID:
            op = data[0]
            cb = self._callbacks[CHR_UNLOCK_UUID]
            if op == 0x02:
                cb(bytes([0x82, 0x00]))
            elif op == 0x00:
                self.expected_key = data[1:17]
                cb(bytes([0x80, 0x00]))
            elif op == 0x01:
                if self.expected_key is not None and data[1:17] == self.expected_key:
                    self.unlocked = True
                    cb(bytes([0x81, 0x00]))
                else:
                    cb(bytes([0x81, 0xFF]))
            return

        if cu == CHR_UDS_UCP_UUID:
            self.uds_writes[cu] = data
            cb = self._callbacks[CHR_UDS_UCP_UUID]
            cb(bytes([0x20, data[0], self.uds_consent_status]))
            return

        if cu in (
            CHR_UDS_DOB_UUID,
            CHR_UDS_GENDER_UUID,
            CHR_UDS_HEIGHT_UUID,
            CHR_UDS_DB_CHANGE_INC_UUID,
        ):
            self.uds_writes[cu] = data
            return

        if cu in WLP_TX_CHARS:
            ch_idx = WLP_TX_CHARS.index(cu)
            self._tx_chunks[ch_idx] = data
            if ch_idx == 0:
                self._handle_wlp_command(data)

    def _emit_rx(self, frame: bytes) -> None:
        for idx in range(0, len(frame), 16):
            ch_idx = idx // 16
            self._callbacks[WLP_RX_CHARS[ch_idx]](frame[idx : idx + 16])

    def _handle_wlp_command(self, cmd: bytes) -> None:
        assert wlp_bcc(cmd) == 0
        cmd_type = (cmd[1] << 8) | cmd[2]
        addr = (cmd[3] << 8) | cmd[4]
        length = cmd[5]

        if cmd_type == 0x0000:
            resp = wlp_seal(bytes([0x08, 0x80, 0x00, 0x00, 0x00, 0x00, 0x00]))
            self._emit_rx(resp)
        elif cmd_type == 0x0F00:
            self.end_transmission_count += 1
            resp = wlp_seal(bytes([0x08, 0x8F, 0x00, 0x00, 0x00, 0x00, 0x00]))
            self._emit_rx(resp)
        elif cmd_type == 0x0100:
            if self.fail_read_addr is not None and addr == self.fail_read_addr:
                resp = wlp_seal(bytes([0x08, 0x81, 0xFF, 0x00, 0x00, 0x00, 0x01]))
                self._emit_rx(resp)
                return
            payload = bytes(self.eeprom[addr : addr + length])
            total_len = 8 + len(payload)
            body = (
                bytes([total_len, 0x81, 0x00, (addr >> 8) & 0xFF, addr & 0xFF, len(payload)])
                + payload
                + b"\x00"
            )
            self._emit_rx(wlp_seal(body))
        else:
            raise AssertionError(f"Unexpected WLP command after unlock: 0x{cmd_type:04X}")


def test_decode_golden_48b_record_and_blank_rejection() -> None:
    golden = _build_golden_48b_record()
    rec = decode_record_703t(golden, slot_index=1, timezone_name="UTC")
    assert rec is not None
    assert rec.slot_index == 1
    assert rec.weight_kg == 72.5
    assert rec.body_fat_pct == 18.4
    assert rec.skeletal_muscle_pct == 38.2
    assert rec.bmi == 23.1
    assert rec.bmr_kcal == 1650
    assert rec.visceral_fat_level == 6.5
    assert rec.body_age_years == 31
    assert rec.subcutaneous_fat_pct == 13.6
    assert rec.skeletal_muscle_arms_pct == 41.5
    assert rec.skeletal_muscle_trunk_pct == 31.4
    assert rec.skeletal_muscle_legs_pct == 52.8
    assert rec.subcutaneous_fat_arms_pct == 17.2
    assert rec.subcutaneous_fat_trunk_pct == 12.1
    assert rec.subcutaneous_fat_legs_pct == 18.0
    assert rec.bmi_rating == "normal"
    assert rec.body_fat_rating == "high"
    assert rec.visceral_fat_rating == "normal"
    assert rec.skeletal_muscle_rating == "low"
    assert rec.skeletal_muscle_arms_rating == "low"
    assert rec.skeletal_muscle_trunk_rating == "low"
    assert rec.skeletal_muscle_legs_rating == "normal"
    assert rec.subcutaneous_fat_rating == "high"
    assert rec.subcutaneous_fat_arms_rating == "high"
    assert rec.subcutaneous_fat_trunk_rating == "very_high"
    assert rec.subcutaneous_fat_legs_rating == "high"
    assert rec.measured_at_iso == "2026-12-01 07:30:15"
    assert len(rec.raw_payload_hex) == 96

    no_seg = _build_golden_48b_record(
        subcutaneous_fat_pct=0.0,
        skeletal_muscle_arms_pct=0.0,
        skeletal_muscle_trunk_pct=0.0,
        skeletal_muscle_legs_pct=0.0,
        subcutaneous_fat_arms_pct=0.0,
        subcutaneous_fat_trunk_pct=0.0,
        subcutaneous_fat_legs_pct=0.0,
    )
    rec_no_seg = decode_record_703t(no_seg, slot_index=1, timezone_name="UTC")
    assert rec_no_seg is not None
    assert rec_no_seg.subcutaneous_fat_pct is None
    assert rec_no_seg.skeletal_muscle_arms_pct is None
    assert rec_no_seg.subcutaneous_fat_legs_pct is None

    assert decode_record_703t(b"\x00" * 48, slot_index=1) is None
    assert decode_record_703t(b"\xff" * 48, slot_index=1) is None
    zero_weight = _build_golden_48b_record(weight_kg=0.0)
    assert decode_record_703t(zero_weight, slot_index=1) is None


def test_wlp_response_corrupted_bcc_rejected() -> None:
    valid = wlp_seal(bytes([0x0A, 0x81, 0x00, 0x01, 0xA0, 0x02, 0x11, 0x22, 0x00]))
    parsed = wlp_parse_response(valid)
    assert parsed is not None
    assert parsed[0] == 0x8100
    assert parsed[1] == 0x01A0
    assert parsed[2] == b"\x11\x22"

    corrupted = bytearray(valid)
    corrupted[-1] ^= 0x01
    assert wlp_parse_response(bytes(corrupted)) is None


def test_parse_index_block_and_slot_profiles() -> None:
    idx = parse_index_block(bytes([0x03, 0x41, 0x00, 0x00, 0x01, 0x00, 0x80, 0x80]))
    assert idx.write_pointers == [3, 1, 0, 0]
    assert idx.unread_counts == [1, 0, 0, 0]

    header = bytearray(b"\xff" * 0xF0)
    # Slot 1: 1995-05-12, Male (1), 175.5 cm
    header[0] = 95
    header[1] = 5
    header[2] = 12
    header[3] = 1
    header[4:6] = (1755).to_bytes(2, "big")
    profiles = parse_slot_profiles(bytes(header))
    assert profiles[0].birth_date == "1995-05-12"
    assert profiles[0].sex == "M"
    assert profiles[0].height_cm == 175.5
    assert profiles[1].birth_date is None


def test_secret_store_chmod_600_roundtrip(tmp_path: Path) -> None:
    store = ScaleSecretStore(tmp_path / "secrets")
    key = bytes(range(16))
    path = store.save_key(DUMMY_SCALE_MAC, key)
    assert path.name == "scale_aabbccddeeff.key"
    assert store.load_key(DUMMY_SCALE_MAC) == key
    if os.name == "posix":
        mode = stat.S_IMODE(path.stat().st_mode)
        assert mode == 0o600
        dir_mode = stat.S_IMODE(store.secrets_dir.stat().st_mode)
        assert dir_mode == 0o700
    assert store.delete_key(DUMMY_SCALE_MAC) is True
    assert store.load_key(DUMMY_SCALE_MAC) is None


def test_driver_registry_matching() -> None:
    driver = get_scale_driver("omron_krd703t_wlp")
    assert driver is not None
    assert match_scale_driver("BLESmart_000102030405", {}, []) is not None
    assert match_scale_driver("Unknown", {OMRON_COMPANY_ID: b"\x01\x02"}, []) is not None
    assert match_scale_driver("RandomDevice", {0x1234: b"\x00"}, []) is None


def test_omron_driver_pair_sync_and_inspect(tmp_path: Path) -> None:
    async def _run() -> None:
        store = ScaleSecretStore(tmp_path / "secrets")
        driver = OmronWlpDriver(timeout_sec=2.0)

        eeprom = bytearray(b"\xff" * 0x2000)
        eeprom[ADDR_INDEX_BLOCK : ADDR_INDEX_BLOCK + 8] = bytes([1, 0, 0, 0, 1, 0, 0, 0])
        eeprom[ADDR_HEADER_PROFILE_BASE : ADDR_HEADER_PROFILE_BASE + 6] = bytes(
            [95, 5, 12, 0, 0x06, 0xDB]
        )
        golden = _build_golden_48b_record()
        eeprom[WLP_SLOT_BASES_703T[0] : WLP_SLOT_BASES_703T[0] + 48] = golden

        transport = MockOmronWlpTransport(eeprom=eeprom, battery_pct=92)
        key = await driver.pair(transport, store, DUMMY_SCALE_MAC)
        assert len(key) == 16
        assert transport.paired is True

        result = await driver.sync(
            transport, store, DUMMY_SCALE_MAC, slots=[1], timezone_name="UTC"
        )
        assert result.battery_pct == 92
        assert result.device_info.model_number == "KRD-703T"
        assert len(result.records) == 1
        assert result.records[0].weight_kg == 72.5
        assert result.slot_profiles[0].birth_date == "1995-05-12"
        assert transport.end_transmission_count == 1
        assert transport.writes_after_unlock == []

        inspect_res = await driver.inspect(transport, store, DUMMY_SCALE_MAC, include_records=True)
        assert inspect_res.unlock_ok is True
        assert len(inspect_res.records_by_slot[1]) == 1
        assert transport.end_transmission_count == 2

    asyncio.run(_run())


def test_omron_driver_closes_session_on_read_error_and_rejects_bad_key(tmp_path: Path) -> None:
    async def _run() -> None:
        store = ScaleSecretStore(tmp_path / "secrets")
        store.save_key(DUMMY_SCALE_MAC, b"\x01" * 16)
        driver = OmronWlpDriver(timeout_sec=2.0)

        bad_transport = MockOmronWlpTransport(expected_key=b"\x02" * 16)
        with pytest.raises(WlpUnlockError):
            await driver.sync(bad_transport, store, DUMMY_SCALE_MAC)

        err_transport = MockOmronWlpTransport(
            expected_key=b"\x01" * 16, fail_read_addr=WLP_SLOT_BASES_703T[0]
        )
        with pytest.raises(OmronWlpError):
            await driver.sync(err_transport, store, DUMMY_SCALE_MAC, slots=[1])
        assert err_transport.end_transmission_count == 1

    asyncio.run(_run())


def test_uds_profile_encoders_and_push_profile() -> None:
    assert encode_uds_dob("1988-05-06") == bytes([0xC4, 0x07, 5, 6])
    assert encode_uds_gender("M") == b"\x00"
    assert encode_uds_gender("F") == b"\x01"
    assert encode_uds_height(167.5) == (168).to_bytes(2, "little")

    async def _run() -> None:
        driver = OmronWlpDriver(timeout_sec=2.0)
        transport = MockOmronWlpTransport()
        await driver.push_profile(
            transport,
            1,
            birth_date="1988-05-06",
            sex="M",
            height_cm=167.5,
        )
        assert transport.paired is True
        assert transport.uds_writes[CHR_UDS_UCP_UUID] == bytes([0x02, 0x01, 0x00, 0x00])
        assert transport.uds_writes[CHR_UDS_DOB_UUID] == bytes([0xC4, 0x07, 5, 6])
        assert transport.uds_writes[CHR_UDS_GENDER_UUID] == b"\x00"
        assert transport.uds_writes[CHR_UDS_HEIGHT_UUID] == (168).to_bytes(2, "little")
        assert transport.uds_writes[CHR_UDS_DB_CHANGE_INC_UUID] == (5).to_bytes(4, "little")

        rejected_transport = MockOmronWlpTransport()
        rejected_transport.uds_consent_status = 0x05
        with pytest.raises(OmronWlpError, match="Consent rejected"):
            await driver.push_profile(rejected_transport, 1, sex="F")

    asyncio.run(_run())
