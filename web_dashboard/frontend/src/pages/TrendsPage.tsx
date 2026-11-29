import type { EChartsCoreOption } from "echarts";
import { AlertCircle, ArrowDownRight, ArrowRight, ArrowUpRight, CheckCircle2 } from "lucide-react";
import { useMemo, useState } from "react";
import { useCorrelations, useMeta, useTrends } from "../api/client";
import type { TrendDirection, TrendRangePreset } from "../api/types";
import { EChartBox } from "../components/charts/EChartBox";
import { usePreferences } from "../state/preferences";
import { formatDuration } from "../utils/format";

const CORR_PRESETS = [
  { label: "Sleep → Next-Day Energy", x: "sleep_total_min", y: "energy_peak", lag: 1 },
  { label: "HRV → Stress", x: "overnight_hrv", y: "stress_avg", lag: 0 },
  { label: "Steps → Deep Sleep", x: "steps", y: "sleep_deep_min", lag: 0 },
  { label: "Sleep → Daily Steps", x: "sleep_total_min", y: "steps", lag: 0 },
];

function directionBadge(dir: TrendDirection) {
  if (dir === "improving") {
    return (
      <span className="inline-flex items-center gap-1 text-[11px] font-semibold px-2 py-0.5 rounded bg-emerald-500/15 text-emerald-400 border border-emerald-500/25">
        <ArrowUpRight className="w-3 h-3" /> Improving
      </span>
    );
  }
  if (dir === "declining") {
    return (
      <span className="inline-flex items-center gap-1 text-[11px] font-semibold px-2 py-0.5 rounded bg-rose-500/15 text-rose-400 border border-rose-500/25">
        <ArrowDownRight className="w-3 h-3" /> Declining
      </span>
    );
  }
  if (dir === "stable") {
    return (
      <span className="inline-flex items-center gap-1 text-[11px] font-semibold px-2 py-0.5 rounded bg-slate-500/15 text-slate-300 border border-slate-500/25">
        <ArrowRight className="w-3 h-3" /> Stable
      </span>
    );
  }
  return (
    <span className="text-[11px] px-2 py-0.5 rounded bg-white/5 text-slate-400">Need 5+ days</span>
  );
}

export function TrendsPage() {
  const { data: meta } = useMeta();
  const { prefs, updatePrefs } = usePreferences();
  const [range, setRange] = useState<TrendRangePreset>("30d");
  const [presetIdx, setPresetIdx] = useState(0);

  const preset = CORR_PRESETS[presetIdx] ?? CORR_PRESETS[0];
  const anchor = meta?.latest_date ?? undefined;
  const trendsQuery = useTrends(range, anchor, prefs.includeIncomplete);
  const corrRange = range === "7d" ? "30d" : range;
  const corrQuery = useCorrelations(
    corrRange,
    anchor,
    preset?.x ?? "sleep_total_min",
    preset?.y ?? "energy_peak",
    preset?.lag ?? 1,
    prefs.includeIncomplete,
  );

  const scatterOption = useMemo<EChartsCoreOption>(() => {
    const c = corrQuery.data;
    if (!c || !c.points.length) return {};
    const pts = c.points.map((p) => [p.x, p.y, p.date]);
    const xs = c.points.map((p) => p.x);
    const minX = Math.min(...xs);
    const maxX = Math.max(...xs);
    const regLine =
      c.slope !== null && c.intercept !== null
        ? [
            [minX, c.slope * minX + c.intercept],
            [maxX, c.slope * maxX + c.intercept],
          ]
        : [];
    return {
      animation: false,
      grid: { left: 52, right: 20, top: 20, bottom: 32 },
      tooltip: {
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        formatter: (p: { value?: [number, number, string] }) => {
          if (!p.value) return "";
          return `${p.value[2] ?? ""}<br/>X: <b>${p.value[0]}</b> · Y: <b>${p.value[1]}</b>`;
        },
      },
      xAxis: {
        type: "value",
        scale: true,
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      yAxis: {
        type: "value",
        scale: true,
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      series: [
        {
          type: "scatter",
          data: pts,
          symbolSize: 8,
          itemStyle: { color: "#38bdf8", opacity: 0.85 },
        },
        ...(regLine.length
          ? [
              {
                type: "line",
                data: regLine,
                showSymbol: false,
                lineStyle: { color: "#fbbf24", width: 2, type: "dashed" },
              },
            ]
          : []),
      ],
    };
  }, [corrQuery.data]);

  const t = trendsQuery.data;

  return (
    <div className="space-y-5">
      {/* Header controls */}
      <div className="flex items-center justify-between flex-wrap gap-3">
        <div>
          <h1 className="text-lg font-semibold tracking-tight">Trends &amp; Recovery Insights</h1>
          <p className="text-xs text-slate-400">
            Period-over-period deltas, personal Z-score anomalies, and cross-metric correlations
          </p>
        </div>

        <div className="flex items-center gap-3">
          <div className="flex p-0.5 rounded-lg viz-pill">
            {(["7d", "30d", "90d", "1y"] as const).map((r) => (
              <button
                key={r}
                type="button"
                onClick={() => setRange(r)}
                className={`px-2.5 py-1 rounded-md text-xs font-semibold uppercase cursor-pointer ${
                  range === r ? "bg-sky-500/20 text-sky-300" : "text-slate-400"
                }`}
              >
                {r}
              </button>
            ))}
          </div>

          <label className="flex items-center gap-1.5 text-xs text-slate-300 cursor-pointer">
            <input
              type="checkbox"
              checked={prefs.includeIncomplete}
              onChange={(e) => updatePrefs({ includeIncomplete: e.target.checked })}
              className="accent-sky-400"
            />
            Include partial days
          </label>
        </div>
      </div>

      {/* Period Scorecard */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3.5">
        {(t?.scorecards ?? []).map((sc) => (
          <div key={sc.metric} className="viz-card p-4 space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-xs font-semibold text-slate-400">{sc.title}</span>
              {directionBadge(sc.direction)}
            </div>
            <div className="flex items-baseline gap-2">
              <span className="text-2xl font-bold tabular-nums">
                {sc.current_avg === null
                  ? "—"
                  : sc.metric === "sleep_total_min"
                    ? formatDuration(sc.current_avg)
                    : sc.metric === "steps"
                      ? Math.round(sc.current_avg).toLocaleString()
                      : sc.current_avg}
              </span>
              {sc.metric !== "sleep_total_min" && (
                <span className="text-xs text-slate-400">{sc.unit}</span>
              )}
            </div>
            <div className="flex items-center justify-between text-xs text-slate-400 tabular-nums">
              <span>
                {sc.delta_abs !== null
                  ? `${sc.delta_abs > 0 ? "+" : ""}${sc.delta_abs} (${sc.delta_pct ?? 0}%) vs prior`
                  : "No prior period yet"}
              </span>
              <span>n={sc.sample_days}d</span>
            </div>
          </div>
        ))}
      </div>

      {/* Anomaly Watchlist + Weekday vs Weekend */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div className="viz-card p-5 space-y-3">
          <h2 className="text-sm font-semibold">Anomaly &amp; Recovery Watchlist</h2>
          {t && t.anomalies.length > 0 ? (
            <div className="space-y-2">
              {t.anomalies.map((a) => (
                <div
                  key={`${a.date}-${a.category}`}
                  className={`rounded-lg px-3 py-2.5 border text-xs ${
                    a.severity === "high"
                      ? "bg-rose-500/10 border-rose-500/25 text-rose-200"
                      : a.severity === "warning"
                        ? "bg-amber-500/10 border-amber-500/25 text-amber-200"
                        : "bg-sky-500/10 border-sky-500/25 text-sky-200"
                  }`}
                >
                  <div className="flex items-center justify-between font-semibold">
                    <span className="flex items-center gap-1.5">
                      <AlertCircle className="w-3.5 h-3.5" />
                      {a.title}
                    </span>
                    <span className="tabular-nums opacity-80">{a.date}</span>
                  </div>
                  <p className="mt-1 opacity-85">{a.detail}</p>
                </div>
              ))}
            </div>
          ) : (
            <div className="flex items-center gap-2 text-xs text-emerald-400 bg-emerald-500/10 border border-emerald-500/20 rounded-lg px-3 py-3">
              <CheckCircle2 className="w-4 h-4 shrink-0" />
              No abnormal deviations detected in this window (or baseline still collecting).
            </div>
          )}
        </div>

        <div className="viz-card p-5 overflow-x-auto">
          <h2 className="text-sm font-semibold mb-3">Weekday vs. Weekend Split</h2>
          <table className="w-full text-xs text-left tabular-nums">
            <thead className="text-slate-400 border-b border-white/10">
              <tr>
                <th className="py-2 pr-3">Metric</th>
                <th className="py-2 pr-3">Mon–Fri</th>
                <th className="py-2 pr-3">Sat–Sun</th>
                <th className="py-2">Weekend Δ</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-white/5">
              {(t?.weekday_vs_weekend ?? []).map((row) => (
                <tr key={row.metric}>
                  <td className="py-2.5 pr-3 font-medium">{row.label}</td>
                  <td className="py-2.5 pr-3 text-slate-300">
                    {row.weekday_avg === null
                      ? "—"
                      : row.metric === "sleep_total_min"
                        ? formatDuration(row.weekday_avg)
                        : row.weekday_avg.toLocaleString()}
                  </td>
                  <td className="py-2.5 pr-3 text-slate-300">
                    {row.weekend_avg === null
                      ? "—"
                      : row.metric === "sleep_total_min"
                        ? formatDuration(row.weekend_avg)
                        : row.weekend_avg.toLocaleString()}
                  </td>
                  <td className="py-2.5 text-slate-400">
                    {row.delta_abs !== null
                      ? `${row.delta_abs > 0 ? "+" : ""}${row.delta_abs}`
                      : "—"}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {/* Cross-Metric Correlation Explorer */}
      <div className="viz-card p-5 space-y-4">
        <div className="flex items-center justify-between flex-wrap gap-2">
          <h2 className="text-sm font-semibold">Cross-Metric Correlation Explorer</h2>
          <div className="flex flex-wrap gap-1.5">
            {CORR_PRESETS.map((p, idx) => (
              <button
                key={p.label}
                type="button"
                onClick={() => setPresetIdx(idx)}
                className={`px-2.5 py-1 rounded-lg text-xs font-medium cursor-pointer ${
                  presetIdx === idx
                    ? "bg-sky-500/20 text-sky-300 border border-sky-500/30"
                    : "viz-pill text-slate-400 hover:text-slate-200"
                }`}
              >
                {p.label}
              </button>
            ))}
          </div>
        </div>

        {corrQuery.data && corrQuery.data.sample_size >= 7 ? (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-center">
            <div className="lg:col-span-8">
              <EChartBox option={scatterOption} height={240} />
            </div>
            <div className="lg:col-span-4 space-y-2 text-xs tabular-nums">
              <div className="viz-pill rounded-lg p-3 space-y-1.5">
                <div className="flex justify-between">
                  <span className="text-slate-400">Pearson r</span>
                  <span className="font-semibold text-sky-300">
                    {corrQuery.data.pearson_r ?? "—"}
                  </span>
                </div>
                <div className="flex justify-between">
                  <span className="text-slate-400">Spearman ρ</span>
                  <span className="font-semibold">{corrQuery.data.spearman_rho ?? "—"}</span>
                </div>
                <div className="flex justify-between">
                  <span className="text-slate-400">Strength</span>
                  <span className="capitalize font-semibold">{corrQuery.data.strength}</span>
                </div>
                <div className="flex justify-between">
                  <span className="text-slate-400">Sample Size</span>
                  <span>n = {corrQuery.data.sample_size} complete days</span>
                </div>
              </div>
              <p className="text-[11px] text-slate-500">
                Statistical correlation does not imply causation.
              </p>
            </div>
          </div>
        ) : (
          <div className="text-xs text-slate-400 bg-white/[0.02] border border-white/5 rounded-lg p-4">
            Collect at least <strong>7 complete days</strong> of overlapping data to unlock
            correlation analysis (currently {corrQuery.data?.sample_size ?? 0} paired days).
          </div>
        )}
      </div>
    </div>
  );
}
