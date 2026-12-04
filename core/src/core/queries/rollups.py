"""SQL-first user-scoped daily, weekly, monthly rollups and heatmaps with multi-watch merging."""

from __future__ import annotations

import datetime as dt
from collections import defaultdict
from collections.abc import Sequence
from typing import Literal

from sqlalchemy import select, text
from sqlalchemy.orm import Session

from core.analytics.metrics import (
    compute_sleep_efficiency,
    hhmm_to_decimal_hour,
    resolve_effective_sleep,
    utc_to_local_hhmm,
    utc_to_local_hour,
)
from core.db.models import (
    Activity15m,
    DailyActivitySummary,
    DailyNote,
    HeartRate5m,
    HRV30m,
    SleepSession,
    SpO2Hourly,
    Stress30m,
    User,
)
from core.queries.merge import (
    get_user_device_priorities,
    merge_activity_15m,
    merge_daily_activity_summary,
    merge_hr_5m,
    merge_hrv_30m,
    merge_sleep_sessions,
    merge_spo2_hourly,
    merge_stress_30m,
)
from core.queries.schemas import DailyMetricRow, PeriodRollupRow, TimeOfDayCell


def _date_list(start_date: str, end_date: str) -> list[str]:
    start = dt.date.fromisoformat(start_date)
    end = dt.date.fromisoformat(end_date)
    days = (end - start).days
    return [(start + dt.timedelta(days=i)).isoformat() for i in range(max(0, days + 1))]


def _sql_agg(strategy: str) -> str:
    return "AVG" if strategy == "average" else "MAX"


def query_daily_rollups(
    session: Session,
    user_id: int,
    start_date: str,
    end_date: str,
    today_str: str | None = None,
) -> list[DailyMetricRow]:
    """Aggregate all health tables for a user into 1 merged row per local_date."""
    user = session.get(User, user_id)
    strategy = user.merge_strategy if user else "max"
    priorities = get_user_device_priorities(session, user_id)
    params = {"uid": user_id, "start": start_date, "end": end_date}

    if strategy in ("max", "average"):
        agg = _sql_agg(strategy)

        hr_rows = session.execute(
            text(f"""
                SELECT
                    local_date,
                    COUNT(*) AS cnt,
                    MIN(bpm) AS hr_min,
                    AVG(bpm) AS hr_avg,
                    MAX(bpm) AS hr_max,
                    AVG(CASE WHEN slot_index BETWEEN 0 AND 83 THEN bpm END) AS night_avg,
                    MIN(CASE WHEN slot_index BETWEEN 0 AND 83 THEN bpm END) AS night_min
                FROM (
                    SELECT local_date, slot_index, ROUND({agg}(bpm)) AS bpm
                    FROM heart_rate_5m
                    WHERE user_id = :uid AND local_date BETWEEN :start AND :end
                    GROUP BY local_date, slot_index
                )
                GROUP BY local_date
                """),
            params,
        ).all()
        hr_map: dict[str, tuple[str, int, int, float, int, float | None, int | None]] = {
            str(r[0]): (
                str(r[0]),
                int(r[1]),
                int(r[2]),
                float(r[3]),
                int(r[4]),
                float(r[5]) if r[5] is not None else None,
                int(r[6]) if r[6] is not None else None,
            )
            for r in hr_rows
        }

        act_rows = session.execute(
            text(f"""
                SELECT
                    local_date,
                    SUM(steps) AS steps,
                    SUM(calories) AS calories,
                    SUM(distance_m) AS distance_m
                FROM (
                    SELECT
                        local_date,
                        slot_index,
                        CAST(ROUND({agg}(steps)) AS INTEGER) AS steps,
                        CAST(ROUND({agg}(calories)) AS INTEGER) AS calories,
                        CAST(ROUND({agg}(distance_m)) AS INTEGER) AS distance_m
                    FROM activity_15m
                    WHERE user_id = :uid AND local_date BETWEEN :start AND :end
                    GROUP BY local_date, slot_index
                )
                GROUP BY local_date
                """),
            params,
        ).all()
        act_map = {str(r[0]): (int(r[1]), int(r[2]), int(r[3])) for r in act_rows}

        dsum_rows = session.execute(
            text(f"""
                SELECT
                    local_date,
                    CAST(ROUND({agg}(total_steps)) AS INTEGER),
                    CAST(ROUND({agg}(running_steps)) AS INTEGER),
                    CAST(ROUND({agg}(calories)) AS INTEGER),
                    CAST(ROUND({agg}(distance_m)) AS INTEGER),
                    CAST(ROUND({agg}(active_seconds)) AS INTEGER)
                FROM daily_activity_summary
                WHERE user_id = :uid AND local_date BETWEEN :start AND :end
                GROUP BY local_date
                """),
            params,
        ).all()
        dsum_map = {
            str(r[0]): (int(r[1]), int(r[2]), int(r[3]), int(r[4]), int(r[5])) for r in dsum_rows
        }

        spo2_rows = session.execute(
            text(f"""
                SELECT local_date, MIN(min_s), MAX(max_s)
                FROM (
                    SELECT
                        local_date,
                        hour_index,
                        CAST(ROUND({agg}(min_spo2)) AS INTEGER) AS min_s,
                        CAST(ROUND({agg}(max_spo2)) AS INTEGER) AS max_s
                    FROM spo2_hourly
                    WHERE user_id = :uid AND local_date BETWEEN :start AND :end
                    GROUP BY local_date, hour_index
                )
                GROUP BY local_date
                """),
            params,
        ).all()
        spo2_map = {str(r[0]): (int(r[1]), int(r[2])) for r in spo2_rows}

        stress_rows = session.execute(
            text(f"""
                SELECT
                    local_date,
                    COUNT(*) AS cnt,
                    AVG(sv) AS avg_s,
                    SUM(CASE WHEN sv < 30 THEN 1 ELSE 0 END) AS relaxed,
                    SUM(CASE WHEN sv >= 30 AND sv < 60 THEN 1 ELSE 0 END) AS normal,
                    SUM(CASE WHEN sv >= 60 AND sv < 80 THEN 1 ELSE 0 END) AS medium,
                    SUM(CASE WHEN sv >= 80 THEN 1 ELSE 0 END) AS high
                FROM (
                    SELECT local_date, slot_index, CAST(ROUND({agg}(stress_value)) AS INTEGER) AS sv
                    FROM stress_30m
                    WHERE user_id = :uid AND local_date BETWEEN :start AND :end
                    GROUP BY local_date, slot_index
                )
                GROUP BY local_date
                """),
            params,
        ).all()
        stress_map: dict[str, tuple[str, int, float, int, int, int, int]] = {
            str(r[0]): (
                str(r[0]),
                int(r[1]),
                float(r[2]),
                int(r[3]),
                int(r[4]),
                int(r[5]),
                int(r[6]),
            )
            for r in stress_rows
        }

        hrv_rows = session.execute(
            text(f"""
                SELECT
                    local_date,
                    AVG(hv) AS avg_hrv,
                    AVG(CASE WHEN slot_index <= 13 THEN hv END) AS overnight_hrv
                FROM (
                    SELECT local_date, slot_index, CAST(ROUND({agg}(hrv_ms)) AS INTEGER) AS hv
                    FROM hrv_30m
                    WHERE user_id = :uid AND local_date BETWEEN :start AND :end
                    GROUP BY local_date, slot_index
                )
                GROUP BY local_date
                """),
            params,
        ).all()
        hrv_map: dict[str, tuple[str, float, float | None]] = {
            str(r[0]): (
                str(r[0]),
                float(r[1]),
                float(r[2]) if r[2] is not None else None,
            )
            for r in hrv_rows
        }
    else:
        # Priority merge path
        hr_merged = merge_hr_5m(
            session.scalars(
                select(HeartRate5m).where(
                    HeartRate5m.user_id == user_id,
                    HeartRate5m.local_date >= start_date,
                    HeartRate5m.local_date <= end_date,
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        hr_by_d: dict[str, list[tuple[int, int]]] = defaultdict(list)
        for hr_r in hr_merged:
            hr_by_d[hr_r.local_date].append((hr_r.slot_index, hr_r.bpm))
        hr_map = {}
        for d_k, items in hr_by_d.items():
            bpms = [b for _, b in items]
            night = [b for sl, b in items if 0 <= sl <= 83]
            hr_map[d_k] = (
                d_k,
                len(bpms),
                min(bpms),
                sum(bpms) / len(bpms),
                max(bpms),
                (sum(night) / len(night)) if night else None,
                min(night) if night else None,
            )

        act_merged = merge_activity_15m(
            session.scalars(
                select(Activity15m).where(
                    Activity15m.user_id == user_id,
                    Activity15m.local_date >= start_date,
                    Activity15m.local_date <= end_date,
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        act_map = {}
        for act_r in act_merged:
            p = act_map.get(act_r.local_date, (0, 0, 0))
            act_map[act_r.local_date] = (
                p[0] + act_r.steps,
                p[1] + act_r.calories,
                p[2] + act_r.distance_m,
            )

        dsum_merged = merge_daily_activity_summary(
            session.scalars(
                select(DailyActivitySummary).where(
                    DailyActivitySummary.user_id == user_id,
                    DailyActivitySummary.local_date >= start_date,
                    DailyActivitySummary.local_date <= end_date,
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        dsum_map = {
            ds_r.local_date: (
                ds_r.total_steps,
                ds_r.running_steps,
                ds_r.calories,
                ds_r.distance_m,
                ds_r.active_seconds,
            )
            for ds_r in dsum_merged
        }

        spo2_merged = merge_spo2_hourly(
            session.scalars(
                select(SpO2Hourly).where(
                    SpO2Hourly.user_id == user_id,
                    SpO2Hourly.local_date >= start_date,
                    SpO2Hourly.local_date <= end_date,
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        spo2_map = {}
        for sp_r in spo2_merged:
            if sp_r.local_date not in spo2_map:
                spo2_map[sp_r.local_date] = (sp_r.min_spo2, sp_r.max_spo2)
            else:
                pmin, pmax = spo2_map[sp_r.local_date]
                spo2_map[sp_r.local_date] = (min(pmin, sp_r.min_spo2), max(pmax, sp_r.max_spo2))

        stress_merged = merge_stress_30m(
            session.scalars(
                select(Stress30m).where(
                    Stress30m.user_id == user_id,
                    Stress30m.local_date >= start_date,
                    Stress30m.local_date <= end_date,
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        st_by_d: dict[str, list[int]] = defaultdict(list)
        for st_r in stress_merged:
            st_by_d[st_r.local_date].append(st_r.stress_value)
        stress_map = {}
        for d_k, vals in st_by_d.items():
            stress_map[d_k] = (
                d_k,
                len(vals),
                sum(vals) / len(vals),
                sum(1 for v in vals if v < 30),
                sum(1 for v in vals if 30 <= v < 60),
                sum(1 for v in vals if 60 <= v < 80),
                sum(1 for v in vals if v >= 80),
            )

        hrv_merged = merge_hrv_30m(
            session.scalars(
                select(HRV30m).where(
                    HRV30m.user_id == user_id,
                    HRV30m.local_date >= start_date,
                    HRV30m.local_date <= end_date,
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        hv_by_d: dict[str, list[tuple[int, int]]] = defaultdict(list)
        for hv_r in hrv_merged:
            hv_by_d[hv_r.local_date].append((hv_r.slot_index, hv_r.hrv_ms))
        hrv_map = {}
        for d_k, items in hv_by_d.items():
            vals = [v for _, v in items]
            night = [v for sl, v in items if sl <= 13]
            hrv_map[d_k] = (
                d_k,
                sum(vals) / len(vals),
                (sum(night) / len(night)) if night else None,
            )

    # Energy scores are already user-owned (no watch merging needed)
    energy_rows = session.execute(
        text("""
            SELECT local_date, MAX(score), MIN(score)
            FROM energy_scores_5m
            WHERE user_id = :uid AND local_date BETWEEN :start AND :end
            GROUP BY local_date
            """),
        params,
    ).all()
    energy_map = {str(r[0]): (int(r[1]), int(r[2])) for r in energy_rows}

    energy_end_rows = session.execute(
        text("""
            SELECT e.local_date, e.score
            FROM energy_scores_5m e
            INNER JOIN (
                SELECT local_date, MAX(slot_index) AS max_slot
                FROM energy_scores_5m
                WHERE user_id = :uid AND local_date BETWEEN :start AND :end
                GROUP BY local_date
            ) m ON e.local_date = m.local_date AND e.slot_index = m.max_slot
            WHERE e.user_id = :uid
            """),
        params,
    ).all()
    energy_end_map = {str(r[0]): int(r[1]) for r in energy_end_rows}

    raw_sleep_rows = session.scalars(
        select(SleepSession).where(
            SleepSession.user_id == user_id,
            SleepSession.is_nap == 0,
            SleepSession.local_date >= start_date,
            SleepSession.local_date <= end_date,
        )
    ).all()
    merged_sleep = merge_sleep_sessions(raw_sleep_rows, strategy=strategy, priorities=priorities)
    sleep_by_day: dict[str, SleepSession] = {}
    for s in sorted(merged_sleep, key=lambda x: x.total_min, reverse=True):
        if s.local_date not in sleep_by_day:
            sleep_by_day[s.local_date] = s

    note_rows = session.scalars(
        select(DailyNote).where(
            DailyNote.user_id == user_id,
            DailyNote.deleted_utc.is_(None),
            DailyNote.local_date >= start_date,
            DailyNote.local_date <= end_date,
        )
    ).all()
    note_sleep_map: dict[str, tuple[str | None, str | None]] = {
        nr.local_date: (nr.actual_sleep_start, nr.actual_sleep_end)
        for nr in note_rows
        if nr.actual_sleep_start is not None or nr.actual_sleep_end is not None
    }

    now = dt.datetime.now()
    ref_today = today_str or now.strftime("%Y-%m-%d")
    today_expected = max(1, min(288, (now.hour * 60 + now.minute) // 5 + 1))

    result: list[DailyMetricRow] = []
    for d in _date_list(start_date, end_date):
        hr = hr_map.get(d)
        act = act_map.get(d)
        dsum = dsum_map.get(d)
        spo2 = spo2_map.get(d)
        stress = stress_map.get(d)
        hrv = hrv_map.get(d)
        energy = energy_map.get(d)
        sleep = sleep_by_day.get(d)

        hr_cnt = int(hr[1]) if hr else 0
        expected = today_expected if d == ref_today else 288
        coverage = round(min(100.0, 100.0 * hr_cnt / expected), 1)
        is_complete = coverage >= 50.0

        resting_hr: float | None = None
        if hr:
            if hr[6] is not None and hr[5] is not None:
                resting_hr = round(0.7 * float(hr[6]) + 0.3 * float(hr[5]), 1)
            else:
                resting_hr = round(float(hr[2]), 1)

        steps: int | None = None
        running_steps: int | None = None
        calories: int | None = None
        distance_m: int | None = None
        active_seconds: int | None = None
        if act is not None:
            steps, calories, distance_m = act
        if dsum is not None:
            running_steps = dsum[1]
            active_seconds = dsum[4]
            if steps is None or dsum[0] > steps:
                steps = dsum[0]
                calories = dsum[2]
                distance_m = dsum[3]

        s_relaxed = s_normal = s_medium = s_high = 0.0
        stress_avg: float | None = None
        if stress and int(stress[1]) > 0:
            scnt = int(stress[1])
            stress_avg = round(float(stress[2]), 1)
            s_relaxed = round(100.0 * int(stress[3]) / scnt, 1)
            s_normal = round(100.0 * int(stress[4]) / scnt, 1)
            s_medium = round(100.0 * int(stress[5]) / scnt, 1)
            s_high = round(100.0 * int(stress[6]) / scnt, 1)

        sleep_total = sleep_deep = sleep_light = sleep_rem = sleep_awake = None
        sleep_eff: float | None = None
        sleep_source: Literal["watch", "note"] | None = None
        watch_sleep_total: int | None = None
        bed_h: float | None = None
        wake_h: float | None = None
        watch_start_hhmm: str | None = None
        watch_end_hhmm: str | None = None
        if sleep is not None:
            sleep_total = sleep.total_min
            watch_sleep_total = sleep.total_min
            sleep_deep = sleep.deep_min
            sleep_light = sleep.light_min
            sleep_rem = sleep.rem_min
            sleep_awake = sleep.awake_min
            sleep_eff = compute_sleep_efficiency(sleep.total_min, sleep.awake_min)
            sleep_source = "watch"
            bed_h = utc_to_local_hour(sleep.start_ts_utc, sleep.tz_offset_min)
            wake_h = utc_to_local_hour(sleep.end_ts_utc, sleep.tz_offset_min)
            watch_start_hhmm = utc_to_local_hhmm(sleep.start_ts_utc, sleep.tz_offset_min)
            watch_end_hhmm = utc_to_local_hhmm(sleep.end_ts_utc, sleep.tz_offset_min)

        note_sleep = note_sleep_map.get(d)
        if note_sleep:
            resolved = resolve_effective_sleep(
                note_sleep[0], note_sleep[1], watch_start_hhmm, watch_end_hhmm
            )
            if resolved is not None:
                eff_start, eff_end, eff_dur = resolved
                sleep_total = eff_dur
                sleep_source = "note"
                bed_h = hhmm_to_decimal_hour(eff_start)
                wake_h = hhmm_to_decimal_hour(eff_end)

        overnight_hrv: float | None = None
        hrv_avg: float | None = None
        if hrv:
            hrv_avg = round(float(hrv[1]), 1) if hrv[1] is not None else None
            overnight_hrv = round(float(hrv[2]), 1) if hrv[2] is not None else hrv_avg

        result.append(
            DailyMetricRow(
                date=d,
                wear_coverage_pct=coverage,
                is_complete=is_complete,
                steps=steps,
                running_steps=running_steps,
                calories=calories,
                distance_m=distance_m,
                active_seconds=active_seconds,
                hr_min=int(hr[2]) if hr else None,
                hr_avg=round(float(hr[3]), 1) if hr else None,
                hr_max=int(hr[4]) if hr else None,
                resting_hr=resting_hr,
                hrv_avg=hrv_avg,
                overnight_hrv=overnight_hrv,
                stress_avg=stress_avg,
                stress_relaxed_pct=s_relaxed,
                stress_normal_pct=s_normal,
                stress_medium_pct=s_medium,
                stress_high_pct=s_high,
                spo2_min=spo2[0] if spo2 else None,
                spo2_max=spo2[1] if spo2 else None,
                sleep_total_min=sleep_total,
                sleep_deep_min=sleep_deep,
                sleep_light_min=sleep_light,
                sleep_rem_min=sleep_rem,
                sleep_awake_min=sleep_awake,
                sleep_efficiency_pct=sleep_eff,
                sleep_source=sleep_source,
                watch_sleep_total_min=watch_sleep_total,
                bedtime_hour=bed_h,
                waketime_hour=wake_h,
                energy_peak=energy[0] if energy else None,
                energy_min=energy[1] if energy else None,
                energy_end=energy_end_map.get(d),
            )
        )
    return result


def aggregate_period_rollups(
    daily_rows: Sequence[DailyMetricRow],
    granularity: str,
    include_incomplete: bool = False,
) -> list[PeriodRollupRow]:
    """Group daily rows into ISO weeks ('week') or months ('month')."""
    buckets: dict[str, list[DailyMetricRow]] = defaultdict(list)
    for row in daily_rows:
        d = dt.date.fromisoformat(row.date)
        if granularity == "week":
            iso_y, iso_w, _ = d.isocalendar()
            key = f"{iso_y}-W{iso_w:02d}"
        else:
            key = row.date[:7]
        buckets[key].append(row)

    out: list[PeriodRollupRow] = []
    for key in sorted(buckets.keys()):
        group = buckets[key]
        active = [r for r in group if include_incomplete or r.is_complete] or [
            r for r in group if r.wear_coverage_pct > 0
        ]

        steps_vals = [r.steps for r in active if r.steps is not None]
        sleep_vals = [r.sleep_total_min for r in active if r.sleep_total_min is not None]
        rhr_vals = [r.resting_hr for r in active if r.resting_hr is not None]
        hrv_vals = [r.overnight_hrv for r in active if r.overnight_hrv is not None]
        stress_vals = [r.stress_avg for r in active if r.stress_avg is not None]
        spo2_vals = [r.spo2_min for r in active if r.spo2_min is not None]
        energy_vals = [r.energy_peak for r in active if r.energy_peak is not None]

        label = key
        if granularity == "month":
            label = dt.date.fromisoformat(f"{key}-01").strftime("%b %Y")

        out.append(
            PeriodRollupRow(
                period_key=key,
                label=label,
                start_date=group[0].date,
                end_date=group[-1].date,
                wear_days=sum(1 for r in group if r.wear_coverage_pct > 0),
                steps_avg=round(sum(steps_vals) / len(steps_vals), 0) if steps_vals else None,
                steps_min=min(steps_vals) if steps_vals else None,
                steps_max=max(steps_vals) if steps_vals else None,
                sleep_avg_min=round(sum(sleep_vals) / len(sleep_vals), 1) if sleep_vals else None,
                resting_hr_avg=round(sum(rhr_vals) / len(rhr_vals), 1) if rhr_vals else None,
                resting_hr_min=min(rhr_vals) if rhr_vals else None,
                resting_hr_max=max(rhr_vals) if rhr_vals else None,
                overnight_hrv_avg=round(sum(hrv_vals) / len(hrv_vals), 1) if hrv_vals else None,
                overnight_hrv_min=min(hrv_vals) if hrv_vals else None,
                overnight_hrv_max=max(hrv_vals) if hrv_vals else None,
                stress_avg=round(sum(stress_vals) / len(stress_vals), 1) if stress_vals else None,
                spo2_min=min(spo2_vals) if spo2_vals else None,
                energy_peak_avg=(
                    round(sum(energy_vals) / len(energy_vals), 1) if energy_vals else None
                ),
            )
        )
    return out


def query_time_of_day_heatmap(
    session: Session,
    user_id: int,
    start_date: str,
    end_date: str,
) -> list[TimeOfDayCell]:
    """Compute 24h x 7-weekday matrix for merged stress, HR, and steps for a user."""
    user = session.get(User, user_id)
    strategy = user.merge_strategy if user else "max"
    agg = _sql_agg(strategy)
    params = {"uid": user_id, "start": start_date, "end": end_date}

    stress_rows = session.execute(
        text(f"""
            SELECT
                (CAST(strftime('%w', local_date) AS INTEGER) + 6) % 7 AS wd,
                slot_index / 2 AS hr,
                AVG(sv)
            FROM (
                SELECT local_date, slot_index, {agg}(stress_value) AS sv
                FROM stress_30m
                WHERE user_id = :uid AND local_date BETWEEN :start AND :end
                GROUP BY local_date, slot_index
            )
            GROUP BY wd, hr
            """),
        params,
    ).all()
    stress_map = {(int(r[0]), int(r[1])): round(float(r[2]), 1) for r in stress_rows}

    hr_rows = session.execute(
        text(f"""
            SELECT
                (CAST(strftime('%w', local_date) AS INTEGER) + 6) % 7 AS wd,
                slot_index / 12 AS hr,
                AVG(bpm)
            FROM (
                SELECT local_date, slot_index, {agg}(bpm) AS bpm
                FROM heart_rate_5m
                WHERE user_id = :uid AND local_date BETWEEN :start AND :end
                GROUP BY local_date, slot_index
            )
            GROUP BY wd, hr
            """),
        params,
    ).all()
    hr_map = {(int(r[0]), int(r[1])): round(float(r[2]), 1) for r in hr_rows}

    step_rows = session.execute(
        text(f"""
            SELECT wd, hr, AVG(hour_steps) FROM (
                SELECT
                    local_date,
                    (CAST(strftime('%w', local_date) AS INTEGER) + 6) % 7 AS wd,
                    slot_index / 4 AS hr,
                    SUM(steps) AS hour_steps
                FROM (
                    SELECT local_date, slot_index, {agg}(steps) AS steps
                    FROM activity_15m
                    WHERE user_id = :uid AND local_date BETWEEN :start AND :end
                    GROUP BY local_date, slot_index
                )
                GROUP BY local_date, wd, hr
            )
            GROUP BY wd, hr
            """),
        params,
    ).all()
    step_map = {(int(r[0]), int(r[1])): round(float(r[2]), 0) for r in step_rows}

    cells: list[TimeOfDayCell] = []
    for wd in range(7):
        for hr in range(24):
            key = (wd, hr)
            if key in stress_map or key in hr_map or key in step_map:
                cells.append(
                    TimeOfDayCell(
                        weekday=wd,
                        hour=hr,
                        stress_avg=stress_map.get(key),
                        hr_avg=hr_map.get(key),
                        steps_avg=step_map.get(key),
                    )
                )
    return cells
