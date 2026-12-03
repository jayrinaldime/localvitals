"""Pandas-powered Energy Score (BodyBattery 1-100) & daily health summary analytics (v2 multi-user)."""

from __future__ import annotations

import datetime
import time

import pandas as pd
from sqlalchemy import select

from core.db.models import (
    Activity15m,
    DailyActivitySummary,
    HeartRate5m,
    HRV30m,
    SleepSession,
    SpO2Hourly,
    Stress30m,
    User,
)
from core.db.repository import WatchRepository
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
from core.schemas import EnergyScore5mDTO, WriteStats


def _sleep_quality_multiplier(
    sleep_hr_avg: float | None,
    sleep_stress_avg: float | None,
    sleep_spo2_avg: float | None,
) -> float:
    """Physiological quality multiplier in [0.75, 1.00] matching D9/C0116l.java logic."""
    mult = 1.0
    if sleep_hr_avg is not None:
        if not (45.0 <= sleep_hr_avg <= 80.0):
            mult -= 0.08
    if sleep_stress_avg is not None and sleep_stress_avg >= 30.0:
        mult -= min(0.10, (sleep_stress_avg - 30.0) / 300.0)
    if sleep_spo2_avg is not None and sleep_spo2_avg < 95.0:
        mult -= min(0.07, (95.0 - sleep_spo2_avg) * 0.02)
    return max(0.75, min(1.0, mult))


def compute_energy_score_for_date(
    repo: WatchRepository,
    user_id: int,
    local_date: str,
    starting_score: float = 50.0,
    computed_utc: int | None = None,
) -> tuple[list[EnergyScore5mDTO], WriteStats]:
    """Compute 288 x 5-min BodyBattery scores (1-100) from a user's merged multi-watch telemetry."""
    ts_now = computed_utc if computed_utc is not None else int(time.time())

    with repo.session() as sess:
        user = sess.get(User, user_id)
        strategy = user.merge_strategy if user else "max"
        priorities = get_user_device_priorities(sess, user_id)

        hr_merged = merge_hr_5m(
            sess.scalars(
                select(HeartRate5m).where(
                    HeartRate5m.user_id == user_id, HeartRate5m.local_date == local_date
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        act_merged = merge_activity_15m(
            sess.scalars(
                select(Activity15m).where(
                    Activity15m.user_id == user_id, Activity15m.local_date == local_date
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        stress_merged = merge_stress_30m(
            sess.scalars(
                select(Stress30m).where(
                    Stress30m.user_id == user_id, Stress30m.local_date == local_date
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        hrv_merged = merge_hrv_30m(
            sess.scalars(
                select(HRV30m).where(HRV30m.user_id == user_id, HRV30m.local_date == local_date)
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        spo2_merged = merge_spo2_hourly(
            sess.scalars(
                select(SpO2Hourly).where(
                    SpO2Hourly.user_id == user_id, SpO2Hourly.local_date == local_date
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        sleep_merged = merge_sleep_sessions(
            sess.scalars(
                select(SleepSession).where(
                    SleepSession.user_id == user_id, SleepSession.local_date == local_date
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )

    hr_df = pd.DataFrame([{"slot_index": r.slot_index, "bpm": r.bpm} for r in hr_merged])
    act_df = pd.DataFrame(
        [{"slot_index": r.slot_index, "steps": r.steps, "calories": r.calories} for r in act_merged]
    )
    stress_df = pd.DataFrame(
        [{"slot_index": r.slot_index, "stress_value": r.stress_value} for r in stress_merged]
    )
    hrv_df = pd.DataFrame([{"slot_index": r.slot_index, "hrv_ms": r.hrv_ms} for r in hrv_merged])
    spo2_df = pd.DataFrame(
        [
            {"hour_index": r.hour_index, "min_spo2": r.min_spo2, "max_spo2": r.max_spo2}
            for r in spo2_merged
        ]
    )
    sleep_df = pd.DataFrame(
        [
            {
                "tz_offset_min": s.tz_offset_min,
                "start_ts_utc": s.start_ts_utc,
                "end_ts_utc": s.end_ts_utc,
                "total_min": s.total_min,
                "deep_min": s.deep_min,
                "awake_min": s.awake_min,
            }
            for s in sleep_merged
        ]
    )

    target_d = datetime.date.fromisoformat(local_date)
    now_local = datetime.datetime.fromtimestamp(ts_now).astimezone()
    if target_d > now_local.date():
        max_slot = -1
    elif target_d == now_local.date():
        max_slot = min(287, (now_local.hour * 60 + now_local.minute) // 5)
    else:
        max_slot = 287

    if max_slot < 0:
        repo.prune_energy_scores_after(user_id, local_date, -1)
        return [], WriteStats(
            domain="energy_scores_5m",
            fetched_raw=0,
            valid_records=0,
            skipped_invalid=0,
            inserted=0,
            updated=0,
            unchanged=0,
        )

    grid = pd.DataFrame({"slot_index": range(max_slot + 1)})
    grid["slot_15m"] = grid["slot_index"] // 3
    grid["slot_30m"] = grid["slot_index"] // 6
    grid["hour_index"] = grid["slot_index"] // 12

    if not hr_df.empty:
        grid = grid.merge(hr_df[["slot_index", "bpm"]], on="slot_index", how="left")
    else:
        grid["bpm"] = pd.NA

    if not act_df.empty:
        act_scaled = act_df[["slot_index", "steps", "calories"]].rename(
            columns={"slot_index": "slot_15m"}
        )
        act_scaled["steps_5m"] = act_scaled["steps"] / 3.0
        act_scaled["cal_5m"] = act_scaled["calories"] / 3.0
        grid = grid.merge(act_scaled[["slot_15m", "steps_5m", "cal_5m"]], on="slot_15m", how="left")
    else:
        grid["steps_5m"] = 0.0
        grid["cal_5m"] = 0.0

    if not stress_df.empty:
        grid = grid.merge(
            stress_df[["slot_index", "stress_value"]].rename(columns={"slot_index": "slot_30m"}),
            on="slot_30m",
            how="left",
        )
    else:
        grid["stress_value"] = pd.NA

    if not hrv_df.empty:
        grid = grid.merge(
            hrv_df[["slot_index", "hrv_ms"]].rename(columns={"slot_index": "slot_30m"}),
            on="slot_30m",
            how="left",
        )
    else:
        grid["hrv_ms"] = pd.NA

    if not spo2_df.empty:
        spo2_avg = spo2_df[["hour_index", "min_spo2", "max_spo2"]].copy()
        spo2_avg["spo2_mid"] = (spo2_avg["min_spo2"] + spo2_avg["max_spo2"]) / 2.0
        grid = grid.merge(spo2_avg[["hour_index", "spo2_mid"]], on="hour_index", how="left")
    else:
        grid["spo2_mid"] = pd.NA

    grid["is_sleeping"] = False
    sleep_recovery_per_slot = 0.0
    if not sleep_df.empty:
        for _, srow in sleep_df.iterrows():
            tz = datetime.timezone(datetime.timedelta(minutes=int(srow["tz_offset_min"])))
            day_start_ts = int(
                datetime.datetime.combine(target_d, datetime.time.min, tzinfo=tz).timestamp()
            )
            s_slot = max(0, (int(srow["start_ts_utc"]) - day_start_ts) // 300)
            e_slot = min(287, (int(srow["end_ts_utc"]) - day_start_ts) // 300)
            if e_slot >= s_slot:
                grid.loc[
                    (grid["slot_index"] >= s_slot) & (grid["slot_index"] <= e_slot), "is_sleeping"
                ] = True

        total_sleep_min = float(sleep_df["total_min"].sum())
        deep_min = float(sleep_df["deep_min"].sum())
        awake_min = float(sleep_df["awake_min"].sum())
        sleep_slots = max(1, int(grid["is_sleeping"].sum()))

        dur_factor = min(1.0, total_sleep_min / 480.0)
        deep_factor = min(1.0, deep_min / 120.0)
        awake_ratio = awake_min / max(1.0, total_sleep_min)
        base_recovery = (35.0 * dur_factor + 20.0 * deep_factor) * max(0.5, 1.0 - awake_ratio)

        sleeping_rows = grid[grid["is_sleeping"]]
        hr_avg = (
            float(sleeping_rows["bpm"].dropna().mean())
            if sleeping_rows["bpm"].notna().any()
            else None
        )
        st_avg = (
            float(sleeping_rows["stress_value"].dropna().mean())
            if sleeping_rows["stress_value"].notna().any()
            else None
        )
        sp_avg = (
            float(sleeping_rows["spo2_mid"].dropna().mean())
            if sleeping_rows["spo2_mid"].notna().any()
            else None
        )
        total_recovery = base_recovery * _sleep_quality_multiplier(hr_avg, st_avg, sp_avg)
        sleep_recovery_per_slot = total_recovery / sleep_slots

    score = max(1.0, min(100.0, float(starting_score)))
    dtos: list[EnergyScore5mDTO] = []

    for row in grid.itertuples(index=False):
        delta = 0.0
        driver = "baseline"
        if row.is_sleeping:
            damp = 1.0 if score < 45.0 else max(0.35, 1.0 - ((score - 45.0) / 110.0))
            delta = sleep_recovery_per_slot * damp
            driver = "sleep_recovery"
        else:
            steps_5m = float(row.steps_5m) if pd.notna(row.steps_5m) else 0.0
            stress_v = float(row.stress_value) if pd.notna(row.stress_value) else None
            bpm_v = float(row.bpm) if pd.notna(row.bpm) else None
            hrv_v = float(row.hrv_ms) if pd.notna(row.hrv_ms) else None

            if steps_5m >= 150.0:
                delta -= min(1.5, steps_5m / 250.0)
                driver = "activity_drain"
            elif stress_v is not None and stress_v >= 60.0:
                delta -= min(0.8, (stress_v - 50.0) / 60.0)
                driver = "stress_drain"
            elif bpm_v is not None and bpm_v >= 110.0:
                delta -= min(1.0, (bpm_v - 100.0) / 60.0)
                driver = "elevated_hr_drain"
            elif stress_v is not None and stress_v < 30.0 and steps_5m < 20.0:
                delta += 0.20 if (hrv_v is not None and hrv_v >= 50.0) else 0.12
                driver = "rest_recovery"
            else:
                delta -= 0.06
                driver = "awake_baseline"

        score = max(1.0, min(100.0, score + delta))
        dtos.append(
            EnergyScore5mDTO(
                user_id=user_id,
                local_date=local_date,
                slot_index=int(row.slot_index),
                score=int(round(score)),
                delta=round(delta, 4),
                driver=driver,
                computed_utc=ts_now,
            )
        )

    stats = repo.upsert_energy_scores(dtos)
    if max_slot < 287:
        repo.prune_energy_scores_after(user_id, local_date, max_slot)
    return dtos, stats


def build_daily_summary(
    repo: WatchRepository,
    user_id: int,
    local_date: str,
) -> dict[str, object]:
    """Aggregate a user's merged daily metrics from SQLite."""
    with repo.session() as sess:
        user = sess.get(User, user_id)
        strategy = user.merge_strategy if user else "max"
        priorities = get_user_device_priorities(sess, user_id)

        hr_merged = merge_hr_5m(
            sess.scalars(
                select(HeartRate5m).where(
                    HeartRate5m.user_id == user_id, HeartRate5m.local_date == local_date
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        act_merged = merge_activity_15m(
            sess.scalars(
                select(Activity15m).where(
                    Activity15m.user_id == user_id, Activity15m.local_date == local_date
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        daily_merged = merge_daily_activity_summary(
            sess.scalars(
                select(DailyActivitySummary).where(
                    DailyActivitySummary.user_id == user_id,
                    DailyActivitySummary.local_date == local_date,
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        spo2_merged = merge_spo2_hourly(
            sess.scalars(
                select(SpO2Hourly).where(
                    SpO2Hourly.user_id == user_id, SpO2Hourly.local_date == local_date
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        stress_merged = merge_stress_30m(
            sess.scalars(
                select(Stress30m).where(
                    Stress30m.user_id == user_id, Stress30m.local_date == local_date
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        hrv_merged = merge_hrv_30m(
            sess.scalars(
                select(HRV30m).where(HRV30m.user_id == user_id, HRV30m.local_date == local_date)
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )
        sleep_merged = merge_sleep_sessions(
            sess.scalars(
                select(SleepSession).where(
                    SleepSession.user_id == user_id, SleepSession.local_date == local_date
                )
            ).all(),
            strategy=strategy,
            priorities=priorities,
        )

    energy_df = repo.read_table_df(
        "energy_scores_5m", user_id=user_id, date_from=local_date, date_to=local_date
    )
    assignments = repo.list_user_assignments(user_id, active_only=True)
    primary_mac = assignments[0].device_mac if assignments else None
    bat_df = (
        repo.read_table_df("battery_readings", device_mac=primary_mac)
        if primary_mac
        else pd.DataFrame()
    )

    summary: dict[str, object] = {
        "user_id": user_id,
        "device_mac": primary_mac,
        "local_date": local_date,
    }

    if act_merged:
        summary["steps"] = sum(a.steps for a in act_merged)
        summary["calories"] = sum(a.calories for a in act_merged)
        summary["distance_m"] = sum(a.distance_m for a in act_merged)
        if daily_merged and daily_merged[0].total_steps > int(str(summary["steps"])):
            summary["steps"] = daily_merged[0].total_steps
            summary["calories"] = daily_merged[0].calories
            summary["distance_m"] = daily_merged[0].distance_m
    elif daily_merged:
        summary["steps"] = daily_merged[0].total_steps
        summary["calories"] = daily_merged[0].calories
        summary["distance_m"] = daily_merged[0].distance_m
    else:
        summary["steps"] = None

    if hr_merged:
        bpms = [r.bpm for r in hr_merged]
        summary["hr_min"] = min(bpms)
        summary["hr_avg"] = round(sum(bpms) / len(bpms), 1)
        summary["hr_max"] = max(bpms)
        summary["hr_samples"] = len(bpms)
    else:
        summary["hr_samples"] = 0

    if sleep_merged:
        summary["sleep_total_min"] = sum(s.total_min for s in sleep_merged)
        summary["sleep_deep_min"] = sum(s.deep_min for s in sleep_merged)
        summary["sleep_light_min"] = sum(s.light_min for s in sleep_merged)
        summary["sleep_rem_min"] = sum(s.rem_min for s in sleep_merged)
        summary["sleep_awake_min"] = sum(s.awake_min for s in sleep_merged)
    else:
        summary["sleep_total_min"] = 0

    if spo2_merged:
        summary["spo2_min"] = min(s.min_spo2 for s in spo2_merged)
        summary["spo2_max"] = max(s.max_spo2 for s in spo2_merged)
    else:
        summary["spo2_min"] = None

    if stress_merged:
        vals = [s.stress_value for s in stress_merged]
        summary["stress_avg"] = round(sum(vals) / len(vals), 1)
        summary["stress_max"] = max(vals)
    else:
        summary["stress_avg"] = None

    if hrv_merged:
        vals = [h.hrv_ms for h in hrv_merged]
        summary["hrv_avg_ms"] = round(sum(vals) / len(vals), 1)
        summary["hrv_min_ms"] = min(vals)
        summary["hrv_max_ms"] = max(vals)
    else:
        summary["hrv_avg_ms"] = None

    if not energy_df.empty:
        summary["energy_latest"] = int(energy_df.sort_values("slot_index").iloc[-1]["score"])
        summary["energy_min"] = int(energy_df["score"].min())
        summary["energy_max"] = int(energy_df["score"].max())
    else:
        summary["energy_latest"] = None

    if not bat_df.empty:
        latest_b = bat_df.sort_values("recorded_ts_utc").iloc[-1]
        summary["battery_pct"] = int(latest_b["level_pct"])
        summary["is_charging"] = bool(latest_b["is_charging"])
    else:
        summary["battery_pct"] = None

    return summary
