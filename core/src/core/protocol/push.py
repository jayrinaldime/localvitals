"""Unsolicited 0x73 / 0x78 watch push notification parser."""

from __future__ import annotations

from core.protocol.constants import (
    PUSH_SUBTYPE_BATTERY,
    PUSH_SUBTYPE_DRINK_WATER,
    PUSH_SUBTYPE_HIGH_HR,
    PUSH_SUBTYPE_SEDENTARY,
)
from core.schemas import PushEventDTO


def parse_push_packet(packet_16b: bytes) -> PushEventDTO:
    cmd_id = packet_16b[0] & 0x7F
    b = packet_16b[1:15]
    subtype = b[0]

    if subtype == PUSH_SUBTYPE_BATTERY:
        return PushEventDTO(
            cmd_id=cmd_id,
            subtype=subtype,
            raw_hex=packet_16b.hex(),
            battery_pct=b[1],
            is_charging=b[2] == 1,
            event_name="battery_update",
        )
    if subtype == PUSH_SUBTYPE_HIGH_HR:
        return PushEventDTO(
            cmd_id=cmd_id,
            subtype=subtype,
            raw_hex=packet_16b.hex(),
            high_hr_bpm=b[1],
            event_name="high_hr_alert",
        )
    if subtype == PUSH_SUBTYPE_DRINK_WATER:
        return PushEventDTO(
            cmd_id=cmd_id,
            subtype=subtype,
            raw_hex=packet_16b.hex(),
            event_name="drink_water_reminder",
        )
    if subtype == PUSH_SUBTYPE_SEDENTARY:
        return PushEventDTO(
            cmd_id=cmd_id,
            subtype=subtype,
            raw_hex=packet_16b.hex(),
            event_name="sedentary_reminder",
        )
    return PushEventDTO(
        cmd_id=cmd_id,
        subtype=subtype,
        raw_hex=packet_16b.hex(),
        event_name=f"unknown_0x{subtype:02X}",
    )
