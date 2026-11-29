"""Statistical trend engine: SMA, baselines, deltas, OLS slopes, anomalies, weekday/weekend."""

from __future__ import annotations

import datetime as dt
import math
from collections.abc import Sequence

from core.queries.schemas import (
    AnomalyItem,
    BaselineBand,
    DailyMetricRow,
    KpiDelta,
    Polarity,
    TrendDirection,
    TrendScorecardItem,
    WeekdayWeekendRow,
)

# True = higher is better; False = lower is better
HIGHER_IS_BETTER: dict[str, bool] = {
    "steps": True,
    "sleep_total_min": True,
    "sleep_efficiency_pct": True,
    "overnight_hrv": True,
    "hrv_avg": True,
    "energy_peak": True,
    "resting_hr": False,
    "hr_avg": False,
    "stress_avg": False,
}


def compute_polarity(metric: str, delta_abs: float | None, neutral_eps: float = 0.01) -> Polarity:
    if delta_abs is None or abs(delta_abs) < neutral_eps:
        return "neutral"
    higher_good = HIGHER_IS_BETTER.get(metric, True)
    if higher_good:
        return "positive" if delta_abs > 0 else "negative"
    return "positive" if delta_abs < 0 else "negative"


def compute_baseline(values: Sequence[float | None], min_samples: int = 5) -> BaselineBand | None:
    clean = [float(v) for v in values if v is not None]
    n = len(clean)
    if n < min_samples:
        return None
    mean = sum(clean) / n
    variance = sum((x - mean) ** 2 for x in clean) / (n - 1) if n > 1 else 0.0
    std = math.sqrt(variance)
    return BaselineBand(
        mean=round(mean, 2),
        std=round(std, 2),
        low=round(mean - std, 2),
        high=round(mean + std, 2),
        sample_days=n,
    )


def compute_sma(values: Sequence[float | None], window: int = 7) -> list[float | None]:
    result: list[float | None] = []
    for i in range(len(values)):
        slice_vals = [float(v) for v in values[max(0, i - window + 1) : i + 1] if v is not None]
        if not slice_vals:
            result.append(None)
        else:
            result.append(round(sum(slice_vals) / len(slice_vals), 2))
    return result


def compute_period_delta(
    metric: str,
    current_vals: Sequence[float | None],
    previous_vals: Sequence[float | None],
    label: str = "",
) -> KpiDelta | None:
    curr = [float(v) for v in current_vals if v is not None]
    prev = [float(v) for v in previous_vals if v is not None]
    if not curr or not prev:
        return None
    curr_mean = sum(curr) / len(curr)
    prev_mean = sum(prev) / len(prev)
    delta_abs = round(curr_mean - prev_mean, 2)
    delta_pct = round(100.0 * delta_abs / prev_mean, 1) if abs(prev_mean) > 1e-9 else None
    return KpiDelta(
        delta_abs=delta_abs,
        delta_pct=delta_pct,
        polarity=compute_polarity(metric, delta_abs),
        label=label,
    )


def compute_ols_slope(indexed_values: Sequence[tuple[int, float]]) -> tuple[float, float] | None:
    """Return (slope_per_day, intercept) via OLS on (day_index, value) pairs."""
    n = len(indexed_values)
    if n < 2:
        return None
    xs = [float(x) for x, _ in indexed_values]
    ys = [float(y) for _, y in indexed_values]
    x_mean = sum(xs) / n
    y_mean = sum(ys) / n
    denom = sum((x - x_mean) ** 2 for x in xs)
    if denom <= 1e-12:
        return (0.0, y_mean)
    slope = sum((x - x_mean) * (y - y_mean) for x, y in zip(xs, ys, strict=True)) / denom
    intercept = y_mean - slope * x_mean
    return (slope, intercept)


def classify_trend(
    metric: str,
    indexed_values: Sequence[tuple[int, float]],
    min_samples: int = 5,
) -> tuple[TrendDirection, float | None]:
    """Classify trend as improving / stable / declining / insufficient_data."""
    if len(indexed_values) < min_samples:
        return ("insufficient_data", None)
    ols = compute_ols_slope(indexed_values)
    if ols is None:
        return ("insufficient_data", None)
    slope_per_day, _ = ols
    slope_per_week = round(slope_per_day * 7.0, 2)

    ys = [y for _, y in indexed_values]
    span_days = max(1, indexed_values[-1][0] - indexed_values[0][0])
    total_change = slope_per_day * span_days
    mean = sum(ys) / len(ys)
    std = math.sqrt(sum((y - mean) ** 2 for y in ys) / (len(ys) - 1)) if len(ys) > 1 else 0.0

    # Gate against noise: require meaningful shift relative to personal variance
    threshold = max(0.35 * std, 0.02 * abs(mean), 0.25)
    if abs(total_change) < threshold:
        return ("stable", slope_per_week)

    polarity = compute_polarity(metric, total_change)
    if polarity == "positive":
        return ("improving", slope_per_week)
    if polarity == "negative":
        return ("declining", slope_per_week)
    return ("stable", slope_per_week)


def _extract_metric(row: DailyMetricRow, metric: str) -> float | None:
    val = getattr(row, metric, None)
    return float(val) if val is not None else None


def build_scorecards(
    current_rows: Sequence[DailyMetricRow],
    previous_rows: Sequence[DailyMetricRow],
) -> list[TrendScorecardItem]:
    specs = [
        ("resting_hr", "Resting HR", "bpm"),
        ("overnight_hrv", "Overnight HRV", "ms"),
        ("sleep_total_min", "Sleep Duration", "min"),
        ("steps", "Daily Steps", "steps"),
        ("stress_avg", "Average Stress", "pts"),
        ("energy_peak", "Energy Peak", "pts"),
    ]
    items: list[TrendScorecardItem] = []
    for metric, title, unit in specs:
        curr_indexed: list[tuple[int, float]] = []
        curr_vals: list[float] = []
        for idx, row in enumerate(current_rows):
            val = _extract_metric(row, metric)
            if val is not None:
                curr_indexed.append((idx, val))
                curr_vals.append(val)
        prev_vals = [v for r in previous_rows if (v := _extract_metric(r, metric)) is not None]

        curr_avg = round(sum(curr_vals) / len(curr_vals), 1) if curr_vals else None
        prev_avg = round(sum(prev_vals) / len(prev_vals), 1) if prev_vals else None
        delta_abs = (
            round(curr_avg - prev_avg, 1) if curr_avg is not None and prev_avg is not None else None
        )
        delta_pct = (
            round(100.0 * delta_abs / prev_avg, 1)
            if delta_abs is not None and prev_avg is not None and abs(prev_avg) > 1e-9
            else None
        )
        direction, slope_per_week = classify_trend(metric, curr_indexed)
        items.append(
            TrendScorecardItem(
                metric=metric,
                title=title,
                unit=unit,
                current_avg=curr_avg,
                previous_avg=prev_avg,
                delta_abs=delta_abs,
                delta_pct=delta_pct,
                polarity=compute_polarity(metric, delta_abs),
                direction=direction,
                slope_per_week=slope_per_week,
                sample_days=len(curr_vals),
            )
        )
    return items


def detect_anomalies(
    rows: Sequence[DailyMetricRow],
    baselines: dict[str, BaselineBand | None],
) -> list[AnomalyItem]:
    anomalies: list[AnomalyItem] = []
    rhr_base = baselines.get("resting_hr")
    hrv_base = baselines.get("overnight_hrv")
    stress_base = baselines.get("stress_avg")

    for row in reversed(rows):
        z_rhr: float | None = None
        z_hrv: float | None = None

        if row.resting_hr is not None and rhr_base and rhr_base.std > 0.5:
            z_rhr = round((row.resting_hr - rhr_base.mean) / rhr_base.std, 2)
        if row.overnight_hrv is not None and hrv_base and hrv_base.std > 0.5:
            z_hrv = round((row.overnight_hrv - hrv_base.mean) / hrv_base.std, 2)

        # Compound recovery strain
        if z_rhr is not None and z_hrv is not None and z_rhr >= 1.2 and z_hrv <= -1.2:
            anomalies.append(
                AnomalyItem(
                    date=row.date,
                    category="recovery_strain",
                    severity="high",
                    title="Recovery Strain",
                    detail=(
                        f"RHR {row.resting_hr:.0f} bpm ({z_rhr:+.1f}σ) and "
                        f"HRV {row.overnight_hrv:.0f} ms ({z_hrv:+.1f}σ) vs. 30D baseline"
                    ),
                    z_score=z_rhr,
                )
            )
        else:
            if z_rhr is not None and z_rhr >= 1.5 and row.resting_hr is not None:
                anomalies.append(
                    AnomalyItem(
                        date=row.date,
                        category="elevated_rhr",
                        severity="warning",
                        title="Elevated Resting HR",
                        detail=(
                            f"RHR reached {row.resting_hr:.0f} bpm "
                            f"({z_rhr:+.1f}σ above baseline {rhr_base.mean:.0f} bpm)"
                            if rhr_base
                            else f"RHR {row.resting_hr:.0f} bpm"
                        ),
                        z_score=z_rhr,
                    )
                )
            if z_hrv is not None and z_hrv <= -1.5 and row.overnight_hrv is not None:
                anomalies.append(
                    AnomalyItem(
                        date=row.date,
                        category="suppressed_hrv",
                        severity="warning",
                        title="Suppressed Overnight HRV",
                        detail=(
                            f"HRV dropped to {row.overnight_hrv:.0f} ms "
                            f"({z_hrv:+.1f}σ below baseline {hrv_base.mean:.0f} ms)"
                            if hrv_base
                            else f"HRV {row.overnight_hrv:.0f} ms"
                        ),
                        z_score=z_hrv,
                    )
                )

        if row.spo2_min is not None and row.spo2_min < 95:
            anomalies.append(
                AnomalyItem(
                    date=row.date,
                    category="spo2_dip",
                    severity="high" if row.spo2_min < 90 else "warning",
                    title="Blood Oxygen Dip",
                    detail=f"Minimum hourly SpO2 dropped to {row.spo2_min}% (below 95% reference)",
                    z_score=None,
                )
            )

        if row.stress_avg is not None and stress_base and stress_base.std > 1.0:
            z_stress = round((row.stress_avg - stress_base.mean) / stress_base.std, 2)
            if z_stress >= 1.5:
                anomalies.append(
                    AnomalyItem(
                        date=row.date,
                        category="elevated_stress",
                        severity="info",
                        title="High Daily Stress Load",
                        detail=(
                            f"Avg stress {row.stress_avg:.0f} "
                            f"({z_stress:+.1f}σ above baseline {stress_base.mean:.0f})"
                        ),
                        z_score=z_stress,
                    )
                )

    return anomalies[:15]


def compute_weekday_vs_weekend(rows: Sequence[DailyMetricRow]) -> list[WeekdayWeekendRow]:
    specs = [
        ("sleep_total_min", "Sleep Duration", "min"),
        ("steps", "Daily Steps", "steps"),
        ("resting_hr", "Resting HR", "bpm"),
        ("overnight_hrv", "Overnight HRV", "ms"),
        ("stress_avg", "Average Stress", "pts"),
        ("energy_peak", "Energy Peak", "pts"),
    ]
    result: list[WeekdayWeekendRow] = []
    for metric, label, unit in specs:
        wd_vals: list[float] = []
        we_vals: list[float] = []
        for row in rows:
            val = _extract_metric(row, metric)
            if val is None:
                continue
            weekday = dt.date.fromisoformat(row.date).weekday()
            if weekday < 5:
                wd_vals.append(val)
            else:
                we_vals.append(val)
        wd_avg = round(sum(wd_vals) / len(wd_vals), 1) if wd_vals else None
        we_avg = round(sum(we_vals) / len(we_vals), 1) if we_vals else None
        delta = round(we_avg - wd_avg, 1) if wd_avg is not None and we_avg is not None else None
        result.append(
            WeekdayWeekendRow(
                metric=metric,
                label=label,
                unit=unit,
                weekday_avg=wd_avg,
                weekend_avg=we_avg,
                delta_abs=delta,
                weekday_days=len(wd_vals),
                weekend_days=len(we_vals),
            )
        )
    return result
