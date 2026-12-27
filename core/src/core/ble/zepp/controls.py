"""Control modules for Amazfit Helio Strap: Vibrate (Mod 24), Settings (Mod 10), Clock (0x2A2B)."""

from __future__ import annotations

import datetime
import struct
from dataclasses import dataclass
from typing import Any

from core.ble.zepp.channel_v2 import ChannelV2Client, ZeppProtocolError
from core.ble.zepp.constants import (
    CHAR_STD_CURRENT_TIME,
    MOD_ALARM,
    MOD_MOTOR_VIBRATE,
    MOD_READINESS,
    MOD_SETTINGS,
    MOD_USER_INFO,
    SETTINGS_CAT_HEALTH,
    SETTINGS_FTYPE_BOOL,
    SETTINGS_FTYPE_ENUM,
    SETTINGS_FTYPE_INT,
    SETTINGS_FTYPE_TIME,
    USER_INFO_BIT_BIRTHDAY,
    USER_INFO_BIT_GENDER,
    USER_INFO_BIT_HEIGHT,
    USER_INFO_BIT_WEIGHT,
)
from core.ble.zepp.decoders import (
    ZeppReadinessScore,
    decode_readiness_score_mod73,
    encode_current_time_0x2a2b,
)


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


# ---------------------------------------------------------------------------
# AlarmModule (Mod 15 / 0x000F, Unencrypted)
# ---------------------------------------------------------------------------


@dataclass(frozen=True)
class ZeppAlarmRecord:
    alarm_id: int
    hour: int
    minute: int
    repeat_mask: int = 0
    enabled: bool = True
    smart: bool = False
    snooze: bool = False
    title: str = ""
    tag: int = 0


def _encode_alarm_record(rec: ZeppAlarmRecord, *, include_title: bool = True) -> bytes:
    buf = bytearray()
    if include_title:
        buf.extend(rec.title.encode("utf-8")[:63])
        buf.append(0x00)
    flags = (1 if rec.enabled else 0) | (2 if rec.smart else 0) | (4 if rec.snooze else 0)
    buf.extend(
        struct.pack(
            "<BBBBIBB",
            flags,
            rec.alarm_id & 0xFF,
            rec.hour & 0xFF,
            rec.minute & 0xFF,
            rec.repeat_mask & 0xFFFFFFFF,
            rec.tag & 0xFF,
            0x00,
        )
    )
    return bytes(buf)


def build_alarm_list_query() -> bytes:
    return b"\x09"


def build_alarm_add_payload(alarms: list[ZeppAlarmRecord], *, include_title: bool = True) -> bytes:
    buf = bytearray([0x03, len(alarms) & 0xFF])
    for rec in alarms:
        buf.extend(_encode_alarm_record(rec, include_title=include_title))
    return bytes(buf)


def build_alarm_modify_payload(
    alarms: list[ZeppAlarmRecord], *, include_title: bool = True
) -> bytes:
    buf = bytearray([0x07, len(alarms) & 0xFF])
    for rec in alarms:
        buf.extend(_encode_alarm_record(rec, include_title=include_title))
    return bytes(buf)


def build_alarm_delete_payload(alarm_ids: list[int]) -> bytes:
    return bytes([0x05, len(alarm_ids) & 0xFF, *(aid & 0xFF for aid in alarm_ids)])


def build_alarm_clear_payload() -> bytes:
    return b"\x0b"


def parse_alarm_list_response(resp: bytes, *, has_title: bool = True) -> list[ZeppAlarmRecord]:
    """Parse AlarmModule (Mod 15) [0x0A, count, <record>*]."""
    if len(resp) < 2 or resp[0] != 0x0A:
        return []
    count = resp[1]
    pos = 2
    out: list[ZeppAlarmRecord] = []
    for _ in range(count):
        title = ""
        if has_title:
            nul = resp.find(b"\x00", pos)
            if nul == -1:
                break
            title = resp[pos:nul].decode("utf-8", errors="ignore")
            pos = nul + 1
        if pos + 10 > len(resp):
            break
        flags, aid, hr, mn, rep_mask, tag, _res = struct.unpack_from("<BBBBIBB", resp, pos)
        pos += 10
        if 0 <= hr <= 23 and 0 <= mn <= 59:
            out.append(
                ZeppAlarmRecord(
                    alarm_id=aid,
                    hour=hr,
                    minute=mn,
                    repeat_mask=rep_mask,
                    enabled=bool(flags & 0x01),
                    smart=bool(flags & 0x02),
                    snooze=bool(flags & 0x04),
                    title=title,
                    tag=tag,
                )
            )
    return out


async def list_alarms(chv2: ChannelV2Client, *, timeout: float = 10.0) -> list[ZeppAlarmRecord]:
    resp = await chv2.request(
        MOD_ALARM,
        build_alarm_list_query(),
        expected_prefix=b"\x0a",
        encrypted=False,
        timeout=timeout,
    )
    return parse_alarm_list_response(resp)


async def add_alarms(
    chv2: ChannelV2Client, alarms: list[ZeppAlarmRecord], *, timeout: float = 10.0
) -> None:
    if not alarms:
        return
    resp = await chv2.request(
        MOD_ALARM,
        build_alarm_add_payload(alarms),
        expected_prefix=b"\x04",
        encrypted=False,
        timeout=timeout,
    )
    if len(resp) < 2 or resp[1] != 0x01:
        raise ZeppProtocolError(f"AlarmModule add failed: {resp.hex()}")


async def modify_alarms(
    chv2: ChannelV2Client, alarms: list[ZeppAlarmRecord], *, timeout: float = 10.0
) -> None:
    if not alarms:
        return
    resp = await chv2.request(
        MOD_ALARM,
        build_alarm_modify_payload(alarms),
        expected_prefix=b"\x08",
        encrypted=False,
        timeout=timeout,
    )
    if len(resp) < 2 or resp[1] != 0x01:
        raise ZeppProtocolError(f"AlarmModule modify failed: {resp.hex()}")


async def delete_alarms(
    chv2: ChannelV2Client, alarm_ids: list[int], *, timeout: float = 10.0
) -> None:
    if not alarm_ids:
        return
    resp = await chv2.request(
        MOD_ALARM,
        build_alarm_delete_payload(alarm_ids),
        expected_prefix=b"\x06",
        encrypted=False,
        timeout=timeout,
    )
    if len(resp) < 2 or resp[1] != 0x01:
        raise ZeppProtocolError(f"AlarmModule delete failed: {resp.hex()}")


# ---------------------------------------------------------------------------
# UserInfoModule (Mod 23 / 0x0017, Encrypted)
# ---------------------------------------------------------------------------


def build_user_info_read(mask: int = 0x07FF) -> bytes:
    return b"\x03" + struct.pack("<I", mask & 0xFFFFFFFF)


def build_user_info_write(
    *,
    birth_date: str | None = None,
    sex: str | None = None,
    height_cm: float | None = None,
    weight_kg: float | None = None,
) -> bytes:
    """Build UserInfoModule (Mod 23) write payload: [0x01, mask(u32), fields...]."""
    mask = 0
    body = bytearray()
    if birth_date and len(birth_date) >= 10:
        try:
            dt = datetime.date.fromisoformat(birth_date[:10])
            mask |= USER_INFO_BIT_BIRTHDAY
            body.extend(struct.pack("<hBB", dt.year, dt.month, dt.day))
        except ValueError:
            pass
    if sex is not None:
        s_norm = sex.strip().lower()
        gender_byte = 0 if s_norm in {"male", "m"} else (1 if s_norm in {"female", "f"} else 2)
        mask |= USER_INFO_BIT_GENDER
        body.append(gender_byte)
    if height_cm is not None and height_cm > 0:
        mask |= USER_INFO_BIT_HEIGHT
        body.extend(struct.pack("<H", int(round(height_cm))))
    if weight_kg is not None and weight_kg > 0:
        mask |= USER_INFO_BIT_WEIGHT
        body.extend(struct.pack("<H", int(round(weight_kg * 200))))
    return b"\x01" + struct.pack("<I", mask) + bytes(body)


async def write_user_biometrics(
    chv2: ChannelV2Client,
    *,
    birth_date: str | None = None,
    sex: str | None = None,
    height_cm: float | None = None,
    weight_kg: float | None = None,
    timeout: float = 10.0,
) -> None:
    payload = build_user_info_write(
        birth_date=birth_date, sex=sex, height_cm=height_cm, weight_kg=weight_kg
    )
    if struct.unpack_from("<I", payload, 1)[0] == 0:
        return
    resp = await chv2.request(
        MOD_USER_INFO,
        payload,
        expected_prefix=b"\x02",
        encrypted=True,
        timeout=timeout,
    )
    if len(resp) < 2 or resp[1] != 0x01:
        raise ZeppProtocolError(f"UserInfoModule write failed: {resp.hex()}")


# ---------------------------------------------------------------------------
# ReadinessModule (Mod 73 / 0x0049, Unencrypted)
# ---------------------------------------------------------------------------


def build_readiness_score_query(since_ts: int) -> bytes:
    return b"\x08" + struct.pack("<I", max(0, since_ts))


async def read_readiness_scores(
    chv2: ChannelV2Client,
    since_ts: int,
    *,
    timeout: float = 10.0,
) -> list[ZeppReadinessScore]:
    resp = await chv2.request(
        MOD_READINESS,
        build_readiness_score_query(since_ts),
        expected_prefix=b"\x09",
        encrypted=False,
        timeout=timeout,
    )
    return decode_readiness_score_mod73(resp)
