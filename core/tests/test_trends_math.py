"""Unit tests for derived health metrics, trends, and correlations."""

from __future__ import annotations

from core.analytics.correlations import compute_correlation, pearson_r, spearman_rho
from core.analytics.metrics import (
    compute_hr_zones,
    compute_overnight_hrv,
    compute_resting_hr,
    compute_sleep_efficiency,
    compute_stress_zones,
    compute_wear_coverage,
)
from core.analytics.trends import (
    classify_trend,
    compute_baseline,
    compute_polarity,
    compute_sma,
    detect_anomalies,
)
from core.queries.schemas import DailyMetricRow


def test_resting_hr_uses_sleep_window_rolling_min() -> None:
    samples = [(1000 + i * 300, bpm) for i, bpm in enumerate([72, 68, 56, 55, 54, 55, 56, 54, 80])]
    rhr = compute_resting_hr(samples, sleep_window_utc=(1000, 1000 + 7 * 300))
    assert rhr == 55.0


def test_overnight_hrv_sleep_and_fallback() -> None:
    samples = [(2, 1000, 60), (4, 2000, 64), (24, 9000, 40)]
    assert compute_overnight_hrv(samples, sleep_window_utc=(900, 2500)) == 62.0
    assert compute_overnight_hrv(samples, sleep_window_utc=None) == 62.0


def test_sleep_efficiency_and_coverage_and_zones() -> None:
    assert compute_sleep_efficiency(480, 24) == 95.0
    assert compute_sleep_efficiency(0, 0) is None
    assert compute_wear_coverage(144, 288) == 50.0
    hr_z = compute_hr_zones([60, 100, 120, 145, 175], max_hr=190)
    assert hr_z.rest_pct == 20.0
    assert hr_z.peak_pct == 20.0
    st_z = compute_stress_zones([20, 40, 65, 85])
    assert st_z.relaxed_pct == 25.0
    assert st_z.high_pct == 25.0


def test_baseline_sma_polarity_and_trend_classification() -> None:
    assert compute_baseline([58.0, 60.0, 62.0], min_samples=5) is None
    base = compute_baseline([58.0, 59.0, 60.0, 61.0, 62.0], min_samples=5)
    assert base is not None
    assert base.mean == 60.0
    assert base.sample_days == 5

    sma = compute_sma([10.0, 20.0, None, 40.0], window=2)
    assert sma == [10.0, 15.0, 20.0, 40.0]

    # Lower resting HR is positive
    assert compute_polarity("resting_hr", -2.5) == "positive"
    assert compute_polarity("overnight_hrv", 5.0) == "positive"

    direction, slope = classify_trend("resting_hr", [(i, 65.0 - i * 0.5) for i in range(10)])
    assert direction == "improving"
    assert slope is not None and slope < 0


def test_anomaly_detection_flags_recovery_strain_and_spo2_dip() -> None:
    baselines = {
        "resting_hr": compute_baseline([58.0, 59.0, 60.0, 59.0, 60.0, 58.0, 59.0]),
        "overnight_hrv": compute_baseline([54.0, 55.0, 56.0, 55.0, 54.0, 56.0, 55.0]),
        "stress_avg": compute_baseline([32.0, 34.0, 33.0, 35.0, 34.0, 33.0, 32.0]),
    }
    row = DailyMetricRow(
        date="2026-11-28",
        wear_coverage_pct=98.0,
        is_complete=True,
        resting_hr=66.0,
        overnight_hrv=44.0,
        spo2_min=93,
    )
    anomalies = detect_anomalies([row], baselines)
    cats = {a.category for a in anomalies}
    assert "recovery_strain" in cats
    assert "spo2_dip" in cats


def test_pearson_spearman_and_lag_correlation() -> None:
    xs = [1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0]
    ys = [2.0, 4.0, 6.0, 8.0, 10.0, 12.0, 14.0, 16.0]
    assert pearson_r(xs, ys) == 1.0
    assert spearman_rho(xs, ys) == 1.0

    rows = [
        DailyMetricRow(
            date=f"2026-11-{i + 1:02d}",
            wear_coverage_pct=95.0,
            is_complete=True,
            sleep_total_min=400 + i * 10,
            energy_peak=70 + i * 2,
        )
        for i in range(10)
    ]
    res = compute_correlation(rows, "30d", "sleep_total_min", "energy_peak", lag=1)
    assert res.sample_size == 9
    assert res.pearson_r is not None and res.pearson_r > 0.99
    assert res.strength == "strong"
