"""SQL-first daily, weekly, monthly rollups and time-of-day heatmaps."""

from __future__ import annotations

import datetime as dt
from collections import defaultdict
from collections.abc import Sequence
from typing import Literal

from sqlalchemy import text
from sqlalchemy.orm import Session

from core.analytics.metrics import (
    compute_sleep_efficiency,
    hhmm_to_decimal_hour,
    resolve_effective_sleep,
    utc_to_local_hhmm,
    utc_to_local_hour,
)
from core.queries.schemas import DailyMetricRow, PeriodRollupRow, TimeOfDayCell


def _date_list(start_date: str, end_date: str) -> list[str]:
    start = dt.date.fromisoformat(start_date)
    end = dt.date.fromisoformat(end_date)
    days = (end - start).days
    return [(start + dt.timedelta(days=i)).isoformat() for i in range(max(0, days + 1))]


def query_daily_rollups(
    session: Session,
    device_mac: str,
    start_date: str,
    end_date: str,
    today_str: str | None = None,
) -> list[DailyMetricRow]:
    """Aggregate all 7 health tables into 1 row per local_date using contiguous PK scans."""
    params = {"mac": device_mac, "start": start_date, "end": end_date}

    hr_rows = session.execute(
        text("""
            SELECT
                local_date,
                COUNT(*) AS cnt,
                MIN(bpm) AS hr_min,
                AVG(bpm) AS hr_avg,
                MAX(bpm) AS hr_max,
                AVG(CASE WHEN slot_index BETWEEN 0 AND 83 THEN bpm END) AS night_avg,
                MIN(CASE WHEN slot_index BETWEEN 0 AND 83 THEN bpm END) AS night_min
            FROM heart_rate_5m
            WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
            GROUP BY local_date
            """),
        params,
    ).all()
    hr_map = {str(r[0]): r for r in hr_rows}

    act_rows = session.execute(
        text("""
            SELECT
                local_date,
                SUM(steps) AS steps,
                SUM(calories) AS calories,
                SUM(distance_m) AS distance_m
            FROM activity_15m
            WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
            GROUP BY local_date
            """),
        params,
    ).all()
    act_map = {str(r[0]): r for r in act_rows}

    daily_sum_rows = session.execute(
        text("""
            SELECT local_date, total_steps, running_steps, calories, distance_m, active_seconds
            FROM daily_activity_summary
            WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
            """),
        params,
    ).all()
    daily_sum_map = {str(r[0]): r for r in daily_sum_rows}

    spo2_rows = session.execute(
        text("""
            SELECT local_date, MIN(min_spo2), MAX(max_spo2)
            FROM spo2_hourly
            WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
            GROUP BY local_date
            """),
        params,
    ).all()
    spo2_map = {str(r[0]): r for r in spo2_rows}

    stress_rows = session.execute(
        text("""
            SELECT
                local_date,
                COUNT(*) AS cnt,
                AVG(stress_value) AS avg_s,
                SUM(CASE WHEN stress_value < 30 THEN 1 ELSE 0 END) AS relaxed,
                SUM(CASE WHEN stress_value >= 30 AND stress_value < 60 THEN 1 ELSE 0 END) AS normal,
                SUM(CASE WHEN stress_value >= 60 AND stress_value < 80 THEN 1 ELSE 0 END) AS medium,
                SUM(CASE WHEN stress_value >= 80 THEN 1 ELSE 0 END) AS high
            FROM stress_30m
            WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
            GROUP BY local_date
            """),
        params,
    ).all()
    stress_map = {str(r[0]): r for r in stress_rows}

    hrv_rows = session.execute(
        text("""
            SELECT
                local_date,
                AVG(hrv_ms) AS avg_hrv,
                AVG(CASE WHEN slot_index <= 13 THEN hrv_ms END) AS overnight_hrv
            FROM hrv_30m
            WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
            GROUP BY local_date
            """),
        params,
    ).all()
    hrv_map = {str(r[0]): r for r in hrv_rows}

    energy_rows = session.execute(
        text("""
            SELECT local_date, MAX(score), MIN(score)
            FROM energy_scores_5m
            WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
            GROUP BY local_date
            """),
        params,
    ).all()
    energy_map = {str(r[0]): r for r in energy_rows}

    energy_end_rows = session.execute(
        text("""
            SELECT e.local_date, e.score
            FROM energy_scores_5m e
            INNER JOIN (
                SELECT local_date, MAX(slot_index) AS max_slot
                FROM energy_scores_5m
                WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
                GROUP BY local_date
            ) m ON e.local_date = m.local_date AND e.slot_index = m.max_slot
            WHERE e.device_mac = :mac
            """),
        params,
    ).all()
    energy_end_map = {str(r[0]): int(r[1]) for r in energy_end_rows}

    sleep_rows = session.execute(
        text("""
            SELECT
                local_date,
                start_ts_utc,
                end_ts_utc,
                tz_offset_min,
                total_min,
                deep_min,
                light_min,
                rem_min,
                awake_min
            FROM sleep_sessions
            WHERE device_mac = :mac
              AND is_nap = 0
              AND local_date BETWEEN :start AND :end
            ORDER BY total_min DESC
            """),
        params,
    ).all()
    sleep_map: dict[str, tuple[int, int, int, int, int, int, int, int]] = {}
    for r in sleep_rows:
        d = str(r[0])
        if d not in sleep_map:
            sleep_map[d] = (
                int(r[1]),
                int(r[2]),
                int(r[3]),
                int(r[4]),
                int(r[5]),
                int(r[6]),
                int(r[7]),
                int(r[8]),
            )

    note_sleep_rows = session.execute(
        text("""
            SELECT local_date, actual_sleep_start, actual_sleep_end
            FROM daily_notes
            WHERE local_date BETWEEN :start AND :end
              AND (actual_sleep_start IS NOT NULL OR actual_sleep_end IS NOT NULL)
            """),
        {"start": start_date, "end": end_date},
    ).all()
    note_sleep_map: dict[str, tuple[str | None, str | None]] = {
        str(nr[0]): (
            str(nr[1]) if nr[1] is not None else None,
            str(nr[2]) if nr[2] is not None else None,
        )
        for nr in note_sleep_rows
    }

    now = dt.datetime.now()
    ref_today = today_str or now.strftime("%Y-%m-%d")
    today_expected = max(1, min(288, (now.hour * 60 + now.minute) // 5 + 1))

    result: list[DailyMetricRow] = []
    for d in _date_list(start_date, end_date):
        hr = hr_map.get(d)
        act = act_map.get(d)
        dsum = daily_sum_map.get(d)
        spo2 = spo2_map.get(d)
        stress = stress_map.get(d)
        hrv = hrv_map.get(d)
        energy = energy_map.get(d)
        sleep = sleep_map.get(d)

        hr_cnt = int(hr[1]) if hr else 0
        expected = today_expected if d == ref_today else 288
        coverage = round(min(100.0, 100.0 * hr_cnt / expected), 1)
        is_complete = coverage >= 50.0

        # Resting HR approximation in SQL rollup: nocturnal min/avg blend or daily min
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
        if dsum:
            steps = int(dsum[1])
            running_steps = int(dsum[2])
            calories = int(dsum[3])
            distance_m = int(dsum[4])
            active_seconds = int(dsum[5])
        if act:
            act_steps = int(act[1])
            if steps is None or act_steps > steps:
                steps = act_steps
                calories = int(act[2])
                distance_m = int(act[3])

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
        if sleep:
            s_start, s_end, s_tz, s_tot, s_deep, s_light, s_rem, s_awk = sleep
            sleep_total = s_tot
            watch_sleep_total = s_tot
            sleep_deep = s_deep
            sleep_light = s_light
            sleep_rem = s_rem
            sleep_awake = s_awk
            sleep_eff = compute_sleep_efficiency(s_tot, s_awk)
            sleep_source = "watch"
            bed_h = utc_to_local_hour(s_start, s_tz)
            wake_h = utc_to_local_hour(s_end, s_tz)
            watch_start_hhmm = utc_to_local_hhmm(s_start, s_tz)
            watch_end_hhmm = utc_to_local_hhmm(s_end, s_tz)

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
                spo2_min=int(spo2[1]) if spo2 else None,
                spo2_max=int(spo2[2]) if spo2 else None,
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
                energy_peak=int(energy[1]) if energy else None,
                energy_min=int(energy[2]) if energy else None,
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
    device_mac: str,
    start_date: str,
    end_date: str,
) -> list[TimeOfDayCell]:
    """Compute 24h x 7-weekday matrix for stress, HR, and steps."""
    params = {"mac": device_mac, "start": start_date, "end": end_date}

    stress_rows = session.execute(
        text("""
            SELECT
                (CAST(strftime('%w', local_date) AS INTEGER) + 6) % 7 AS wd,
                slot_index / 2 AS hr,
                AVG(stress_value)
            FROM stress_30m
            WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
            GROUP BY wd, hr
            """),
        params,
    ).all()
    stress_map = {(int(r[0]), int(r[1])): round(float(r[2]), 1) for r in stress_rows}

    hr_rows = session.execute(
        text("""
            SELECT
                (CAST(strftime('%w', local_date) AS INTEGER) + 6) % 7 AS wd,
                slot_index / 12 AS hr,
                AVG(bpm)
            FROM heart_rate_5m
            WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
            GROUP BY wd, hr
            """),
        params,
    ).all()
    hr_map = {(int(r[0]), int(r[1])): round(float(r[2]), 1) for r in hr_rows}

    step_rows = session.execute(
        text("""
            SELECT wd, hr, AVG(hour_steps) FROM (
                SELECT
                    local_date,
                    (CAST(strftime('%w', local_date) AS INTEGER) + 6) % 7 AS wd,
                    slot_index / 4 AS hr,
                    SUM(steps) AS hour_steps
                FROM activity_15m
                WHERE device_mac = :mac AND local_date BETWEEN :start AND :end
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
