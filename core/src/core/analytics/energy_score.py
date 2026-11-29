"""Pandas-powered Energy Score (BodyBattery 1-100) & daily health summary analytics."""

from __future__ import annotations

import datetime
import time

import pandas as pd

from core.db.repository import WatchRepository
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
    device_mac: str,
    local_date: str,
    starting_score: float = 50.0,
    computed_utc: int | None = None,
) -> tuple[list[EnergyScore5mDTO], WriteStats]:
    """Compute 288 x 5-min BodyBattery scores (1-100) using Pandas and persist idempotently."""
    ts_now = computed_utc if computed_utc is not None else int(time.time())

    hr_df = repo.read_table_df(
        "heart_rate_5m", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    act_df = repo.read_table_df(
        "activity_15m", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    stress_df = repo.read_table_df(
        "stress_30m", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    hrv_df = repo.read_table_df(
        "hrv_30m", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    spo2_df = repo.read_table_df(
        "spo2_hourly", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    sleep_df = repo.read_table_df(
        "sleep_sessions", device_mac=device_mac, date_from=local_date, date_to=local_date
    )

    # Determine the latest 5-minute slot to compute (stop at current local time for today)
    target_d = datetime.date.fromisoformat(local_date)
    now_local = datetime.datetime.fromtimestamp(ts_now).astimezone()
    if target_d > now_local.date():
        max_slot = -1
    elif target_d == now_local.date():
        max_slot = min(287, (now_local.hour * 60 + now_local.minute) // 5)
    else:
        max_slot = 287

    if max_slot < 0:
        repo.prune_energy_scores_after(device_mac, local_date, -1)
        return [], WriteStats(
            domain="energy_scores_5m",
            fetched_raw=0,
            valid_records=0,
            skipped_invalid=0,
            inserted=0,
            updated=0,
            unchanged=0,
        )

    # Build canonical 5-minute DataFrame grid up to max_slot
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

    # Mark sleep slots on the 288-slot grid
    grid["is_sleeping"] = False
    sleep_recovery_per_slot = 0.0
    if not sleep_df.empty:
        target_d = datetime.date.fromisoformat(local_date)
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

        # Optimal 7-9h duration score + deep ratio + awake penalty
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

    # Walk 288 slots chronologically computing energy score (1..100)
    score = max(1.0, min(100.0, float(starting_score)))
    dtos: list[EnergyScore5mDTO] = []

    for row in grid.itertuples(index=False):
        delta = 0.0
        driver = "baseline"
        if row.is_sleeping:
            # Diminishing returns above 45 (per D9/C0116l.java)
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
                device_mac=device_mac,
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
        repo.prune_energy_scores_after(device_mac, local_date, max_slot)
    return dtos, stats


def build_daily_summary(
    repo: WatchRepository,
    device_mac: str,
    local_date: str,
) -> dict[str, object]:
    """Aggregate a day's metrics from SQLite using Pandas DataFrames."""
    hr_df = repo.read_table_df(
        "heart_rate_5m", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    act_df = repo.read_table_df(
        "activity_15m", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    daily_df = repo.read_table_df(
        "daily_activity_summary", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    spo2_df = repo.read_table_df(
        "spo2_hourly", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    stress_df = repo.read_table_df(
        "stress_30m", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    hrv_df = repo.read_table_df(
        "hrv_30m", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    sleep_df = repo.read_table_df(
        "sleep_sessions", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    energy_df = repo.read_table_df(
        "energy_scores_5m", device_mac=device_mac, date_from=local_date, date_to=local_date
    )
    bat_df = repo.read_table_df("battery_readings", device_mac=device_mac)

    summary: dict[str, object] = {"device_mac": device_mac, "local_date": local_date}

    if not daily_df.empty:
        r = daily_df.iloc[-1]
        summary["steps"] = int(r["total_steps"])
        summary["calories"] = int(r["calories"])
        summary["distance_m"] = int(r["distance_m"])
    elif not act_df.empty:
        summary["steps"] = int(act_df["steps"].sum())
        summary["calories"] = int(act_df["calories"].sum())
        summary["distance_m"] = int(act_df["distance_m"].sum())
    else:
        summary["steps"] = None

    if not hr_df.empty:
        summary["hr_min"] = int(hr_df["bpm"].min())
        summary["hr_avg"] = round(float(hr_df["bpm"].mean()), 1)
        summary["hr_max"] = int(hr_df["bpm"].max())
        summary["hr_samples"] = int(len(hr_df))
    else:
        summary["hr_samples"] = 0

    if not sleep_df.empty:
        summary["sleep_total_min"] = int(sleep_df["total_min"].sum())
        summary["sleep_deep_min"] = int(sleep_df["deep_min"].sum())
        summary["sleep_light_min"] = int(sleep_df["light_min"].sum())
        summary["sleep_rem_min"] = int(sleep_df["rem_min"].sum())
        summary["sleep_awake_min"] = int(sleep_df["awake_min"].sum())
    else:
        summary["sleep_total_min"] = 0

    if not spo2_df.empty:
        summary["spo2_min"] = int(spo2_df["min_spo2"].min())
        summary["spo2_max"] = int(spo2_df["max_spo2"].max())
    else:
        summary["spo2_min"] = None

    if not stress_df.empty:
        summary["stress_avg"] = round(float(stress_df["stress_value"].mean()), 1)
        summary["stress_max"] = int(stress_df["stress_value"].max())
    else:
        summary["stress_avg"] = None

    if not hrv_df.empty:
        summary["hrv_avg_ms"] = round(float(hrv_df["hrv_ms"].mean()), 1)
        summary["hrv_min_ms"] = int(hrv_df["hrv_ms"].min())
        summary["hrv_max_ms"] = int(hrv_df["hrv_ms"].max())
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
