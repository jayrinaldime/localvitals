"""Clean-room Omron WLP (Wellness Link Protocol) driver for KRD-703T / HBF-702T."""

from __future__ import annotations

import asyncio
import contextlib
import datetime
import logging
import os
import struct
from collections.abc import Callable
from typing import Any
from zoneinfo import ZoneInfo

from bleak import BleakClient
from bleak.backends.characteristic import BleakGATTCharacteristic

from core.ble.scales.base import (
    ScaleDeviceInfo,
    ScaleIndexBlock,
    ScaleInspectResult,
    ScaleRecord,
    ScaleSecretStoreProtocol,
    ScaleSlotProfile,
    ScaleSyncResult,
    ScaleTransportProtocol,
    register_scale_driver,
)

LOGGER = logging.getLogger(__name__)

OMRON_COMPANY_ID = 0x020E
OMRON_NAME_HINTS = ("blesmart", "omron", "hbf", "krd", "703t", "702t")

SVC_WEIGHT_SCALE_UUID = "0000181d-0000-1000-8000-00805f9b34fb"
SVC_UDS_UUID = "0000181c-0000-1000-8000-00805f9b34fb"
CHR_UDS_DOB_UUID = "00002a85-0000-1000-8000-00805f9b34fb"
CHR_UDS_GENDER_UUID = "00002a8c-0000-1000-8000-00805f9b34fb"
CHR_UDS_HEIGHT_UUID = "00002a8e-0000-1000-8000-00805f9b34fb"
CHR_UDS_DB_CHANGE_INC_UUID = "00002a99-0000-1000-8000-00805f9b34fb"
CHR_UDS_USER_INDEX_UUID = "00002a9a-0000-1000-8000-00805f9b34fb"
CHR_UDS_UCP_UUID = "00002a9f-0000-1000-8000-00805f9b34fb"
SVC_BATTERY_UUID = "0000180f-0000-1000-8000-00805f9b34fb"
CHR_BATTERY_LEVEL_UUID = "00002a19-0000-1000-8000-00805f9b34fb"

SVC_DIS_UUID = "0000180a-0000-1000-8000-00805f9b34fb"
CHR_DIS_MANUFACTURER_UUID = "00002a29-0000-1000-8000-00805f9b34fb"
CHR_DIS_MODEL_UUID = "00002a24-0000-1000-8000-00805f9b34fb"
CHR_DIS_FW_UUID = "00002a26-0000-1000-8000-00805f9b34fb"
CHR_DIS_HW_UUID = "00002a27-0000-1000-8000-00805f9b34fb"
CHR_DIS_SW_UUID = "00002a28-0000-1000-8000-00805f9b34fb"

SVC_OMRON_WLP_UUID = "ecbe3980-c9a2-11e1-b1bd-0002a5d5c51b"
CHR_UNLOCK_UUID = "b305b680-aee7-11e1-a730-0002a5d5c51b"

WLP_TX_CHARS: tuple[str, ...] = (
    "db5b55e0-aee7-11e1-965e-0002a5d5c51b",
    "e0b8a060-aee7-11e1-92f4-0002a5d5c51b",
    "0ae12b00-aee8-11e1-a192-0002a5d5c51b",
    "10e1ba60-aee8-11e1-89e5-0002a5d5c51b",
)
WLP_RX_CHARS: tuple[str, ...] = (
    "49123040-aee8-11e1-a74d-0002a5d5c51b",
    "4d0bf320-aee8-11e1-a0d9-0002a5d5c51b",
    "5128ce60-aee8-11e1-b84b-0002a5d5c51b",
    "560f1420-aee8-11e1-8184-0002a5d5c51b",
)

WLP_SLOT_BASES_703T: tuple[int, ...] = (0x02C0, 0x0890, 0x0E60, 0x1430)
WLP_RECORD_SIZE_703T = 48
WLP_RECORDS_PER_SLOT = 30
WLP_MAX_READ_BLOCK = 0x20
WLP_CHANNEL_WIDTH = 16

ADDR_INDEX_BLOCK = 0x01A0
INDEX_BLOCK_SIZE = 8
ADDR_HEADER_PROFILE_BASE = 0x01D0
HEADER_PROFILE_LENGTH = 0x00F0  # 0x01D0 .. 0x02BF

WLP_TYPE_START = 0x8000
WLP_TYPE_READ = 0x8100
WLP_TYPE_END = 0x8F00

ACK_KEY_WRITTEN = 0x8000
ACK_UNLOCKED = 0x8100
ACK_KEY_PROGRAMMING = 0x8200

DEFAULT_WLP_TIMEOUT_SEC = 8.0


class OmronWlpError(RuntimeError):
    """Base error for Omron WLP communication failures."""


class WlpUnlockError(OmronWlpError):
    """Raised when the scale rejects the 16-byte WLP pairing key."""


class WlpFrameError(OmronWlpError):
    """Raised when a WLP response frame fails length or XOR BCC validation."""


class BleakScaleTransport:
    """Adapter wrapping BleakClient to satisfy ScaleTransportProtocol."""

    def __init__(self, client: BleakClient) -> None:
        self._client = client

    @property
    def address(self) -> str:
        return str(self._client.address)

    @property
    def is_connected(self) -> bool:
        return bool(self._client.is_connected)

    async def start_notify(self, char_uuid: str, callback: Callable[[bytes], None]) -> None:
        def _wrapper(_sender: BleakGATTCharacteristic, data: bytearray) -> None:
            callback(bytes(data))

        await self._client.start_notify(char_uuid, _wrapper)

    async def stop_notify(self, char_uuid: str) -> None:
        await self._client.stop_notify(char_uuid)

    async def write_gatt_char(self, char_uuid: str, data: bytes, response: bool = True) -> None:
        await self._client.write_gatt_char(char_uuid, data, response=response)

    async def read_gatt_char(self, char_uuid: str) -> bytes:
        return bytes(await self._client.read_gatt_char(char_uuid))

    async def pair(self) -> None:
        await self._client.pair()

    def get_service_uuids(self) -> list[str]:
        services = getattr(self._client, "services", None)
        if services is None:
            return []
        return [str(svc.uuid).lower() for svc in services]


def wlp_bcc(data: bytes) -> int:
    """Compute XOR block check character over data."""
    acc = 0
    for byte in data:
        acc ^= byte
    return acc


def wlp_seal(body: bytes) -> bytes:
    """Append XOR BCC byte to a WLP command body."""
    return body + bytes([wlp_bcc(body)])


def wlp_build_start_transmission() -> bytes:
    """Build startTransmission WLP command."""
    return wlp_seal(bytes([0x08, 0x00, 0x00, 0x00, 0x00, 0x10, 0x00]))


def wlp_build_end_transmission() -> bytes:
    """Build endTransmission WLP command."""
    return wlp_seal(bytes([0x08, 0x0F, 0x00, 0x00, 0x00, 0x00, 0x00]))


def wlp_build_read_eeprom(address: int, length: int) -> bytes:
    """Build a readEeprom WLP command for 1..32 bytes."""
    if not (1 <= length <= WLP_MAX_READ_BLOCK):
        raise ValueError(f"EEPROM read length out of range: {length}")
    if not (0 <= address <= 0x3FFF):
        raise ValueError(f"EEPROM address out of range: 0x{address:04X}")
    return wlp_seal(
        bytes(
            [
                0x08,
                0x01,
                0x00,
                (address >> 8) & 0xFF,
                address & 0xFF,
                length,
                0x00,
            ]
        )
    )


def wlp_parse_response(frame: bytes) -> tuple[int, int, bytes, int] | None:
    """Parse and BCC-verify a reassembled WLP response frame.

    Returns (resp_type, addr, payload_bytes, result_code) or None if invalid.
    """
    if len(frame) < 8:
        return None
    declared_len = frame[0]
    if declared_len < 8 or declared_len > len(frame):
        return None
    exact = frame[:declared_len]
    if wlp_bcc(exact) != 0:
        return None
    resp_type = (exact[1] << 8) | exact[2]
    addr = (exact[3] << 8) | exact[4]
    declared_payload = exact[5]
    result = exact[-2]
    available = declared_len - 8
    data = (
        bytes([0xFF] * declared_payload)
        if declared_payload > available
        else exact[6 : 6 + declared_payload]
    )
    return resp_type, addr, data, result


def wlp_read_field(record: bytes, offset: int, size: int, start_bit: int, bit_size: int) -> int:
    """Extract a big-endian bitfield from a WLP EEPROM record."""
    val = int.from_bytes(record[offset : offset + size], "big")
    return (val >> start_bit) & ((1 << bit_size) - 1)


def decode_omron_rating(code: int) -> str | None:
    """Decode an Omron 4-bit judgement code (1..12 in 3-sub-bar tiers) into a rating enum."""
    if code <= 0 or code > 12:
        return None
    if code <= 3:
        return "low"
    if code <= 6:
        return "normal"
    if code <= 9:
        return "high"
    return "very_high"


def decode_record_703t(
    record: bytes,
    slot_index: int,
    timezone_name: str = "UTC",
) -> ScaleRecord | None:
    """Decode a 48-byte KRD-703T / HBF-702T EEPROM measurement record.

    Returns None for erased/blank slots (all 0xFF or all 0x00), zero weight, or
    invalid timestamps.
    """
    if len(record) < WLP_RECORD_SIZE_703T:
        return None
    rec = record[:WLP_RECORD_SIZE_703T]
    if all(b == 0xFF for b in rec) or all(b == 0x00 for b in rec):
        return None

    raw_weight = wlp_read_field(rec, 26, 2, 4, 12)
    if raw_weight == 0:
        return None

    year = 2000 + wlp_read_field(rec, 7, 1, 0, 6)
    month = wlp_read_field(rec, 11, 1, 0, 4)
    day = wlp_read_field(rec, 12, 1, 3, 5)
    hour = wlp_read_field(rec, 12, 2, 6, 5)
    minute = wlp_read_field(rec, 9, 1, 0, 6)
    second = wlp_read_field(rec, 13, 1, 0, 6)

    try:
        tz = ZoneInfo(timezone_name)
    except Exception:
        tz = ZoneInfo("UTC")

    try:
        local_dt = datetime.datetime(year, month, day, hour, minute, second, tzinfo=tz)
    except ValueError:
        return None

    utc_dt = local_dt.astimezone(datetime.UTC)
    measured_ts_utc = int(utc_dt.timestamp())

    body_fat_raw = wlp_read_field(rec, 2, 2, 6, 10)
    visceral_raw = wlp_read_field(rec, 2, 2, 0, 6)
    bmr_raw = wlp_read_field(rec, 4, 2, 4, 12)
    muscle_raw = wlp_read_field(rec, 6, 2, 6, 10)
    bmi_raw = wlp_read_field(rec, 8, 2, 6, 10)
    age_raw = wlp_read_field(rec, 10, 1, 0, 7)

    muscle_arms_raw = wlp_read_field(rec, 28, 2, 6, 10)
    muscle_trunk_raw = wlp_read_field(rec, 30, 2, 6, 10)
    muscle_legs_raw = wlp_read_field(rec, 32, 2, 6, 10)
    subcut_fat_raw = wlp_read_field(rec, 34, 2, 6, 10)
    subcut_arms_raw = wlp_read_field(rec, 36, 2, 6, 10)
    subcut_trunk_raw = wlp_read_field(rec, 38, 2, 6, 10)
    subcut_legs_raw = wlp_read_field(rec, 40, 2, 6, 10)

    return ScaleRecord(
        slot_index=slot_index,
        measured_ts_utc=measured_ts_utc,
        measured_at_iso=local_dt.replace(tzinfo=None).isoformat(sep=" "),
        weight_kg=round(raw_weight * 0.05, 2),
        bmi=round(bmi_raw * 0.1, 1) if bmi_raw else None,
        body_fat_pct=round(body_fat_raw * 0.1, 1) if body_fat_raw else None,
        skeletal_muscle_pct=round(muscle_raw * 0.1, 1) if muscle_raw else None,
        visceral_fat_level=round(visceral_raw * 0.5, 1) if visceral_raw else None,
        bmr_kcal=bmr_raw or None,
        body_age_years=age_raw or None,
        subcutaneous_fat_pct=round(subcut_fat_raw * 0.1, 1) if subcut_fat_raw else None,
        skeletal_muscle_arms_pct=round(muscle_arms_raw * 0.1, 1) if muscle_arms_raw else None,
        skeletal_muscle_trunk_pct=round(muscle_trunk_raw * 0.1, 1) if muscle_trunk_raw else None,
        skeletal_muscle_legs_pct=round(muscle_legs_raw * 0.1, 1) if muscle_legs_raw else None,
        subcutaneous_fat_arms_pct=round(subcut_arms_raw * 0.1, 1) if subcut_arms_raw else None,
        subcutaneous_fat_trunk_pct=round(subcut_trunk_raw * 0.1, 1) if subcut_trunk_raw else None,
        subcutaneous_fat_legs_pct=round(subcut_legs_raw * 0.1, 1) if subcut_legs_raw else None,
        bmi_rating=decode_omron_rating(wlp_read_field(rec, 22, 1, 4, 4)),
        body_fat_rating=decode_omron_rating(wlp_read_field(rec, 0, 2, 0, 4)),
        visceral_fat_rating=decode_omron_rating(wlp_read_field(rec, 4, 2, 0, 4)),
        skeletal_muscle_rating=decode_omron_rating(wlp_read_field(rec, 11, 1, 4, 4)),
        skeletal_muscle_arms_rating=decode_omron_rating(wlp_read_field(rec, 28, 2, 2, 4)),
        skeletal_muscle_trunk_rating=decode_omron_rating(wlp_read_field(rec, 30, 2, 2, 4)),
        skeletal_muscle_legs_rating=decode_omron_rating(wlp_read_field(rec, 32, 2, 2, 4)),
        subcutaneous_fat_rating=decode_omron_rating(wlp_read_field(rec, 34, 2, 2, 4)),
        subcutaneous_fat_arms_rating=decode_omron_rating(wlp_read_field(rec, 36, 2, 2, 4)),
        subcutaneous_fat_trunk_rating=decode_omron_rating(wlp_read_field(rec, 38, 2, 2, 4)),
        subcutaneous_fat_legs_rating=decode_omron_rating(wlp_read_field(rec, 40, 2, 2, 4)),
        raw_payload_hex=rec.hex(),
    )


def parse_index_block(data: bytes) -> ScaleIndexBlock:
    """Parse the 8-byte EEPROM index block at 0x01A0."""
    if len(data) < INDEX_BLOCK_SIZE:
        raise ValueError(f"Index block must be >= {INDEX_BLOCK_SIZE} bytes, got {len(data)}")
    write_pointers = [data[i] & 0x3F for i in range(4)]
    unread_counts = [data[4 + i] & 0x3F for i in range(4)]
    return ScaleIndexBlock(
        write_pointers=write_pointers,
        unread_counts=unread_counts,
        raw_hex=data[:INDEX_BLOCK_SIZE].hex(),
    )


def parse_slot_profiles(
    header_bytes: bytes, base_addr: int = ADDR_HEADER_PROFILE_BASE
) -> list[ScaleSlotProfile]:
    """Parse per-slot profile metadata from the EEPROM header (0x01D0..0x02BF).

    Each slot occupies a 24-byte (0x18) or 48-byte settings block depending on firmware
    revision; we probe the standard 24-byte stride starting at 0x01D0 (or offset +0x30
    within each 0x38/0x18 slot block) defensively and return None for erased fields.
    """
    profiles: list[ScaleSlotProfile] = []
    # Standard WLC3.0 slot settings blocks: 4 slots of 24 bytes starting at 0x01D0
    # Layout within 24-byte block (when populated):
    #   +0: birth_year - 1900, +1: birth_month, +2: birth_day,
    #   +3: sex (bit 0), +4..5: height_01cm
    stride = 24
    for slot_idx in range(1, 5):
        off = (slot_idx - 1) * stride
        if base_addr != ADDR_HEADER_PROFILE_BASE:
            off = (slot_idx - 1) * stride
        if off + 6 > len(header_bytes):
            profiles.append(ScaleSlotProfile(slot_index=slot_idx))
            continue
        block = header_bytes[off : off + stride]
        if all(b in (0x00, 0xFF) for b in block[:6]):
            profiles.append(ScaleSlotProfile(slot_index=slot_idx))
            continue

        year_off = block[0]
        month = block[1]
        day = block[2]
        birth_date: str | None = None
        if 1 <= year_off <= 199 and 1 <= month <= 12 and 1 <= day <= 31:
            try:
                birth_date = datetime.date(1900 + year_off, month, day).isoformat()
            except ValueError:
                birth_date = None

        sex_byte = block[3]
        sex: str | None = None
        if sex_byte in (0, 1):
            sex = "M" if (sex_byte & 0x01) else "F"

        raw_height = int.from_bytes(block[4:6], "big")
        height_cm: float | None = None
        if 500 <= raw_height <= 2500:
            height_cm = round(raw_height * 0.1, 1)

        profiles.append(
            ScaleSlotProfile(
                slot_index=slot_idx,
                birth_date=birth_date,
                sex=sex,
                height_cm=height_cm,
            )
        )
    return profiles


class _WlpSession:
    """Internal async WLP session over 4-channel TX/RX + unlock characteristic."""

    def __init__(
        self,
        transport: ScaleTransportProtocol,
        timeout_sec: float = DEFAULT_WLP_TIMEOUT_SEC,
    ) -> None:
        self._transport = transport
        self._timeout_sec = timeout_sec
        self._unlock_q: asyncio.Queue[bytes] = asyncio.Queue()
        self._rx_q: asyncio.Queue[bytes] = asyncio.Queue()
        self._rx_buf: list[bytes | None] = [None] * len(WLP_RX_CHARS)

    def _on_unlock(self, data: bytes) -> None:
        self._unlock_q.put_nowait(data)

    def _make_rx_cb(self, idx: int) -> Callable[[bytes], None]:
        def _on_rx(data: bytes) -> None:
            self._rx_buf[idx] = data
            first = self._rx_buf[0]
            if not first:
                return
            needed_channels = (first[0] + WLP_CHANNEL_WIDTH - 1) // WLP_CHANNEL_WIDTH
            if not (1 <= needed_channels <= len(WLP_RX_CHARS)):
                return
            if all(self._rx_buf[i] is not None for i in range(needed_channels)):
                assembled = b"".join(self._rx_buf[i] or b"" for i in range(needed_channels))
                for i in range(len(self._rx_buf)):
                    self._rx_buf[i] = None
                self._rx_q.put_nowait(assembled)

        return _on_rx

    async def open_notifications(self) -> None:
        await self._transport.start_notify(CHR_UNLOCK_UUID, self._on_unlock)
        for idx, cuuid in enumerate(WLP_RX_CHARS):
            await self._transport.start_notify(cuuid, self._make_rx_cb(idx))

    async def close_notifications(self) -> None:
        for cuuid in (CHR_UNLOCK_UUID, *WLP_RX_CHARS):
            with contextlib.suppress(Exception):
                await self._transport.stop_notify(cuuid)

    async def program_new_key(self) -> bytes:
        await self._transport.write_gatt_char(
            CHR_UNLOCK_UUID, bytes([0x02]) + bytes(16), response=True
        )
        ack = await asyncio.wait_for(self._unlock_q.get(), timeout=self._timeout_sec)
        if len(ack) < 2 or ((ack[0] << 8) | ack[1]) != ACK_KEY_PROGRAMMING:
            raise WlpUnlockError(f"Key programming rejected: {ack.hex(' ')}")
        new_key = os.urandom(16)
        await self._transport.write_gatt_char(
            CHR_UNLOCK_UUID, bytes([0x00]) + new_key, response=True
        )
        ack2 = await asyncio.wait_for(self._unlock_q.get(), timeout=self._timeout_sec)
        if len(ack2) < 2 or ((ack2[0] << 8) | ack2[1]) != ACK_KEY_WRITTEN:
            raise WlpUnlockError(f"Write key failed: {ack2.hex(' ')}")
        return new_key

    async def unlock(self, key: bytes) -> None:
        await self._transport.write_gatt_char(CHR_UNLOCK_UUID, bytes([0x01]) + key, response=True)
        ack = await asyncio.wait_for(self._unlock_q.get(), timeout=self._timeout_sec)
        if len(ack) < 2 or ((ack[0] << 8) | ack[1]) != ACK_UNLOCKED:
            raise WlpUnlockError(f"WLP unlock rejected: {ack.hex(' ')}")

    async def send_wlp(self, cmd: bytes) -> tuple[int, int, bytes, int]:
        for i in range(len(self._rx_buf)):
            self._rx_buf[i] = None
        for idx in range(0, len(cmd), WLP_CHANNEL_WIDTH):
            ch_idx = idx // WLP_CHANNEL_WIDTH
            await self._transport.write_gatt_char(
                WLP_TX_CHARS[ch_idx], cmd[idx : idx + WLP_CHANNEL_WIDTH], response=True
            )
        while True:
            raw_frame = await asyncio.wait_for(self._rx_q.get(), timeout=self._timeout_sec)
            parsed = wlp_parse_response(raw_frame)
            if parsed is not None:
                return parsed
            raise WlpFrameError(f"Corrupted WLP response frame: {raw_frame.hex(' ')}")

    async def start_transmission(self) -> None:
        rtype, _, _, _ = await self.send_wlp(wlp_build_start_transmission())
        if rtype != WLP_TYPE_START:
            raise OmronWlpError(f"startTransmission failed: type=0x{rtype:04X}")

    async def end_transmission(self) -> None:
        try:
            await self.send_wlp(wlp_build_end_transmission())
        except Exception as exc:
            LOGGER.debug("Ignoring endTransmission error during cleanup: %s", exc)

    async def read_eeprom(self, addr: int, length: int) -> bytes:
        out = bytearray()
        cursor = 0
        while cursor < length:
            chunk = min(WLP_MAX_READ_BLOCK, length - cursor)
            cur_addr = addr + cursor
            rtype, _raddr, data, _res = await self.send_wlp(wlp_build_read_eeprom(cur_addr, chunk))
            if rtype != WLP_TYPE_READ:
                raise OmronWlpError(f"EEPROM read failed at 0x{cur_addr:04X}: type=0x{rtype:04X}")
            accepted = min(chunk, len(data))
            out.extend(data[:accepted])
            if accepted < chunk:
                out.extend(b"\xff" * (chunk - accepted))
            cursor += chunk
        return bytes(out)


class OmronWlpDriver:
    """Strictly read-only-after-unlock WLP driver for Omron KRD-703T / HBF-702T."""

    driver_id = "omron_krd703t_wlp"
    display_name = "Omron KRD-703T / HBF-702T"

    def __init__(self, timeout_sec: float = DEFAULT_WLP_TIMEOUT_SEC) -> None:
        self._timeout_sec = timeout_sec

    def matches_advertisement(
        self,
        name: str | None,
        manufacturer_data: dict[int, bytes],
        service_uuids: list[str],
    ) -> bool:
        lower_name = (name or "").strip().lower()
        name_hit = any(hint in lower_name for hint in OMRON_NAME_HINTS)
        mfg_hit = OMRON_COMPANY_ID in manufacturer_data
        uuids_lower = {u.lower() for u in service_uuids}
        svc_hit = SVC_WEIGHT_SCALE_UUID in uuids_lower or SVC_OMRON_WLP_UUID in uuids_lower
        return bool(mfg_hit or (name_hit and (svc_hit or "blesmart" in lower_name)))

    async def _read_battery_and_dis(
        self, transport: ScaleTransportProtocol
    ) -> tuple[int | None, ScaleDeviceInfo]:
        battery_pct: int | None = None
        try:
            raw_bat = await transport.read_gatt_char(CHR_BATTERY_LEVEL_UUID)
            if raw_bat:
                val = int(raw_bat[0])
                if 0 <= val <= 100:
                    battery_pct = val
        except Exception as exc:
            LOGGER.debug("Battery level read unavailable: %s", exc)

        async def _read_str(char_uuid: str) -> str | None:
            try:
                raw = await transport.read_gatt_char(char_uuid)
                text = raw.decode("utf-8", errors="ignore").strip("\x00 ").strip()
                return text or None
            except Exception:
                return None

        device_info = ScaleDeviceInfo(
            manufacturer=await _read_str(CHR_DIS_MANUFACTURER_UUID),
            model_number=await _read_str(CHR_DIS_MODEL_UUID),
            firmware_revision=await _read_str(CHR_DIS_FW_UUID),
            hardware_revision=await _read_str(CHR_DIS_HW_UUID),
            software_revision=await _read_str(CHR_DIS_SW_UUID),
        )
        return battery_pct, device_info

    async def pair(
        self,
        transport: ScaleTransportProtocol,
        secret_store: ScaleSecretStoreProtocol,
        device_mac: str,
    ) -> bytes:
        try:
            await transport.pair()
        except Exception as exc:
            LOGGER.debug("transport.pair() skipped or already bonded: %s", exc)

        session = _WlpSession(transport, timeout_sec=self._timeout_sec)
        await session.open_notifications()
        try:
            key = await session.program_new_key()
            secret_store.save_key(device_mac, key)
            return key
        finally:
            await session.close_notifications()

    async def sync(
        self,
        transport: ScaleTransportProtocol,
        secret_store: ScaleSecretStoreProtocol,
        device_mac: str,
        slots: list[int] | None = None,
        timezone_name: str = "UTC",
    ) -> ScaleSyncResult:
        key = secret_store.load_key(device_mac)
        if key is None:
            raise WlpUnlockError(
                f"No WLP pairing key found for {device_mac}; pair the scale first."
            )

        battery_pct, device_info = await self._read_battery_and_dis(transport)

        session = _WlpSession(transport, timeout_sec=self._timeout_sec)
        await session.open_notifications()
        started = False
        try:
            await session.unlock(key)
            await session.start_transmission()
            started = True

            raw_index = await session.read_eeprom(ADDR_INDEX_BLOCK, INDEX_BLOCK_SIZE)
            index_block = parse_index_block(raw_index)

            raw_header = await session.read_eeprom(ADDR_HEADER_PROFILE_BASE, HEADER_PROFILE_LENGTH)
            slot_profiles = parse_slot_profiles(raw_header)

            target_slots = slots if slots is not None else [1, 2, 3, 4]
            records: list[ScaleRecord] = []
            for slot_idx in target_slots:
                if not (1 <= slot_idx <= 4):
                    raise ValueError(f"Slot index must be 1..4, got {slot_idx}")
                raw_slot = await session.read_eeprom(
                    WLP_SLOT_BASES_703T[slot_idx - 1],
                    WLP_RECORD_SIZE_703T * WLP_RECORDS_PER_SLOT,
                )
                for rec_i in range(WLP_RECORDS_PER_SLOT):
                    chunk = raw_slot[
                        rec_i * WLP_RECORD_SIZE_703T : (rec_i + 1) * WLP_RECORD_SIZE_703T
                    ]
                    decoded = decode_record_703t(
                        chunk, slot_index=slot_idx, timezone_name=timezone_name
                    )
                    if decoded is not None:
                        records.append(decoded)

            records.sort(key=lambda r: (r.measured_ts_utc, r.slot_index))
            return ScaleSyncResult(
                device_mac=device_mac,
                driver_id=self.driver_id,
                records=records,
                slot_profiles=slot_profiles,
                battery_pct=battery_pct,
                device_info=device_info,
                index_block=index_block,
            )
        finally:
            if started:
                await session.end_transmission()
            await session.close_notifications()

    async def inspect(
        self,
        transport: ScaleTransportProtocol,
        secret_store: ScaleSecretStoreProtocol,
        device_mac: str,
        include_records: bool = False,
        timezone_name: str = "UTC",
    ) -> ScaleInspectResult:
        services = transport.get_service_uuids()
        battery_pct, device_info = await self._read_battery_and_dis(transport)
        key = secret_store.load_key(device_mac)
        if key is None:
            return ScaleInspectResult(
                device_mac=device_mac,
                driver_id=self.driver_id,
                services=services,
                battery_pct=battery_pct,
                device_info=device_info,
                unlock_ok=False,
            )

        session = _WlpSession(transport, timeout_sec=self._timeout_sec)
        await session.open_notifications()
        started = False
        unlock_ok = False
        index_block: ScaleIndexBlock | None = None
        slot_profiles: list[ScaleSlotProfile] = []
        records_by_slot: dict[int, list[ScaleRecord]] = {}
        try:
            await session.unlock(key)
            unlock_ok = True
            await session.start_transmission()
            started = True

            raw_index = await session.read_eeprom(ADDR_INDEX_BLOCK, INDEX_BLOCK_SIZE)
            index_block = parse_index_block(raw_index)

            raw_header = await session.read_eeprom(ADDR_HEADER_PROFILE_BASE, HEADER_PROFILE_LENGTH)
            slot_profiles = parse_slot_profiles(raw_header)

            if include_records:
                for slot_idx in (1, 2, 3, 4):
                    raw_slot = await session.read_eeprom(
                        WLP_SLOT_BASES_703T[slot_idx - 1],
                        WLP_RECORD_SIZE_703T * WLP_RECORDS_PER_SLOT,
                    )
                    slot_recs: list[ScaleRecord] = []
                    for rec_i in range(WLP_RECORDS_PER_SLOT):
                        chunk = raw_slot[
                            rec_i * WLP_RECORD_SIZE_703T : (rec_i + 1) * WLP_RECORD_SIZE_703T
                        ]
                        decoded = decode_record_703t(
                            chunk, slot_index=slot_idx, timezone_name=timezone_name
                        )
                        if decoded is not None:
                            slot_recs.append(decoded)
                    slot_recs.sort(key=lambda r: r.measured_ts_utc)
                    records_by_slot[slot_idx] = slot_recs

            return ScaleInspectResult(
                device_mac=device_mac,
                driver_id=self.driver_id,
                services=services,
                battery_pct=battery_pct,
                device_info=device_info,
                unlock_ok=unlock_ok,
                index_block=index_block,
                slot_profiles=slot_profiles,
                records_by_slot=records_by_slot,
            )
        finally:
            if started:
                await session.end_transmission()
            await session.close_notifications()

    async def push_profile(
        self,
        transport: ScaleTransportProtocol,
        slot_index: int,
        *,
        birth_date: str | None = None,
        sex: str | None = None,
        height_cm: float | None = None,
        consent_code: int = 0,
    ) -> None:
        """Push user profile metadata to a scale slot via bonded 0x181C User Data Service."""
        if not (1 <= slot_index <= 4):
            raise ValueError(f"Slot index must be 1..4, got {slot_index}")
        if birth_date is None and sex is None and height_cm is None:
            return

        dob_payload = encode_uds_dob(birth_date) if birth_date is not None else None
        gender_payload = encode_uds_gender(sex) if sex is not None else None
        height_payload = encode_uds_height(height_cm) if height_cm is not None else None

        try:
            await transport.pair()
        except Exception as exc:
            LOGGER.debug("transport.pair() skipped or already bonded: %s", exc)

        ucp_queue: asyncio.Queue[bytes] = asyncio.Queue()

        def _on_ucp(data: bytes) -> None:
            ucp_queue.put_nowait(data)

        await transport.start_notify(CHR_UDS_UCP_UUID, _on_ucp)
        try:
            consent_cmd = bytes([0x02, slot_index & 0xFF]) + consent_code.to_bytes(2, "little")
            await transport.write_gatt_char(CHR_UDS_UCP_UUID, consent_cmd, response=True)
            resp = await asyncio.wait_for(ucp_queue.get(), timeout=self._timeout_sec)
            if len(resp) < 3 or resp[0] != 0x20 or resp[1] != 0x02:
                raise OmronWlpError(f"Unexpected UDS UCP response: {resp.hex()}")
            if resp[2] != 0x01:
                raise OmronWlpError(
                    f"UDS Consent rejected for slot {slot_index} (status=0x{resp[2]:02X})"
                )

            if dob_payload is not None:
                await transport.write_gatt_char(CHR_UDS_DOB_UUID, dob_payload, response=True)
            if gender_payload is not None:
                await transport.write_gatt_char(CHR_UDS_GENDER_UUID, gender_payload, response=True)
            if height_payload is not None:
                await transport.write_gatt_char(CHR_UDS_HEIGHT_UUID, height_payload, response=True)

            cur_inc = 0
            with contextlib.suppress(Exception):
                raw_inc = await transport.read_gatt_char(CHR_UDS_DB_CHANGE_INC_UUID)
                if len(raw_inc) >= 4:
                    cur_inc = int.from_bytes(raw_inc[:4], "little")
            next_inc = (cur_inc + 1) & 0xFFFFFFFF
            await transport.write_gatt_char(
                CHR_UDS_DB_CHANGE_INC_UUID, next_inc.to_bytes(4, "little"), response=True
            )
        finally:
            with contextlib.suppress(Exception):
                await transport.stop_notify(CHR_UDS_UCP_UUID)


def encode_uds_dob(birth_date: str) -> bytes:
    """Encode YYYY-MM-DD into Bluetooth SIG 0x2A85 Date of Birth (uint16 LE year, uint8 m, d)."""
    parts = birth_date.strip().split("-")
    if len(parts) != 3:
        raise ValueError(f"Invalid birth_date '{birth_date}'; expected YYYY-MM-DD")
    year, month, day = int(parts[0]), int(parts[1]), int(parts[2])
    if not (1900 <= year <= 2100 and 1 <= month <= 12 and 1 <= day <= 31):
        raise ValueError(f"Out-of-range birth_date '{birth_date}'")
    return struct.pack("<HBB", year, month, day)


def encode_uds_gender(sex: str) -> bytes:
    """Encode sex ('M'/'F'/'U') into Bluetooth SIG 0x2A8C Gender (0=M, 1=F, 2=Unspecified)."""
    norm = sex.strip().upper()
    if norm in ("M", "MALE"):
        return b"\x00"
    if norm in ("F", "FEMALE"):
        return b"\x01"
    if norm in ("U", "UNSPECIFIED", "OTHER"):
        return b"\x02"
    raise ValueError(f"Invalid sex '{sex}'; expected M, F, or U")


def encode_uds_height(height_cm: float) -> bytes:
    """Encode height_cm into Bluetooth SIG 0x2A8E Height (uint16 LE in 0.01 m / 1 cm)."""
    val = round(float(height_cm))
    if not (50 <= val <= 250):
        raise ValueError(f"Out-of-range height_cm {height_cm}; expected 50..250 cm")
    return struct.pack("<H", val)


DEFAULT_OMRON_WLP_DRIVER: Any = register_scale_driver(OmronWlpDriver())
