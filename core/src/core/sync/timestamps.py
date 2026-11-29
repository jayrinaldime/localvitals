"""Canonical local-slot and UTC timestamp normalization for watch data."""

from __future__ import annotations

import datetime


def current_local_context(
    now_local: datetime.datetime | None = None,
) -> tuple[datetime.date, int, datetime.tzinfo]:
    """Return (local_date, tz_offset_min, tzinfo) for the host's local timezone."""
    dt = now_local if now_local is not None else datetime.datetime.now().astimezone()
    if dt.tzinfo is None:
        dt = dt.astimezone()
    offset = dt.utcoffset() or datetime.timedelta(0)
    tz_offset_min = int(offset.total_seconds() // 60)
    return dt.date(), tz_offset_min, dt.tzinfo


def date_for_day_offset(anchor_date: datetime.date, day_offset: int) -> datetime.date:
    return anchor_date - datetime.timedelta(days=day_offset)


def slot_to_utc_ts(
    local_date: datetime.date,
    slot_index: int,
    slot_minutes: int,
    tz_offset_min: int,
) -> int:
    """Convert (local_date, slot_index, slot_minutes) to canonical Unix UTC timestamp."""
    tz = datetime.timezone(datetime.timedelta(minutes=tz_offset_min))
    base = datetime.datetime.combine(local_date, datetime.time.min, tzinfo=tz)
    return int((base + datetime.timedelta(minutes=slot_index * slot_minutes)).timestamp())


def local_midnight_query_ts(local_date: datetime.date, tz_offset_min: int) -> int:
    """Compute the u32 LE timestamp expected by cmd 0x15 (local midnight + tz_offset_sec)."""
    tz = datetime.timezone(datetime.timedelta(minutes=tz_offset_min))
    midnight = datetime.datetime.combine(local_date, datetime.time.min, tzinfo=tz)
    return int(midnight.timestamp()) + (tz_offset_min * 60)
