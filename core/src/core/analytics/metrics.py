"""Derived daily health metrics (RHR, Overnight HRV, Sleep Efficiency, Wear Coverage, Zones)."""

from __future__ import annotations

import datetime as dt
import math
from collections.abc import Sequence

from core.queries.schemas import HrZoneBreakdown, StressZoneBreakdown


def slot_to_hhmm(slot_index: int, step_minutes: int) -> str:
    total_min = slot_index * step_minutes
    hh = (total_min // 60) % 24
    mm = total_min % 60
    return f"{hh:02d}:{mm:02d}"


def stress_zone_for_value(value: int) -> str:
    if value < 30:
        return "relaxed"
    if value < 60:
        return "normal"
    if value < 80:
        return "medium"
    return "high"


def compute_expected_hr_slots(local_date: str, today_str: str | None = None) -> int:
    """Return 288 for past days; for today, elapsed 5-min slots (min 1)."""
    now = dt.datetime.now()
    ref_today = today_str or now.strftime("%Y-%m-%d")
    if local_date == ref_today:
        elapsed_slots = (now.hour * 60 + now.minute) // 5 + 1
        return max(1, min(288, elapsed_slots))
    return 288


def compute_wear_coverage(hr_slots_count: int, expected_slots: int) -> float:
    if expected_slots <= 0:
        return 0.0
    return round(min(100.0, 100.0 * hr_slots_count / expected_slots), 1)


def compute_sleep_efficiency(total_min: int, awake_min: int) -> float | None:
    if total_min <= 0:
        return None
    eff = 100.0 * max(0, total_min - awake_min) / total_min
    return round(min(100.0, max(0.0, eff)), 1)


def compute_resting_hr(
    hr_samples: Sequence[tuple[int, int]],
    sleep_window_utc: tuple[int, int] | None = None,
) -> float | None:
    """Compute Resting HR from (ts_utc, bpm) pairs.

    Primary: lowest rolling 30-min (6-sample) mean during main sleep window.
    Fallback: 5th percentile of daily HR readings when >= 24 samples exist.
    """
    if not hr_samples:
        return None

    if sleep_window_utc is not None:
        start_ts, end_ts = sleep_window_utc
        sleep_bpms = [bpm for ts, bpm in sorted(hr_samples) if start_ts <= ts <= end_ts]
        if len(sleep_bpms) >= 6:
            window_means = [sum(sleep_bpms[i : i + 6]) / 6.0 for i in range(len(sleep_bpms) - 5)]
            return round(min(window_means), 1)
        if sleep_bpms:
            return round(percentile(sleep_bpms, 10.0), 1)

    bpms = [bpm for _, bpm in hr_samples]
    if len(bpms) >= 12:
        return round(percentile(bpms, 5.0), 1)
    return round(min(bpms), 1)


def compute_overnight_hrv(
    hrv_samples: Sequence[tuple[int, int, int]],
    sleep_window_utc: tuple[int, int] | None = None,
) -> float | None:
    """Compute overnight HRV from (slot_index, ts_utc, hrv_ms) tuples."""
    if not hrv_samples:
        return None

    if sleep_window_utc is not None:
        start_ts, end_ts = sleep_window_utc
        in_sleep = [val for _, ts, val in hrv_samples if start_ts <= ts <= end_ts]
        if in_sleep:
            return round(sum(in_sleep) / len(in_sleep), 1)

    # Fallback: 00:00-07:00 (slots 0..13)
    nocturnal = [val for slot, _, val in hrv_samples if 0 <= slot <= 13]
    if nocturnal:
        return round(sum(nocturnal) / len(nocturnal), 1)
    return None


def compute_hr_zones(bpms: Sequence[int], max_hr: int = 190) -> HrZoneBreakdown:
    if not bpms or max_hr <= 0:
        return HrZoneBreakdown()
    counts = [0, 0, 0, 0, 0]
    for bpm in bpms:
        ratio = bpm / max_hr
        if ratio < 0.50:
            counts[0] += 1
        elif ratio < 0.60:
            counts[1] += 1
        elif ratio < 0.70:
            counts[2] += 1
        elif ratio < 0.85:
            counts[3] += 1
        else:
            counts[4] += 1
    total = len(bpms)
    return HrZoneBreakdown(
        rest_pct=round(100.0 * counts[0] / total, 1),
        light_pct=round(100.0 * counts[1] / total, 1),
        moderate_pct=round(100.0 * counts[2] / total, 1),
        vigorous_pct=round(100.0 * counts[3] / total, 1),
        peak_pct=round(100.0 * counts[4] / total, 1),
    )


def compute_stress_zones(values: Sequence[int]) -> StressZoneBreakdown:
    if not values:
        return StressZoneBreakdown()
    relaxed = normal = medium = high = 0
    for val in values:
        zone = stress_zone_for_value(val)
        if zone == "relaxed":
            relaxed += 1
        elif zone == "normal":
            normal += 1
        elif zone == "medium":
            medium += 1
        else:
            high += 1
    total = len(values)
    return StressZoneBreakdown(
        relaxed_pct=round(100.0 * relaxed / total, 1),
        normal_pct=round(100.0 * normal / total, 1),
        medium_pct=round(100.0 * medium / total, 1),
        high_pct=round(100.0 * high / total, 1),
    )


def utc_to_local_hour(ts_utc: int, tz_offset_min: int) -> float:
    """Convert UTC epoch + tz offset to local decimal hour in [0, 24)."""
    local_dt = dt.datetime.fromtimestamp(ts_utc + tz_offset_min * 60, tz=dt.UTC)
    return round(local_dt.hour + local_dt.minute / 60.0, 2)


def utc_to_local_hhmm(ts_utc: int, tz_offset_min: int) -> str:
    """Convert UTC epoch + tz offset to local 'HH:MM'."""
    local_dt = dt.datetime.fromtimestamp(ts_utc + tz_offset_min * 60, tz=dt.UTC)
    return f"{local_dt.hour:02d}:{local_dt.minute:02d}"


def resolve_effective_sleep(
    note_start: str | None,
    note_end: str | None,
    watch_start: str | None,
    watch_end: str | None,
) -> tuple[str, str, int] | None:
    """Resolve (start_hhmm, end_hhmm, duration_min) when a note overrides start and/or end.

    Returns None when neither note_start nor note_end is set, or when a complete window
    cannot be formed (e.g., only start is set and no watch wake time exists).
    """
    if not note_start and not note_end:
        return None
    eff_start = note_start or watch_start
    eff_end = note_end or watch_end
    if not eff_start or not eff_end:
        return None
    dur = compute_logged_sleep_duration_min(eff_start, eff_end)
    if dur is None:
        return None
    return (eff_start, eff_end, dur)


def hhmm_to_minutes(hhmm: str | None) -> int | None:
    """Parse 'HH:MM' into minutes since midnight [0, 1439], or None if invalid."""
    if not hhmm or ":" not in hhmm:
        return None
    parts = hhmm.split(":", 1)
    try:
        hours = int(parts[0])
        mins = int(parts[1])
    except ValueError:
        return None
    if not (0 <= hours <= 23 and 0 <= mins <= 59):
        return None
    return hours * 60 + mins


def compute_logged_sleep_duration_min(start: str | None, end: str | None) -> int | None:
    """Compute sleep duration in minutes from 'HH:MM' start/end (handles overnight wrap)."""
    start_m = hhmm_to_minutes(start)
    end_m = hhmm_to_minutes(end)
    if start_m is None or end_m is None:
        return None
    delta = (end_m - start_m) % 1440
    return delta if delta > 0 else None


def hhmm_to_decimal_hour(hhmm: str | None) -> float | None:
    """Convert 'HH:MM' to local decimal hour in [0, 24)."""
    mins = hhmm_to_minutes(hhmm)
    if mins is None:
        return None
    return round(mins / 60.0, 2)


def logged_sleep_window_utc(
    local_date: str,
    start_hhmm: str | None,
    end_hhmm: str | None,
    tz_offset_min: int,
) -> tuple[int, int] | None:
    """Convert a note's logged sleep ('HH:MM' -> 'HH:MM') on local_date to a UTC epoch window."""
    start_m = hhmm_to_minutes(start_hhmm)
    end_m = hhmm_to_minutes(end_hhmm)
    if start_m is None or end_m is None or start_m == end_m:
        return None
    day_dt = dt.date.fromisoformat(local_date)
    midnight_utc = (
        int(dt.datetime(day_dt.year, day_dt.month, day_dt.day, tzinfo=dt.UTC).timestamp())
        - tz_offset_min * 60
    )
    end_ts = midnight_utc + end_m * 60
    if start_m > end_m:
        # Overnight sleep starting the previous local evening
        start_ts = midnight_utc - (1440 - start_m) * 60
    else:
        start_ts = midnight_utc + start_m * 60
    return (start_ts, end_ts)


def percentile(values: Sequence[float | int], p: float) -> float:
    sorted_vals = sorted(float(v) for v in values)
    if not sorted_vals:
        raise ValueError("percentile requires non-empty values")
    if len(sorted_vals) == 1:
        return sorted_vals[0]
    k = (len(sorted_vals) - 1) * (p / 100.0)
    f = math.floor(k)
    c = math.ceil(k)
    if f == c:
        return sorted_vals[int(k)]
    return sorted_vals[f] + (sorted_vals[c] - sorted_vals[f]) * (k - f)


def format_duration_min(minutes: float | int | None) -> str:
    if minutes is None:
        return "—"
    total = int(round(minutes))
    hours, mins = divmod(total, 60)
    if hours <= 0:
        return f"{mins}m"
    return f"{hours}h {mins:02d}m"
