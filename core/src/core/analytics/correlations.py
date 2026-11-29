"""Cross-metric Pearson and Spearman correlation calculations with optional day lag."""

from __future__ import annotations

import datetime as dt
import math
from collections.abc import Sequence

from core.analytics.trends import compute_ols_slope
from core.queries.schemas import CorrelationPoint, CorrelationResponse, DailyMetricRow

ALLOWED_CORRELATION_METRICS = {
    "sleep_total_min",
    "sleep_deep_min",
    "sleep_efficiency_pct",
    "bedtime_hour",
    "steps",
    "calories",
    "resting_hr",
    "hr_avg",
    "overnight_hrv",
    "hrv_avg",
    "stress_avg",
    "energy_peak",
}


def _ranks(values: Sequence[float]) -> list[float]:
    indexed = sorted(enumerate(values), key=lambda pair: pair[1])
    ranks = [0.0] * len(values)
    i = 0
    while i < len(indexed):
        j = i
        while j + 1 < len(indexed) and indexed[j + 1][1] == indexed[i][1]:
            j += 1
        avg_rank = (i + j) / 2.0 + 1.0
        for k in range(i, j + 1):
            ranks[indexed[k][0]] = avg_rank
        i = j + 1
    return ranks


def pearson_r(xs: Sequence[float], ys: Sequence[float]) -> float | None:
    n = len(xs)
    if n < 3 or len(ys) != n:
        return None
    mx = sum(xs) / n
    my = sum(ys) / n
    sx = math.sqrt(sum((x - mx) ** 2 for x in xs))
    sy = math.sqrt(sum((y - my) ** 2 for y in ys))
    if sx <= 1e-12 or sy <= 1e-12:
        return None
    cov = sum((x - mx) * (y - my) for x, y in zip(xs, ys, strict=True))
    return round(max(-1.0, min(1.0, cov / (sx * sy))), 3)


def spearman_rho(xs: Sequence[float], ys: Sequence[float]) -> float | None:
    if len(xs) < 3 or len(ys) != len(xs):
        return None
    return pearson_r(_ranks(xs), _ranks(ys))


def correlation_strength(r: float | None, sample_size: int) -> str:
    if r is None or sample_size < 7:
        return "insufficient_data"
    ar = abs(r)
    if ar < 0.25:
        return "weak"
    if ar < 0.55:
        return "moderate"
    return "strong"


def compute_correlation(
    rows: Sequence[DailyMetricRow],
    range_preset: str,
    x_metric: str,
    y_metric: str,
    lag: int = 0,
) -> CorrelationResponse:
    by_date = {row.date: row for row in rows}
    points: list[CorrelationPoint] = []
    for row in rows:
        x_val = getattr(row, x_metric, None)
        if x_val is None:
            continue
        target_date = row.date
        if lag != 0:
            target_date = (dt.date.fromisoformat(row.date) + dt.timedelta(days=lag)).isoformat()
        target_row = by_date.get(target_date)
        if target_row is None:
            continue
        y_val = getattr(target_row, y_metric, None)
        if y_val is None:
            continue
        points.append(CorrelationPoint(date=row.date, x=float(x_val), y=float(y_val)))

    xs = [p.x for p in points]
    ys = [p.y for p in points]
    n = len(points)

    r_val = pearson_r(xs, ys) if n >= 7 else None
    rho_val = spearman_rho(xs, ys) if n >= 7 else None
    slope: float | None = None
    intercept: float | None = None
    if n >= 7:
        # Reuse OLS on (x, y)
        mx = sum(xs) / n
        my = sum(ys) / n
        denom = sum((x - mx) ** 2 for x in xs)
        if denom > 1e-12:
            slope = round(sum((x - mx) * (y - my) for x, y in zip(xs, ys, strict=True)) / denom, 4)
            intercept = round(my - slope * mx, 3)
        else:
            _ = compute_ols_slope  # keep reference clean

    return CorrelationResponse(
        range=range_preset,  # type: ignore[arg-type]
        x_metric=x_metric,
        y_metric=y_metric,
        lag=lag,
        sample_size=n,
        pearson_r=r_val,
        spearman_rho=rho_val,
        strength=correlation_strength(r_val, n),
        slope=slope,
        intercept=intercept,
        points=points,
    )
