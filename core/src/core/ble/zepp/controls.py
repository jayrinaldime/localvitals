"""Control modules for Amazfit Helio Strap: Vibrate (Mod 24), Settings (Mod 10), Clock (0x2A2B)."""

from __future__ import annotations

import datetime
import struct
from typing import Any

from core.ble.zepp.channel_v2 import ChannelV2Client, ZeppProtocolError
from core.ble.zepp.constants import (
    CHAR_STD_CURRENT_TIME,
    MOD_MOTOR_VIBRATE,
    MOD_SETTINGS,
    SETTINGS_CAT_HEALTH,
    SETTINGS_FTYPE_BOOL,
    SETTINGS_FTYPE_ENUM,
    SETTINGS_FTYPE_INT,
    SETTINGS_FTYPE_TIME,
)
from core.ble.zepp.decoders import encode_current_time_0x2a2b


def build_vibrate_payload(pattern: list[tuple[int, int]] | None = None) -> bytes:
    """Build MotorVibrateModule (Mod 24) payload: [0x03, 0x00, 0x01, 0x01, N, (on, off)*]."""
    pairs = pattern if pattern is not None else [(300, 200), (300, 200)]
    buf = bytearray([0x03, 0x00, 0x01, 0x01, len(pairs) & 0xFF])
    for on_ms, off_ms in pairs:
        buf.extend(struct.pack("<HH", max(0, min(65535, on_ms)), max(0, min(65535, off_ms))))
    return bytes(buf)


def build_settings_query_values(
    category: int = SETTINGS_CAT_HEALTH, field_ids: list[int] | None = None
) -> bytes:
    """Build SettingsModule (Mod 10) value query: [0x03, 0x00, cat, count, fid...]."""
    fids = field_ids or []
    return bytes([0x03, 0x00, category & 0xFF, len(fids) & 0xFF, *(f & 0xFF for f in fids)])


def build_settings_query_schema(category: int = SETTINGS_CAT_HEALTH) -> bytes:
    """Build SettingsModule (Mod 10) schema query: [0x03, 0x01, cat, 0x00]."""
    return bytes([0x03, 0x01, category & 0xFF, 0x00])


def build_settings_write(
    items: list[tuple[int, int, Any]],
    *,
    category: int = SETTINGS_CAT_HEALTH,
    version: int = 3,
) -> bytes:
    """Build SettingsModule (Mod 10) write: [0x05, cat, ver, 0x00, count, (fid, ftype, val)*]."""
    buf = bytearray([0x05, category & 0xFF, version & 0xFF, 0x00, len(items) & 0xFF])
    for fid, ftype, val in items:
        buf.append(fid & 0xFF)
        buf.append(ftype & 0xFF)
        if ftype == SETTINGS_FTYPE_BOOL:
            buf.append(1 if bool(val) else 0)
        elif ftype == SETTINGS_FTYPE_ENUM:
            buf.append(int(val) & 0xFF)
        elif ftype == SETTINGS_FTYPE_INT:
            buf.extend(struct.pack("<I", int(val)))
        elif ftype == SETTINGS_FTYPE_TIME:
            hr, mn = val
            buf.extend(bytes([int(hr) & 0xFF, int(mn) & 0xFF]))
        else:
            raise ValueError(f"Unsupported SettingsModule ftype: 0x{ftype:02x}")
    return bytes(buf)


def parse_settings_values_response(resp: bytes) -> dict[int, int | bool | tuple[int, int]]:
    """Parse SettingsModule V5 (Mod 10) [0x04, 0x01, cat, ver, flags, count, fields...]."""
    if len(resp) < 6 or resp[0] != 0x04 or resp[1] != 0x01:
        return {}
    count = resp[5]
    pos = 6
    parsed: dict[int, int | bool | tuple[int, int]] = {}
    for _ in range(count):
        if pos + 2 > len(resp):
            break
        fid = resp[pos]
        ftype = resp[pos + 1]
        pos += 2
        if ftype == SETTINGS_FTYPE_BOOL and pos + 3 <= len(resp):
            parsed[fid] = bool(resp[pos])
            pos += 3
        elif ftype == SETTINGS_FTYPE_ENUM and pos + 3 <= len(resp):
            parsed[fid] = resp[pos]
            pos += 3
        elif ftype == SETTINGS_FTYPE_INT and pos + 4 <= len(resp):
            parsed[fid] = struct.unpack_from("<H", resp, pos)[0]
            pos += 4
        elif ftype == 0x03 and pos + 6 <= len(resp):
            parsed[fid] = struct.unpack_from("<I", resp, pos)[0]
            pos += 6
        elif ftype == SETTINGS_FTYPE_TIME and pos + 4 <= len(resp):
            parsed[fid] = (resp[pos], resp[pos + 1])
            pos += 4
        else:
            break
    return parsed


async def trigger_vibrate(
    chv2: ChannelV2Client,
    *,
    pattern: list[tuple[int, int]] | None = None,
    timeout: float = 10.0,
) -> None:
    """Send encrypted MotorVibrateModule (Mod 24) command and check [0x04, 0x01]."""
    resp = await chv2.request(
        MOD_MOTOR_VIBRATE,
        build_vibrate_payload(pattern),
        expected_prefix=b"\x04",
        encrypted=True,
        timeout=timeout,
    )
    if len(resp) < 2 or resp[1] != 0x01:
        raise ZeppProtocolError(f"MotorVibrateModule rejected request: {resp.hex()}")


async def read_health_settings(
    chv2: ChannelV2Client,
    *,
    timeout: float = 10.0,
) -> dict[int, int | bool | tuple[int, int]]:
    """Read all HEALTH (cat=0x08) settings via encrypted Mod 10."""
    resp = await chv2.request(
        MOD_SETTINGS,
        build_settings_query_values(SETTINGS_CAT_HEALTH),
        expected_prefix=b"\x04",
        encrypted=True,
        timeout=timeout,
    )
    return parse_settings_values_response(resp)


async def write_health_settings(
    chv2: ChannelV2Client,
    items: list[tuple[int, int, Any]],
    *,
    timeout: float = 10.0,
) -> None:
    """Write HEALTH (cat=0x08, ver=3) settings via encrypted Mod 10."""
    if not items:
        return
    resp = await chv2.request(
        MOD_SETTINGS,
        build_settings_write(items, category=SETTINGS_CAT_HEALTH, version=3),
        expected_prefix=b"\x06",
        encrypted=True,
        timeout=timeout,
    )
    if len(resp) < 2 or resp[1] != 0x01:
        raise ZeppProtocolError(f"SettingsModule write failed: {resp.hex()}")


async def write_current_time(
    chv2: ChannelV2Client,
    dt: datetime.datetime | None = None,
) -> None:
    """Write current local time + tz_q to standard BLE Current Time characteristic (0x2A2B)."""
    now = dt if dt is not None else datetime.datetime.now().astimezone()
    payload = encode_current_time_0x2a2b(now)
    await chv2.transport.write_gatt_char(CHAR_STD_CURRENT_TIME, payload, response=True)
