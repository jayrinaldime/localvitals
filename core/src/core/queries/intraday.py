"""High-resolution 1D intraday queries for Today view (multi-user + multi-watch merged)."""

from __future__ import annotations

import datetime as dt
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session, selectinload

from core.analytics.metrics import (
    compute_expected_hr_slots,
    compute_hr_zones,
    compute_overnight_hrv,
    compute_resting_hr,
    compute_sleep_efficiency,
    compute_stress_zones,
    compute_wear_coverage,
    format_duration_min,
    logged_sleep_window_utc,
    resolve_effective_sleep,
    slot_to_hhmm,
    stress_zone_for_value,
    utc_to_local_hhmm,
)
from core.analytics.trends import compute_baseline, compute_polarity
from core.db.models import (
    Activity1m,
    Activity15m,
    DailyActivitySummary,
    DailyNote,
    DailyReadinessMetric,
    DeviceAlert,
    DeviceAssignment,
    EnergyScore5m,
    HeartRate1m,
    HeartRate1sBlock,
    HeartRate5m,
    HRV30m,
    PointMeasurement,
    SkinTemperature1m,
    SleepRespiratoryRate,
    SleepSession,
    SpO2Hourly,
    SpO2Reading,
    Stress1m,
    Stress30m,
    WorkoutHrSample,
    WorkoutSession,
)
from core.queries.device import get_primary_device
from core.queries.merge import (
    get_user_device_priorities,
    merge_activity_1m,
    merge_activity_15m,
    merge_daily_activity_summary,
    merge_hr_1m,
    merge_hr_5m,
    merge_hrv_30m,
    merge_skin_temp_1m,
    merge_sleep_sessions,
    merge_spo2_hourly,
    merge_spo2_readings,
    merge_stress_1m,
    merge_stress_30m,
    resolve_user_in_session,
)
from core.queries.rollups import query_daily_rollups
from core.queries.schemas import (
    ActivityPoint,
    AlertData,
    DailyReadinessDto,
    EnergyPoint,
    Hr1mPoint,
    HrPoint,
    HrvPoint,
    KpiCardData,
    KpiDelta,
    PointMeasurementData,
    RespiratoryRatePoint,
    SkinTempPoint,
    SleepSegmentData,
    SleepSessionData,
    SpO2Point,
    StressPoint,
    TodayDashboardResponse,
    WorkoutOverlayHrSample,
    WorkoutOverlaySession,
)


def query_today_dashboard(
    session: Session,
    target_date: str,
    step_goal: int = 8000,
    max_hr: int = 190,
    user_id: int | None = None,
) -> TodayDashboardResponse:
    user = resolve_user_in_session(session, user_id)
    expected_slots = compute_expected_hr_slots(target_date)
    if user is None:
        return TodayDashboardResponse(
            date=target_date,
            wear_coverage_pct=0.0,
            hr_slots_count=0,
            expected_hr_slots=expected_slots,
            is_complete=False,
            kpis=[],
            heart_rate=[],
            energy=[],
            activity=[],
            stress=[],
            hrv=[],
            spo2=[],
            sleep_sessions=[],
            point_measurements=[],
            alerts=[],
            hr_zones=compute_hr_zones([]),
            stress_zones=compute_stress_zones([]),
        )

    uid = user.user_id
    strategy = user.merge_strategy
    priorities = get_user_device_priorities(session, uid)
    primary_dev = get_primary_device(session, user_id=uid)
    primary_mac = primary_dev.device_mac if primary_dev else None

    hr_rows = merge_hr_5m(
        session.scalars(
            select(HeartRate5m)
            .where(HeartRate5m.user_id == uid, HeartRate5m.local_date == target_date)
            .order_by(HeartRate5m.slot_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )

    energy_rows = (
        session.execute(
            select(EnergyScore5m)
            .where(EnergyScore5m.user_id == uid, EnergyScore5m.local_date == target_date)
            .order_by(EnergyScore5m.slot_index)
        )
        .scalars()
        .all()
    )

    if target_date == dt.date.today().isoformat() and energy_rows:
        last_hr_slot = hr_rows[-1].slot_index if hr_rows else -1
        max_energy_slot = max(expected_slots - 1, last_hr_slot)
        energy_rows = [e for e in energy_rows if e.slot_index <= max_energy_slot]

    act_rows = merge_activity_15m(
        session.scalars(
            select(Activity15m)
            .where(Activity15m.user_id == uid, Activity15m.local_date == target_date)
            .order_by(Activity15m.slot_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )

    daily_sums = merge_daily_activity_summary(
        session.scalars(
            select(DailyActivitySummary).where(
                DailyActivitySummary.user_id == uid,
                DailyActivitySummary.local_date == target_date,
            )
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )
    daily_sum = daily_sums[0] if daily_sums else None

    stress_rows = merge_stress_30m(
        session.scalars(
            select(Stress30m)
            .where(Stress30m.user_id == uid, Stress30m.local_date == target_date)
            .order_by(Stress30m.slot_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )

    hrv_rows = merge_hrv_30m(
        session.scalars(
            select(HRV30m)
            .where(HRV30m.user_id == uid, HRV30m.local_date == target_date)
            .order_by(HRV30m.slot_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )

    spo2_rows = merge_spo2_hourly(
        session.scalars(
            select(SpO2Hourly)
            .where(SpO2Hourly.user_id == uid, SpO2Hourly.local_date == target_date)
            .order_by(SpO2Hourly.hour_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )

    day_dt = dt.date.fromisoformat(target_date)
    next_date = (day_dt + dt.timedelta(days=1)).isoformat()
    midnight_utc_naive = int(
        dt.datetime(day_dt.year, day_dt.month, day_dt.day, tzinfo=dt.UTC).timestamp()
    )

    raw_sleep_rows = (
        session.execute(
            select(SleepSession)
            .options(selectinload(SleepSession.segments))
            .where(
                SleepSession.user_id == uid,
                SleepSession.local_date.in_([target_date, next_date]),
            )
            .order_by(SleepSession.local_date, SleepSession.is_nap, SleepSession.start_ts_utc)
        )
        .scalars()
        .all()
    )
    filtered_sleep = [
        s
        for s in raw_sleep_rows
        if s.local_date == target_date
        or s.start_ts_utc < (midnight_utc_naive - s.tz_offset_min * 60 + 86400)
    ]
    sleep_rows = merge_sleep_sessions(filtered_sleep, strategy=strategy, priorities=priorities)

    utc_lo = midnight_utc_naive - 50400
    utc_hi = utc_lo + 86400 + 100800

    point_rows = (
        session.execute(
            select(PointMeasurement)
            .where(
                PointMeasurement.user_id == uid,
                PointMeasurement.measured_ts_utc >= utc_lo,
                PointMeasurement.measured_ts_utc <= utc_hi,
            )
            .order_by(PointMeasurement.measured_ts_utc)
        )
        .scalars()
        .all()
    )
    filtered_points = [
        p
        for p in point_rows
        if dt.datetime.fromtimestamp(p.measured_ts_utc + p.tz_offset_min * 60, tz=dt.UTC).strftime(
            "%Y-%m-%d"
        )
        == target_date
    ]

    active_macs = list(
        session.scalars(
            select(DeviceAssignment.device_mac).where(
                DeviceAssignment.user_id == uid, DeviceAssignment.is_active == 1
            )
        ).all()
    )
    alert_rows = (
        session.execute(
            select(DeviceAlert)
            .where(
                DeviceAlert.device_mac.in_(active_macs),
                DeviceAlert.triggered_ts_utc >= utc_lo,
                DeviceAlert.triggered_ts_utc <= utc_hi,
            )
            .order_by(DeviceAlert.triggered_ts_utc)
        )
        .scalars()
        .all()
        if active_macs
        else []
    )

    workout_rows = (
        session.execute(
            select(WorkoutSession)
            .where(
                WorkoutSession.user_id == uid,
                WorkoutSession.local_date == target_date,
                WorkoutSession.deleted_utc.is_(None),
            )
            .order_by(WorkoutSession.start_ts_utc.asc())
        )
        .scalars()
        .all()
    )
    hr_samples_by_sid: dict[int, list[WorkoutHrSample]] = {}
    if workout_rows:
        sids = [w.session_id for w in workout_rows]
        sample_rows = (
            session.execute(
                select(WorkoutHrSample)
                .where(WorkoutHrSample.session_id.in_(sids))
                .order_by(WorkoutHrSample.measured_ts_utc.asc())
            )
            .scalars()
            .all()
        )
        for smp in sample_rows:
            hr_samples_by_sid.setdefault(smp.session_id, []).append(smp)

    daily_note = session.get(DailyNote, (uid, target_date))
    if daily_note is not None and daily_note.deleted_utc is not None:
        daily_note = None
    main_sleep = next(
        (s for s in sleep_rows if s.local_date == target_date and s.is_nap == 0), None
    )
    watch_start_hhmm = (
        utc_to_local_hhmm(main_sleep.start_ts_utc, main_sleep.tz_offset_min)
        if main_sleep is not None
        else None
    )
    watch_end_hhmm = (
        utc_to_local_hhmm(main_sleep.end_ts_utc, main_sleep.tz_offset_min)
        if main_sleep is not None
        else None
    )
    resolved_logged_sleep = (
        resolve_effective_sleep(
            daily_note.actual_sleep_start,
            daily_note.actual_sleep_end,
            watch_start_hhmm,
            watch_end_hhmm,
        )
        if daily_note is not None
        else None
    )
    if main_sleep is not None:
        tz_offset_min = main_sleep.tz_offset_min
    elif hr_rows:
        tz_offset_min = hr_rows[0].tz_offset_min
    elif hrv_rows:
        tz_offset_min = hrv_rows[0].tz_offset_min
    else:
        local_off = dt.datetime.now().astimezone().utcoffset()
        tz_offset_min = int(local_off.total_seconds() // 60) if local_off else 0

    logged_window = (
        logged_sleep_window_utc(
            target_date,
            resolved_logged_sleep[0],
            resolved_logged_sleep[1],
            tz_offset_min,
        )
        if resolved_logged_sleep is not None
        else None
    )
    sleep_window = (
        logged_window
        if logged_window is not None
        else ((main_sleep.start_ts_utc, main_sleep.end_ts_utc) if main_sleep else None)
    )

    rhr = compute_resting_hr([(r.bucket_ts_utc, r.bpm) for r in hr_rows], sleep_window)
    overnight_hrv = compute_overnight_hrv(
        [(r.slot_index, r.bucket_ts_utc, r.hrv_ms) for r in hrv_rows], sleep_window
    )
    if overnight_hrv is None and hrv_rows:
        overnight_hrv = round(sum(r.hrv_ms for r in hrv_rows) / len(hrv_rows), 1)

    coverage = compute_wear_coverage(len(hr_rows), expected_slots)
    hr_zones = compute_hr_zones([r.bpm for r in hr_rows], max_hr=max_hr)
    stress_zones = compute_stress_zones([r.stress_value for r in stress_rows])

    base_start = (day_dt - dt.timedelta(days=30)).isoformat()
    base_end = (day_dt - dt.timedelta(days=1)).isoformat()
    hist_rows = query_daily_rollups(session, uid, base_start, base_end)
    complete_hist = [r for r in hist_rows if r.is_complete]
    rhr_base = compute_baseline([r.resting_hr for r in complete_hist])
    hrv_base = compute_baseline([r.overnight_hrv for r in complete_hist])

    energy_now = energy_rows[-1].score if energy_rows else None
    energy_peak = max((e.score for e in energy_rows), default=None)
    energy_min = min((e.score for e in energy_rows), default=None)
    energy_spark: list[float | None] = (
        [float(e.score) for e in energy_rows[::12]] if energy_rows else []
    )

    steps_total = sum(a.steps for a in act_rows)
    if daily_sum and daily_sum.total_steps > steps_total:
        steps_total = daily_sum.total_steps
    steps_pct = round(100.0 * steps_total / step_goal, 0) if step_goal > 0 else 0.0

    if resolved_logged_sleep is not None:
        eff_start, eff_end, logged_sleep_min = resolved_logged_sleep
        sleep_total_min: int | None = logged_sleep_min
        sleep_badge: str | None = "Logged"
        if main_sleep is not None:
            sleep_subtitle = (
                f"{eff_start}→{eff_end} · Watch {format_duration_min(main_sleep.total_min)}"
            )
        else:
            sleep_subtitle = f"Logged {eff_start} → {eff_end}"
    else:
        sleep_total_min = main_sleep.total_min if main_sleep else None
        sleep_badge = None
        sleep_eff = (
            compute_sleep_efficiency(main_sleep.total_min, main_sleep.awake_min)
            if main_sleep
            else None
        )
        sleep_subtitle = (
            f"{sleep_eff:.0f}% efficiency" if sleep_eff is not None else "No sleep recorded"
        )

    avg_stress = (
        round(sum(s.stress_value for s in stress_rows) / len(stress_rows), 1)
        if stress_rows
        else None
    )
    min_spo2 = min((s.min_spo2 for s in spo2_rows), default=None)

    rhr_delta: KpiDelta | None = None
    if rhr is not None and rhr_base is not None:
        diff = round(rhr - rhr_base.mean, 1)
        rhr_delta = KpiDelta(
            delta_abs=diff,
            delta_pct=round(100.0 * diff / rhr_base.mean, 1) if rhr_base.mean else None,
            polarity=compute_polarity("resting_hr", diff),
            label="vs 30D",
        )

    hrv_delta: KpiDelta | None = None
    hrv_badge: str | None = None
    if overnight_hrv is not None and hrv_base is not None:
        diff = round(overnight_hrv - hrv_base.mean, 1)
        hrv_delta = KpiDelta(
            delta_abs=diff,
            delta_pct=round(100.0 * diff / hrv_base.mean, 1) if hrv_base.mean else None,
            polarity=compute_polarity("overnight_hrv", diff),
            label="vs 30D",
        )
        if overnight_hrv >= hrv_base.high:
            hrv_badge = "Optimal"
        elif overnight_hrv <= hrv_base.low:
            hrv_badge = "Strained"
        else:
            hrv_badge = "Normal"

    kpis = [
        KpiCardData(
            key="energy",
            title="Energy",
            value=float(energy_now) if energy_now is not None else None,
            formatted_value=f"{energy_now}" if energy_now is not None else "—",
            unit="/ 100",
            subtitle=(
                f"Peak {energy_peak} · Low {energy_min}"
                if energy_peak is not None and energy_min is not None
                else "No energy score yet"
            ),
            sparkline=energy_spark,
        ),
        KpiCardData(
            key="sleep",
            title="Sleep",
            value=float(sleep_total_min) if sleep_total_min is not None else None,
            formatted_value=format_duration_min(sleep_total_min),
            unit="",
            subtitle=sleep_subtitle,
            status_badge=sleep_badge,
        ),
        KpiCardData(
            key="steps",
            title="Steps",
            value=float(steps_total),
            formatted_value=f"{steps_total:,}",
            unit="",
            subtitle=f"{steps_pct:.0f}% of {step_goal:,} goal",
            sparkline=[float(a.steps) for a in act_rows[-16:]],
        ),
        KpiCardData(
            key="resting_hr",
            title="Resting HR",
            value=rhr,
            formatted_value=f"{rhr:.0f}" if rhr is not None else "—",
            unit="bpm",
            subtitle=(
                f"Range {min(r.bpm for r in hr_rows)}–{max(r.bpm for r in hr_rows)} bpm"
                if hr_rows
                else "No HR samples"
            ),
            delta=rhr_delta,
            sparkline=(
                [float(r.bpm) for r in hr_rows[:: max(1, len(hr_rows) // 20)]] if hr_rows else []
            ),
        ),
        KpiCardData(
            key="overnight_hrv",
            title="Overnight HRV",
            value=overnight_hrv,
            formatted_value=f"{overnight_hrv:.0f}" if overnight_hrv is not None else "—",
            unit="ms",
            subtitle=(
                f"30D base {hrv_base.mean:.0f} ms"
                if hrv_base is not None
                else f"{len(hrv_rows)} readings today"
            ),
            delta=hrv_delta,
            status_badge=hrv_badge,
            sparkline=[float(r.hrv_ms) for r in hrv_rows],
        ),
        KpiCardData(
            key="stress_spo2",
            title="Stress & SpO2",
            value=avg_stress,
            formatted_value=(f"{avg_stress:.0f}" if avg_stress is not None else "—"),
            unit=(f"· {min_spo2}% min" if min_spo2 is not None else "pts"),
            subtitle=(
                f"{stress_zone_for_value(int(round(avg_stress))).title()} stress"
                if avg_stress is not None
                else "No stress data"
            ),
            status_badge=("SpO2 Dip" if min_spo2 is not None and min_spo2 < 95 else None),
            sparkline=[float(s.stress_value) for s in stress_rows],
        ),
    ]

    # High-resolution Helio Strap tracks & readiness (additive, empty for HK13-only days)
    hr1m_rows = merge_hr_1m(
        session.scalars(
            select(HeartRate1m)
            .where(HeartRate1m.user_id == uid, HeartRate1m.local_date == target_date)
            .order_by(HeartRate1m.minute_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )
    has_stress_1m = (
        session.scalars(
            select(Stress1m.minute_index)
            .where(Stress1m.user_id == uid, Stress1m.local_date == target_date)
            .limit(1)
        ).first()
        is not None
    )
    has_act_1m = (
        session.scalars(
            select(Activity1m.minute_index)
            .where(Activity1m.user_id == uid, Activity1m.local_date == target_date)
            .limit(1)
        ).first()
        is not None
    )
    has_spo2_5m = (
        session.scalars(
            select(SpO2Reading.measured_ts_utc)
            .where(SpO2Reading.user_id == uid, SpO2Reading.local_date == target_date)
            .limit(1)
        ).first()
        is not None
    )
    skin_rows = merge_skin_temp_1m(
        session.scalars(
            select(SkinTemperature1m)
            .where(SkinTemperature1m.user_id == uid, SkinTemperature1m.local_date == target_date)
            .order_by(SkinTemperature1m.minute_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )
    resp_rows = list(
        session.scalars(
            select(SleepRespiratoryRate)
            .where(
                SleepRespiratoryRate.user_id == uid,
                SleepRespiratoryRate.local_date == target_date,
            )
            .order_by(SleepRespiratoryRate.measured_ts_utc)
        ).all()
    )
    readiness_rows = list(
        session.scalars(
            select(DailyReadinessMetric).where(
                DailyReadinessMetric.user_id == uid,
                DailyReadinessMetric.local_date == target_date,
            )
        ).all()
    )
    daily_readiness: DailyReadinessDto | None = None
    if readiness_rows:
        r_row = readiness_rows[0]
        if primary_mac is not None:
            r_row = next(
                (rr for rr in readiness_rows if rr.source_device_mac == primary_mac),
                r_row,
            )
        daily_readiness = DailyReadinessDto(
            resting_hr_bpm=r_row.resting_hr_bpm,
            max_exercise_hr_bpm=r_row.max_exercise_hr_bpm,
            pai_score=r_row.pai_score,
            biocharge_score=r_row.biocharge_score,
            overnight_hrv_rmssd=r_row.overnight_hrv_rmssd,
            overnight_hrv_sdnn=r_row.overnight_hrv_sdnn,
            osa_odi=r_row.osa_odi,
            osa_score=r_row.osa_score,
            afib_event_count=r_row.afib_event_count,
            avg_skin_temp_c=r_row.avg_skin_temp_c,
            skin_temp_delta_c=r_row.skin_temp_delta_c,
        )
        if daily_readiness.pai_score is not None:
            kpis.append(
                KpiCardData(
                    key="pai",
                    title="PAI Score",
                    value=round(daily_readiness.pai_score, 1),
                    formatted_value=f"{daily_readiness.pai_score:.0f}",
                    unit="pts",
                    subtitle="Personal Activity Intelligence",
                    status_badge=("Target" if daily_readiness.pai_score >= 100 else None),
                    sparkline=[],
                )
            )
        if daily_readiness.biocharge_score is not None:
            kpis.append(
                KpiCardData(
                    key="biocharge",
                    title="BioCharge",
                    value=float(daily_readiness.biocharge_score),
                    formatted_value=f"{daily_readiness.biocharge_score}",
                    unit="/ 100",
                    subtitle="On-strap readiness score",
                    sparkline=[],
                )
            )
        if daily_readiness.skin_temp_delta_c is not None:
            sign = "+" if daily_readiness.skin_temp_delta_c > 0 else ""
            kpis.append(
                KpiCardData(
                    key="skin_temp_delta",
                    title="Skin Temp Δ",
                    value=round(daily_readiness.skin_temp_delta_c, 2),
                    formatted_value=f"{sign}{daily_readiness.skin_temp_delta_c:.2f}",
                    unit="°C",
                    subtitle=(
                        f"{daily_readiness.avg_skin_temp_c:.2f}°C nocturnal avg"
                        if daily_readiness.avg_skin_temp_c is not None
                        else "vs 14-day baseline"
                    ),
                    status_badge=(
                        "Elevated" if abs(daily_readiness.skin_temp_delta_c) >= 0.5 else None
                    ),
                    sparkline=[],
                )
            )

    return TodayDashboardResponse(
        date=target_date,
        user_id=uid,
        device_mac=primary_mac,
        wear_coverage_pct=coverage,
        hr_slots_count=len(hr_rows),
        expected_hr_slots=expected_slots,
        is_complete=coverage >= 50.0,
        resting_hr_bpm=rhr,
        overnight_hrv_ms=overnight_hrv,
        hr_resolution=("1m" if hr1m_rows else "5m"),
        stress_resolution=("1m" if has_stress_1m else "30m"),
        activity_resolution=("1m" if has_act_1m else "15m"),
        spo2_resolution=("5m" if has_spo2_5m else "hourly"),
        kpis=kpis,
        heart_rate=[
            HrPoint(
                slot_index=r.slot_index,
                time_label=slot_to_hhmm(r.slot_index, 5),
                ts_utc=r.bucket_ts_utc,
                bpm=r.bpm,
            )
            for r in hr_rows
        ],
        heart_rate_1m=[
            Hr1mPoint(
                minute_index=r.minute_index,
                time_label=_minute_to_hhmm(r.minute_index),
                ts_utc=r.bucket_ts_utc,
                avg_bpm=r.avg_bpm,
                min_bpm=r.min_bpm,
                max_bpm=r.max_bpm,
                sample_count=r.sample_count,
            )
            for r in hr1m_rows
        ],
        skin_temperature=[
            SkinTempPoint(
                minute_index=r.minute_index,
                time_label=_minute_to_hhmm(r.minute_index),
                ts_utc=r.bucket_ts_utc,
                temp_c=r.temp_c,
                flags=r.flags,
            )
            for r in skin_rows
        ],
        respiratory_rate=[
            RespiratoryRatePoint(
                measured_ts_utc=r.measured_ts_utc,
                time_label=utc_to_local_hhmm(r.measured_ts_utc, r.tz_offset_min),
                breaths_per_min=r.breaths_per_min,
                is_event=bool(r.is_event),
                snr=r.snr,
            )
            for r in resp_rows
        ],
        daily_readiness=daily_readiness,
        energy=[
            EnergyPoint(
                slot_index=e.slot_index,
                time_label=slot_to_hhmm(e.slot_index, 5),
                score=e.score,
                delta=e.delta,
                driver=e.driver,
            )
            for e in energy_rows
        ],
        activity=[
            ActivityPoint(
                slot_index=a.slot_index,
                time_label=slot_to_hhmm(a.slot_index, 15),
                ts_utc=a.bucket_ts_utc,
                steps=a.steps,
                calories=a.calories,
                distance_m=a.distance_m,
            )
            for a in act_rows
        ],
        stress=[
            StressPoint(
                slot_index=s.slot_index,
                time_label=slot_to_hhmm(s.slot_index, 30),
                ts_utc=s.bucket_ts_utc,
                stress_value=s.stress_value,
                zone=stress_zone_for_value(s.stress_value),
            )
            for s in stress_rows
        ],
        hrv=[
            HrvPoint(
                slot_index=h.slot_index,
                time_label=slot_to_hhmm(h.slot_index, 30),
                ts_utc=h.bucket_ts_utc,
                hrv_ms=h.hrv_ms,
            )
            for h in hrv_rows
        ],
        spo2=[
            SpO2Point(
                hour_index=o.hour_index,
                time_label=f"{o.hour_index:02d}:00",
                ts_utc=o.bucket_ts_utc,
                min_spo2=o.min_spo2,
                max_spo2=o.max_spo2,
            )
            for o in spo2_rows
        ],
        sleep_sessions=[
            SleepSessionData(
                session_id=s.session_id,
                local_date=s.local_date,
                is_nap=bool(s.is_nap),
                start_ts_utc=s.start_ts_utc,
                end_ts_utc=s.end_ts_utc,
                tz_offset_min=s.tz_offset_min,
                total_min=s.total_min,
                deep_min=s.deep_min,
                light_min=s.light_min,
                rem_min=s.rem_min,
                awake_min=s.awake_min,
                efficiency_pct=compute_sleep_efficiency(s.total_min, s.awake_min),
                segments=[
                    SleepSegmentData(
                        seq_index=seg.seq_index,
                        stage=seg.stage,
                        start_ts_utc=seg.start_ts_utc,
                        duration_min=seg.duration_min,
                    )
                    for seg in s.segments
                ],
            )
            for s in sleep_rows
        ],
        point_measurements=[
            PointMeasurementData(
                metric_type=p.metric_type,
                measured_ts_utc=p.measured_ts_utc,
                tz_offset_min=p.tz_offset_min,
                value=p.value,
                source=p.source,
            )
            for p in filtered_points
        ],
        alerts=[
            AlertData(
                alert_type=a.alert_type,
                triggered_ts_utc=a.triggered_ts_utc,
                value=a.value,
                message=a.message,
            )
            for a in alert_rows
        ],
        hr_zones=hr_zones,
        stress_zones=stress_zones,
        workouts=[
            WorkoutOverlaySession(
                session_id=w.session_id,
                title=w.title or w.workout_subtype.title(),
                workout_type=w.workout_type,
                workout_subtype=w.workout_subtype,
                start_ts_utc=w.start_ts_utc,
                end_ts_utc=w.end_ts_utc,
                tz_offset_min=w.tz_offset_min,
                active_duration_sec=w.active_duration_sec,
                calories_burned=w.calories_burned,
                calories_source=w.calories_source,
                avg_hr_bpm=w.avg_hr_bpm,
                max_hr_bpm=w.max_hr_bpm,
                hr_samples=[
                    WorkoutOverlayHrSample(
                        ts_utc=smp.measured_ts_utc,
                        bpm=smp.bpm,
                        hr_zone=smp.hr_zone,
                    )
                    for smp in hr_samples_by_sid.get(w.session_id, [])
                ],
            )
            for w in workout_rows
        ],
    )


def _minute_to_hhmm(minute_index: int) -> str:
    return f"{minute_index // 60:02d}:{minute_index % 60:02d}"


def query_adaptive_intraday(
    session: Session,
    target_date: str,
    user_id: int | None = None,
) -> dict[str, Any]:
    """Return resolution-aware intraday series (1m/5m HR, 1m/30m stress, 1m/15m activity,
    5m/hourly SpO2, 1m skin temp, and overnight respiratory rate) with HK13 fallback.
    """
    user = resolve_user_in_session(session, user_id)
    if user is None:
        return {
            "date": target_date,
            "heart_rate": {"resolution": "5m", "points": []},
            "stress": {"resolution": "30m", "points": []},
            "activity": {"resolution": "15m", "points": []},
            "spo2": {"resolution": "hourly", "points": []},
            "skin_temperature": {"resolution": "1m", "points": []},
            "respiratory_rate": {"points": []},
        }

    uid = user.user_id
    strategy = user.merge_strategy
    priorities = get_user_device_priorities(session, uid)

    # Heart Rate: prefer 1m, fallback to 5m
    hr1m_rows = merge_hr_1m(
        session.scalars(
            select(HeartRate1m)
            .where(HeartRate1m.user_id == uid, HeartRate1m.local_date == target_date)
            .order_by(HeartRate1m.minute_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )
    if hr1m_rows:
        hr_series: dict[str, Any] = {
            "resolution": "1m",
            "points": [
                {
                    "minute_index": r.minute_index,
                    "time_label": _minute_to_hhmm(r.minute_index),
                    "bucket_ts_utc": r.bucket_ts_utc,
                    "avg_bpm": r.avg_bpm,
                    "min_bpm": r.min_bpm,
                    "max_bpm": r.max_bpm,
                    "sample_count": r.sample_count,
                }
                for r in hr1m_rows
            ],
        }
    else:
        hr5m_rows = merge_hr_5m(
            session.scalars(
                select(HeartRate5m)
                .where(HeartRate5m.user_id == uid, HeartRate5m.local_date == target_date)
                .order_by(HeartRate5m.slot_index)
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        hr_series = {
            "resolution": "5m",
            "points": [
                {
                    "slot_index": r.slot_index,
                    "time_label": slot_to_hhmm(r.slot_index, 5),
                    "bucket_ts_utc": r.bucket_ts_utc,
                    "avg_bpm": r.bpm,
                    "min_bpm": r.bpm,
                    "max_bpm": r.bpm,
                    "sample_count": 1,
                }
                for r in hr5m_rows
            ],
        }

    # Stress: prefer 1m, fallback to 30m
    stress1m_rows = merge_stress_1m(
        session.scalars(
            select(Stress1m)
            .where(Stress1m.user_id == uid, Stress1m.local_date == target_date)
            .order_by(Stress1m.minute_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )
    if stress1m_rows:
        stress_series: dict[str, Any] = {
            "resolution": "1m",
            "points": [
                {
                    "minute_index": r.minute_index,
                    "time_label": _minute_to_hhmm(r.minute_index),
                    "bucket_ts_utc": r.bucket_ts_utc,
                    "stress_value": r.stress_value,
                    "zone": stress_zone_for_value(r.stress_value),
                }
                for r in stress1m_rows
            ],
        }
    else:
        stress30m_rows = merge_stress_30m(
            session.scalars(
                select(Stress30m)
                .where(Stress30m.user_id == uid, Stress30m.local_date == target_date)
                .order_by(Stress30m.slot_index)
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        stress_series = {
            "resolution": "30m",
            "points": [
                {
                    "slot_index": r.slot_index,
                    "time_label": slot_to_hhmm(r.slot_index, 30),
                    "bucket_ts_utc": r.bucket_ts_utc,
                    "stress_value": r.stress_value,
                    "zone": stress_zone_for_value(r.stress_value),
                }
                for r in stress30m_rows
            ],
        }

    # Activity: prefer 1m, fallback to 15m
    act1m_rows = merge_activity_1m(
        session.scalars(
            select(Activity1m)
            .where(Activity1m.user_id == uid, Activity1m.local_date == target_date)
            .order_by(Activity1m.minute_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )
    if act1m_rows:
        activity_series: dict[str, Any] = {
            "resolution": "1m",
            "points": [
                {
                    "minute_index": r.minute_index,
                    "time_label": _minute_to_hhmm(r.minute_index),
                    "bucket_ts_utc": r.bucket_ts_utc,
                    "steps": r.steps,
                    "intensity": r.intensity,
                    "wear_state": r.wear_state,
                }
                for r in act1m_rows
            ],
        }
    else:
        act15m_rows = merge_activity_15m(
            session.scalars(
                select(Activity15m)
                .where(Activity15m.user_id == uid, Activity15m.local_date == target_date)
                .order_by(Activity15m.slot_index)
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        activity_series = {
            "resolution": "15m",
            "points": [
                {
                    "slot_index": r.slot_index,
                    "time_label": slot_to_hhmm(r.slot_index, 15),
                    "bucket_ts_utc": r.bucket_ts_utc,
                    "steps": r.steps,
                    "calories": r.calories,
                    "distance_m": r.distance_m,
                }
                for r in act15m_rows
            ],
        }

    # SpO2: prefer 5m readings, fallback to hourly
    spo2_read_rows = merge_spo2_readings(
        session.scalars(
            select(SpO2Reading)
            .where(SpO2Reading.user_id == uid, SpO2Reading.local_date == target_date)
            .order_by(SpO2Reading.measured_ts_utc)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )
    if spo2_read_rows:
        spo2_series: dict[str, Any] = {
            "resolution": "5m",
            "points": [
                {
                    "measured_ts_utc": r.measured_ts_utc,
                    "time_label": utc_to_local_hhmm(r.measured_ts_utc, r.tz_offset_min),
                    "spo2_pct": r.spo2_pct,
                    "source": r.source,
                }
                for r in spo2_read_rows
            ],
        }
    else:
        spo2_hr_rows = merge_spo2_hourly(
            session.scalars(
                select(SpO2Hourly)
                .where(SpO2Hourly.user_id == uid, SpO2Hourly.local_date == target_date)
                .order_by(SpO2Hourly.hour_index)
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        spo2_series = {
            "resolution": "hourly",
            "points": [
                {
                    "hour_index": r.hour_index,
                    "time_label": f"{r.hour_index:02d}:00",
                    "bucket_ts_utc": r.bucket_ts_utc,
                    "min_spo2": r.min_spo2,
                    "max_spo2": r.max_spo2,
                }
                for r in spo2_hr_rows
            ],
        }

    # Skin temperature (1m, Helio-specific)
    skin_rows = merge_skin_temp_1m(
        session.scalars(
            select(SkinTemperature1m)
            .where(SkinTemperature1m.user_id == uid, SkinTemperature1m.local_date == target_date)
            .order_by(SkinTemperature1m.minute_index)
        ).all(),
        strategy=strategy,
        priorities=priorities,
    )
    skin_series: dict[str, Any] = {
        "resolution": "1m",
        "points": [
            {
                "minute_index": r.minute_index,
                "time_label": _minute_to_hhmm(r.minute_index),
                "bucket_ts_utc": r.bucket_ts_utc,
                "temp_c": r.temp_c,
                "flags": r.flags,
            }
            for r in skin_rows
        ],
    }

    # Overnight respiratory rate
    resp_rows = list(
        session.scalars(
            select(SleepRespiratoryRate)
            .where(
                SleepRespiratoryRate.user_id == uid,
                SleepRespiratoryRate.local_date == target_date,
            )
            .order_by(SleepRespiratoryRate.measured_ts_utc)
        ).all()
    )
    resp_series: dict[str, Any] = {
        "points": [
            {
                "measured_ts_utc": r.measured_ts_utc,
                "time_label": utc_to_local_hhmm(r.measured_ts_utc, r.tz_offset_min),
                "breaths_per_min": r.breaths_per_min,
                "is_event": bool(r.is_event),
                "snr": r.snr,
            }
            for r in resp_rows
        ]
    }

    return {
        "date": target_date,
        "heart_rate": hr_series,
        "stress": stress_series,
        "activity": activity_series,
        "spo2": spo2_series,
        "skin_temperature": skin_series,
        "respiratory_rate": resp_series,
    }


def query_hr_1s_window(
    session: Session,
    user_id: int,
    start_ts_utc: int,
    end_ts_utc: int,
) -> list[dict[str, int]]:
    """Unpack lossless 1 Hz heart_rate_1s_blocks for [start_ts_utc, end_ts_utc]."""
    if end_ts_utc < start_ts_utc:
        return []
    blocks = list(
        session.scalars(
            select(HeartRate1sBlock)
            .where(
                HeartRate1sBlock.user_id == user_id,
                HeartRate1sBlock.start_ts_utc >= start_ts_utc - 300,
                HeartRate1sBlock.start_ts_utc <= end_ts_utc,
            )
            .order_by(HeartRate1sBlock.start_ts_utc)
        ).all()
    )
    samples_by_ts: dict[int, int] = {}
    for blk in blocks:
        blob = blk.bpm_blob[: blk.sample_count]
        base = blk.start_ts_utc
        for offset, bpm in enumerate(blob):
            ts = base + offset
            if start_ts_utc <= ts <= end_ts_utc and 30 <= bpm <= 240:
                if ts not in samples_by_ts or bpm > samples_by_ts[ts]:
                    samples_by_ts[ts] = bpm
    return [{"ts_utc": ts, "bpm": bpm} for ts, bpm in sorted(samples_by_ts.items())]
