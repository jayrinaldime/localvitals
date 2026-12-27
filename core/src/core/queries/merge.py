"""Deterministic multi-watch telemetry merge layer for concurrent watch wear."""

from __future__ import annotations

from collections import defaultdict
from collections.abc import Sequence
from dataclasses import dataclass
from typing import Literal

from sqlalchemy import select
from sqlalchemy.orm import Session

from core.db.models import (
    Activity1m,
    Activity15m,
    DailyActivitySummary,
    DeviceAssignment,
    HeartRate1m,
    HeartRate5m,
    HRV30m,
    SkinTemperature1m,
    SleepSession,
    SpO2Hourly,
    SpO2Reading,
    Stress1m,
    Stress30m,
    User,
)

MergeStrategy = Literal["max", "priority", "average"]


@dataclass(slots=True)
class MergedHrRow:
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    bpm: int


@dataclass(slots=True)
class MergedActivityRow:
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    steps: int
    calories: int
    distance_m: int


@dataclass(slots=True)
class MergedDailySummaryRow:
    local_date: str
    total_steps: int
    running_steps: int
    calories: int
    distance_m: int
    active_seconds: int


@dataclass(slots=True)
class MergedSpO2Row:
    local_date: str
    hour_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    min_spo2: int
    max_spo2: int


@dataclass(slots=True)
class MergedStressRow:
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    stress_value: int


@dataclass(slots=True)
class MergedHrvRow:
    local_date: str
    slot_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    hrv_ms: int


@dataclass(slots=True)
class MergedHr1mRow:
    local_date: str
    minute_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    avg_bpm: int
    min_bpm: int
    max_bpm: int
    sample_count: int


@dataclass(slots=True)
class MergedActivity1mRow:
    local_date: str
    minute_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    steps: int
    intensity: int
    wear_state: str


@dataclass(slots=True)
class MergedStress1mRow:
    local_date: str
    minute_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    stress_value: int


@dataclass(slots=True)
class MergedSkinTemp1mRow:
    local_date: str
    minute_index: int
    bucket_ts_utc: int
    tz_offset_min: int
    temp_c: float
    flags: int


@dataclass(slots=True)
class MergedSpO2ReadingRow:
    local_date: str
    measured_ts_utc: int
    tz_offset_min: int
    spo2_pct: int
    source: str


def resolve_user_in_session(session: Session, user_ref: int | str | None = None) -> User | None:
    """Resolve a user by int ID, slug, or fallback to is_default=1 / first user."""
    if user_ref is not None:
        if isinstance(user_ref, int):
            return session.get(User, user_ref)
        ref = str(user_ref).strip()
        if ref:
            if ref.isdigit():
                by_id = session.get(User, int(ref))
                if by_id is not None:
                    return by_id
            return session.scalar(select(User).where(User.slug == ref.lower()))
    default_user = session.scalar(select(User).where(User.is_default == 1).limit(1))
    if default_user is not None:
        return default_user
    return session.scalar(select(User).order_by(User.user_id.asc()).limit(1))


def get_user_device_priorities(session: Session, user_id: int) -> dict[str, int]:
    """Return {device_mac: priority} (lower = higher priority) for a user's watches."""
    rows = session.scalars(
        select(DeviceAssignment)
        .where(DeviceAssignment.user_id == user_id)
        .order_by(DeviceAssignment.is_active.desc(), DeviceAssignment.assigned_at_utc.desc())
    ).all()
    priorities: dict[str, int] = {}
    for r in rows:
        if r.device_mac not in priorities:
            priorities[r.device_mac] = int(r.priority)
    return priorities


def _prio(mac: str, priorities: dict[str, int] | None) -> tuple[int, str]:
    p = priorities.get(mac, 1000) if priorities else 1000
    return (p, mac)


def merge_hr_5m(
    rows: Sequence[HeartRate5m],
    strategy: str = "max",
    priorities: dict[str, int] | None = None,
) -> list[MergedHrRow]:
    groups: dict[tuple[str, int], list[HeartRate5m]] = defaultdict(list)
    for r in rows:
        groups[(r.local_date, r.slot_index)].append(r)

    out: list[MergedHrRow] = []
    for (ldate, slot), grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(MergedHrRow(ldate, slot, r.bucket_ts_utc, r.tz_offset_min, r.bpm))
            continue
        if strategy == "priority":
            best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
            bpm = best.bpm
        elif strategy == "average":
            best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
            bpm = int(round(sum(x.bpm for x in grp) / len(grp)))
        else:  # "max" (default)
            best = max(grp, key=lambda x: (x.bpm, -_prio(x.source_device_mac, priorities)[0]))
            bpm = best.bpm
        out.append(MergedHrRow(ldate, slot, best.bucket_ts_utc, best.tz_offset_min, bpm))
    return out


def merge_activity_15m(
    rows: Sequence[Activity15m],
    strategy: str = "max",
    priorities: dict[str, int] | None = None,
) -> list[MergedActivityRow]:
    groups: dict[tuple[str, int], list[Activity15m]] = defaultdict(list)
    for r in rows:
        groups[(r.local_date, r.slot_index)].append(r)

    out: list[MergedActivityRow] = []
    for (ldate, slot), grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(
                MergedActivityRow(
                    ldate, slot, r.bucket_ts_utc, r.tz_offset_min, r.steps, r.calories, r.distance_m
                )
            )
            continue
        if strategy == "priority":
            # Prefer highest-priority watch that recorded non-zero activity, else highest priority
            non_zero = [x for x in grp if x.steps > 0 or x.calories > 0]
            pool = non_zero or grp
            best = min(pool, key=lambda x: _prio(x.source_device_mac, priorities))
            out.append(
                MergedActivityRow(
                    ldate,
                    slot,
                    best.bucket_ts_utc,
                    best.tz_offset_min,
                    best.steps,
                    best.calories,
                    best.distance_m,
                )
            )
        elif strategy == "average":
            best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
            out.append(
                MergedActivityRow(
                    ldate,
                    slot,
                    best.bucket_ts_utc,
                    best.tz_offset_min,
                    int(round(sum(x.steps for x in grp) / len(grp))),
                    int(round(sum(x.calories for x in grp) / len(grp))),
                    int(round(sum(x.distance_m for x in grp) / len(grp))),
                )
            )
        else:  # "max" (default)
            best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
            out.append(
                MergedActivityRow(
                    ldate,
                    slot,
                    best.bucket_ts_utc,
                    best.tz_offset_min,
                    max(x.steps for x in grp),
                    max(x.calories for x in grp),
                    max(x.distance_m for x in grp),
                )
            )
    return out


def merge_daily_activity_summary(
    rows: Sequence[DailyActivitySummary],
    strategy: str = "max",
    priorities: dict[str, int] | None = None,
) -> list[MergedDailySummaryRow]:
    groups: dict[str, list[DailyActivitySummary]] = defaultdict(list)
    for r in rows:
        groups[r.local_date].append(r)

    out: list[MergedDailySummaryRow] = []
    for ldate, grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(
                MergedDailySummaryRow(
                    ldate,
                    r.total_steps,
                    r.running_steps,
                    r.calories,
                    r.distance_m,
                    r.active_seconds,
                )
            )
            continue
        if strategy == "priority":
            best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
            out.append(
                MergedDailySummaryRow(
                    ldate,
                    best.total_steps,
                    best.running_steps,
                    best.calories,
                    best.distance_m,
                    best.active_seconds,
                )
            )
        elif strategy == "average":
            n = len(grp)
            out.append(
                MergedDailySummaryRow(
                    ldate,
                    int(round(sum(x.total_steps for x in grp) / n)),
                    int(round(sum(x.running_steps for x in grp) / n)),
                    int(round(sum(x.calories for x in grp) / n)),
                    int(round(sum(x.distance_m for x in grp) / n)),
                    int(round(sum(x.active_seconds for x in grp) / n)),
                )
            )
        else:  # "max" (default)
            out.append(
                MergedDailySummaryRow(
                    ldate,
                    max(x.total_steps for x in grp),
                    max(x.running_steps for x in grp),
                    max(x.calories for x in grp),
                    max(x.distance_m for x in grp),
                    max(x.active_seconds for x in grp),
                )
            )
    return out


def merge_spo2_hourly(
    rows: Sequence[SpO2Hourly],
    strategy: str = "max",
    priorities: dict[str, int] | None = None,
) -> list[MergedSpO2Row]:
    groups: dict[tuple[str, int], list[SpO2Hourly]] = defaultdict(list)
    for r in rows:
        groups[(r.local_date, r.hour_index)].append(r)

    out: list[MergedSpO2Row] = []
    for (ldate, hr_idx), grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(
                MergedSpO2Row(
                    ldate, hr_idx, r.bucket_ts_utc, r.tz_offset_min, r.min_spo2, r.max_spo2
                )
            )
            continue
        best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
        if strategy == "priority":
            min_v, max_v = best.min_spo2, best.max_spo2
        elif strategy == "average":
            min_v = int(round(sum(x.min_spo2 for x in grp) / len(grp)))
            max_v = int(round(sum(x.max_spo2 for x in grp) / len(grp)))
        else:  # "max" (default)
            min_v = max(x.min_spo2 for x in grp)
            max_v = max(x.max_spo2 for x in grp)
        if min_v > max_v:
            min_v = max_v
        out.append(
            MergedSpO2Row(ldate, hr_idx, best.bucket_ts_utc, best.tz_offset_min, min_v, max_v)
        )
    return out


def merge_stress_30m(
    rows: Sequence[Stress30m],
    strategy: str = "max",
    priorities: dict[str, int] | None = None,
) -> list[MergedStressRow]:
    groups: dict[tuple[str, int], list[Stress30m]] = defaultdict(list)
    for r in rows:
        groups[(r.local_date, r.slot_index)].append(r)

    out: list[MergedStressRow] = []
    for (ldate, slot), grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(
                MergedStressRow(ldate, slot, r.bucket_ts_utc, r.tz_offset_min, r.stress_value)
            )
            continue
        best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
        if strategy == "priority":
            val = best.stress_value
        elif strategy == "average":
            val = int(round(sum(x.stress_value for x in grp) / len(grp)))
        else:  # "max" (default)
            val = max(x.stress_value for x in grp)
        out.append(MergedStressRow(ldate, slot, best.bucket_ts_utc, best.tz_offset_min, val))
    return out


def merge_hrv_30m(
    rows: Sequence[HRV30m],
    strategy: str = "max",
    priorities: dict[str, int] | None = None,
) -> list[MergedHrvRow]:
    groups: dict[tuple[str, int], list[HRV30m]] = defaultdict(list)
    for r in rows:
        groups[(r.local_date, r.slot_index)].append(r)

    out: list[MergedHrvRow] = []
    for (ldate, slot), grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(MergedHrvRow(ldate, slot, r.bucket_ts_utc, r.tz_offset_min, r.hrv_ms))
            continue
        best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
        if strategy == "priority":
            val = best.hrv_ms
        elif strategy == "average":
            val = int(round(sum(x.hrv_ms for x in grp) / len(grp)))
        else:  # "max" (default)
            val = max(x.hrv_ms for x in grp)
        out.append(MergedHrvRow(ldate, slot, best.bucket_ts_utc, best.tz_offset_min, val))
    return out


def merge_hr_1m(
    rows: Sequence[HeartRate1m],
    strategy: str = "max",
    priorities: dict[str, int] | None = None,
) -> list[MergedHr1mRow]:
    groups: dict[tuple[str, int], list[HeartRate1m]] = defaultdict(list)
    for r in rows:
        groups[(r.local_date, r.minute_index)].append(r)

    out: list[MergedHr1mRow] = []
    for (ldate, m_idx), grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(
                MergedHr1mRow(
                    ldate,
                    m_idx,
                    r.bucket_ts_utc,
                    r.tz_offset_min,
                    r.avg_bpm,
                    r.min_bpm,
                    r.max_bpm,
                    r.sample_count,
                )
            )
            continue
        best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
        if strategy == "priority":
            avg_v, min_v, max_v, cnt = best.avg_bpm, best.min_bpm, best.max_bpm, best.sample_count
        elif strategy == "average":
            avg_v = int(round(sum(x.avg_bpm for x in grp) / len(grp)))
            min_v = min(x.min_bpm for x in grp)
            max_v = max(x.max_bpm for x in grp)
            cnt = sum(x.sample_count for x in grp)
        else:
            top = max(grp, key=lambda x: (x.avg_bpm, -_prio(x.source_device_mac, priorities)[0]))
            avg_v = top.avg_bpm
            min_v = min(x.min_bpm for x in grp)
            max_v = max(x.max_bpm for x in grp)
            cnt = max(x.sample_count for x in grp)
        out.append(
            MergedHr1mRow(
                ldate, m_idx, best.bucket_ts_utc, best.tz_offset_min, avg_v, min_v, max_v, cnt
            )
        )
    return out


def merge_activity_1m(
    rows: Sequence[Activity1m],
    strategy: str = "max",
    priorities: dict[str, int] | None = None,
) -> list[MergedActivity1mRow]:
    groups: dict[tuple[str, int], list[Activity1m]] = defaultdict(list)
    for r in rows:
        groups[(r.local_date, r.minute_index)].append(r)

    out: list[MergedActivity1mRow] = []
    for (ldate, m_idx), grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(
                MergedActivity1mRow(
                    ldate,
                    m_idx,
                    r.bucket_ts_utc,
                    r.tz_offset_min,
                    r.steps,
                    r.intensity,
                    r.wear_state,
                )
            )
            continue
        best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
        if strategy == "priority":
            steps, inten, wear = best.steps, best.intensity, best.wear_state
        elif strategy == "average":
            steps = int(round(sum(x.steps for x in grp) / len(grp)))
            inten = int(round(sum(x.intensity for x in grp) / len(grp)))
            wear = best.wear_state
        else:
            steps = max(x.steps for x in grp)
            inten = max(x.intensity for x in grp)
            wear = best.wear_state
        out.append(
            MergedActivity1mRow(
                ldate, m_idx, best.bucket_ts_utc, best.tz_offset_min, steps, inten, wear
            )
        )
    return out


def merge_stress_1m(
    rows: Sequence[Stress1m],
    strategy: str = "max",
    priorities: dict[str, int] | None = None,
) -> list[MergedStress1mRow]:
    groups: dict[tuple[str, int], list[Stress1m]] = defaultdict(list)
    for r in rows:
        groups[(r.local_date, r.minute_index)].append(r)

    out: list[MergedStress1mRow] = []
    for (ldate, m_idx), grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(
                MergedStress1mRow(ldate, m_idx, r.bucket_ts_utc, r.tz_offset_min, r.stress_value)
            )
            continue
        best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
        if strategy == "priority":
            val = best.stress_value
        elif strategy == "average":
            val = int(round(sum(x.stress_value for x in grp) / len(grp)))
        else:
            val = max(x.stress_value for x in grp)
        out.append(MergedStress1mRow(ldate, m_idx, best.bucket_ts_utc, best.tz_offset_min, val))
    return out


def merge_skin_temp_1m(
    rows: Sequence[SkinTemperature1m],
    strategy: str = "priority",
    priorities: dict[str, int] | None = None,
) -> list[MergedSkinTemp1mRow]:
    groups: dict[tuple[str, int], list[SkinTemperature1m]] = defaultdict(list)
    for r in rows:
        groups[(r.local_date, r.minute_index)].append(r)

    out: list[MergedSkinTemp1mRow] = []
    for (ldate, m_idx), grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(
                MergedSkinTemp1mRow(
                    ldate, m_idx, r.bucket_ts_utc, r.tz_offset_min, r.temp_c, r.flags
                )
            )
            continue
        best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
        temp_c = (
            round(sum(x.temp_c for x in grp) / len(grp), 2)
            if strategy == "average"
            else best.temp_c
        )
        out.append(
            MergedSkinTemp1mRow(
                ldate, m_idx, best.bucket_ts_utc, best.tz_offset_min, temp_c, best.flags
            )
        )
    return out


def merge_spo2_readings(
    rows: Sequence[SpO2Reading],
    strategy: str = "priority",
    priorities: dict[str, int] | None = None,
) -> list[MergedSpO2ReadingRow]:
    groups: dict[int, list[SpO2Reading]] = defaultdict(list)
    for r in rows:
        groups[r.measured_ts_utc].append(r)

    out: list[MergedSpO2ReadingRow] = []
    for ts_utc, grp in sorted(groups.items()):
        if len(grp) == 1:
            r = grp[0]
            out.append(
                MergedSpO2ReadingRow(r.local_date, ts_utc, r.tz_offset_min, r.spo2_pct, r.source)
            )
            continue
        best = min(grp, key=lambda x: _prio(x.source_device_mac, priorities))
        if strategy == "average":
            val = int(round(sum(x.spo2_pct for x in grp) / len(grp)))
        elif strategy == "max":
            val = max(x.spo2_pct for x in grp)
        else:
            val = best.spo2_pct
        out.append(
            MergedSpO2ReadingRow(best.local_date, ts_utc, best.tz_offset_min, val, best.source)
        )
    return out


def merge_sleep_sessions(
    sessions: Sequence[SleepSession],
    strategy: str = "max",
    priorities: dict[str, int] | None = None,
) -> list[SleepSession]:
    """Deduplicate overlapping sleep windows across multiple watches (separately for sleep & naps)."""
    if len(sessions) <= 1:
        return list(sessions)

    result: list[SleepSession] = []
    for is_nap in (0, 1):
        group = sorted(
            [s for s in sessions if s.is_nap == is_nap],
            key=lambda s: (s.start_ts_utc, s.end_ts_utc),
        )
        if not group:
            continue
        clusters: list[list[SleepSession]] = []
        curr_cluster: list[SleepSession] = [group[0]]
        curr_end = group[0].end_ts_utc
        for s in group[1:]:
            if s.start_ts_utc < curr_end:
                curr_cluster.append(s)
                if s.end_ts_utc > curr_end:
                    curr_end = s.end_ts_utc
            else:
                clusters.append(curr_cluster)
                curr_cluster = [s]
                curr_end = s.end_ts_utc
        clusters.append(curr_cluster)

        for cluster in clusters:
            if len(cluster) == 1:
                result.append(cluster[0])
            elif strategy == "priority":
                winner = min(
                    cluster,
                    key=lambda s: (_prio(s.source_device_mac, priorities), -s.total_min),
                )
                result.append(winner)
            else:  # "max" or "average": pick the most complete session (highest total_min)
                winner = max(
                    cluster,
                    key=lambda s: (s.total_min, -_prio(s.source_device_mac, priorities)[0]),
                )
                result.append(winner)

    return sorted(result, key=lambda s: (s.local_date, s.is_nap, s.start_ts_utc))
