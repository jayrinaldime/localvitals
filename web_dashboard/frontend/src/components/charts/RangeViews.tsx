import type { EChartsCoreOption } from "echarts";
import { useMemo, useState } from "react";
import type { RangeDashboardResponse } from "../../api/types";
import { formatDecimalHour, formatDuration, formatShortDate } from "../../utils/format";
import { EChartBox } from "./EChartBox";

type FocusMetric =
  | "resting_hr"
  | "overnight_hrv"
  | "sleep_total_min"
  | "steps"
  | "stress_avg"
  | "energy_peak";

const FOCUS_META: Record<FocusMetric, { label: string; color: string; unit: string }> = {
  resting_hr: { label: "Resting HR", color: "#fb7185", unit: "bpm" },
  overnight_hrv: { label: "Overnight HRV", color: "#34d399", unit: "ms" },
  sleep_total_min: { label: "Sleep Duration", color: "#3b82f6", unit: "min" },
  steps: { label: "Daily Steps", color: "#fbbf24", unit: "steps" },
  stress_avg: { label: "Avg Stress", color: "#60a5fa", unit: "pts" },
  energy_peak: { label: "Energy Peak", color: "#38bdf8", unit: "pts" },
};

const WEEKDAYS = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

interface RangeViewsProps {
  data: RangeDashboardResponse;
  stepGoal: number;
  onDrillDay: (isoDate: string) => void;
}

export function RangeViews({ data, stepGoal, onDrillDay }: RangeViewsProps) {
  const [focusMetric, setFocusMetric] = useState<FocusMetric>("resting_hr");
  const [heatmapMetric, setHeatmapMetric] = useState<"stress_avg" | "hr_avg" | "steps_avg">(
    "stress_avg",
  );
  const [yearGranularity, setYearGranularity] = useState<"week" | "month">("week");
  const [yearHeatMetric, setYearHeatMetric] = useState<"steps" | "sleep_total_min" | "energy_peak">(
    "steps",
  );

  const dates = useMemo(() => data.daily.map((d) => d.date), [data.daily]);
  const shortDates = useMemo(() => data.daily.map((d) => formatShortDate(d.date)), [data.daily]);

  // 7D Steps vs Goal
  const stepsBarOption = useMemo<EChartsCoreOption>(() => {
    return {
      animation: false,
      grid: { left: 48, right: 16, top: 20, bottom: 28 },
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      xAxis: {
        type: "category",
        data: shortDates,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      yAxis: {
        type: "value",
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      series: [
        {
          name: "Steps",
          type: "bar",
          data: data.daily.map((d) => ({
            value: d.steps ?? 0,
            itemStyle: {
              color: d.is_complete ? "#fbbf24" : "rgba(251,191,36,0.35)",
              borderRadius: [5, 5, 0, 0],
            },
          })),
          barMaxWidth: 28,
          markLine: {
            silent: true,
            symbol: "none",
            lineStyle: { color: "#fbbf24", type: "dashed", opacity: 0.6 },
            label: {
              formatter: `Goal ${stepGoal.toLocaleString()}`,
              color: "#fbbf24",
              fontSize: 10,
            },
            data: [{ yAxis: stepGoal }],
          },
        },
      ],
    };
  }, [data.daily, shortDates, stepGoal]);

  // 7D Sleep Stacked Bar
  const sleepStackOption = useMemo<EChartsCoreOption>(() => {
    return {
      animation: false,
      grid: { left: 44, right: 16, top: 26, bottom: 28 },
      legend: {
        top: 0,
        textStyle: { color: "#94a3b8", fontSize: 11 },
        itemWidth: 10,
        itemHeight: 10,
      },
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      xAxis: {
        type: "category",
        data: shortDates,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      yAxis: {
        type: "value",
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, formatter: "{value}h" },
      },
      series: [
        {
          name: "Deep",
          type: "bar",
          stack: "sleep",
          itemStyle: { color: "#3b82f6" },
          data: data.daily.map((d) =>
            d.sleep_source !== "note" && d.sleep_deep_min != null
              ? Number((d.sleep_deep_min / 60).toFixed(2))
              : null,
          ),
        },
        {
          name: "REM",
          type: "bar",
          stack: "sleep",
          itemStyle: { color: "#a855f7" },
          data: data.daily.map((d) =>
            d.sleep_source !== "note" && d.sleep_rem_min != null
              ? Number((d.sleep_rem_min / 60).toFixed(2))
              : null,
          ),
        },
        {
          name: "Light",
          type: "bar",
          stack: "sleep",
          itemStyle: { color: "#60a5fa" },
          data: data.daily.map((d) =>
            d.sleep_source !== "note" && d.sleep_light_min != null
              ? Number((d.sleep_light_min / 60).toFixed(2))
              : null,
          ),
        },
        {
          name: "Awake",
          type: "bar",
          stack: "sleep",
          itemStyle: { color: "#f97316", borderRadius: [4, 4, 0, 0] },
          data: data.daily.map((d) =>
            d.sleep_source !== "note" && d.sleep_awake_min != null
              ? Number((d.sleep_awake_min / 60).toFixed(2))
              : null,
          ),
        },
        {
          name: "Logged",
          type: "bar",
          stack: "sleep",
          itemStyle: { color: "#818cf8", borderRadius: [4, 4, 0, 0] },
          data: data.daily.map((d) =>
            d.sleep_source === "note" && d.sleep_total_min != null
              ? Number((d.sleep_total_min / 60).toFixed(2))
              : null,
          ),
        },
      ],
    };
  }, [data.daily, shortDates]);

  // 7D HR & HRV Recovery
  const hrHrvOption = useMemo<EChartsCoreOption>(() => {
    return {
      animation: false,
      grid: { left: 44, right: 44, top: 26, bottom: 28 },
      legend: { top: 0, textStyle: { color: "#94a3b8", fontSize: 11 } },
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      xAxis: {
        type: "category",
        data: shortDates,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      yAxis: [
        {
          type: "value",
          scale: true,
          splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
          axisLabel: { color: "#fb7185", fontSize: 11 },
        },
        {
          type: "value",
          scale: true,
          splitLine: { show: false },
          axisLabel: { color: "#34d399", fontSize: 11, formatter: "{value}ms" },
        },
      ],
      series: [
        {
          name: "Resting HR",
          type: "line",
          data: data.daily.map((d) => d.resting_hr),
          lineStyle: { color: "#fb7185", width: 2.5 },
          itemStyle: { color: "#fb7185" },
          symbolSize: 7,
        },
        {
          name: "Overnight HRV",
          type: "line",
          yAxisIndex: 1,
          data: data.daily.map((d) => d.overnight_hrv),
          lineStyle: { color: "#34d399", width: 2.5 },
          itemStyle: { color: "#34d399" },
          symbolSize: 7,
        },
      ],
    };
  }, [data.daily, shortDates]);

  // 7D Stress 100% Stack
  const stressStackOption = useMemo<EChartsCoreOption>(() => {
    return {
      animation: false,
      grid: { left: 44, right: 16, top: 26, bottom: 28 },
      legend: {
        top: 0,
        textStyle: { color: "#94a3b8", fontSize: 11 },
        itemWidth: 10,
        itemHeight: 10,
      },
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      xAxis: {
        type: "category",
        data: shortDates,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      yAxis: {
        type: "value",
        max: 100,
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, formatter: "{value}%" },
      },
      series: [
        {
          name: "Relaxed",
          type: "bar",
          stack: "s",
          itemStyle: { color: "#2dd4bf" },
          data: data.daily.map((d) => d.stress_relaxed_pct),
        },
        {
          name: "Normal",
          type: "bar",
          stack: "s",
          itemStyle: { color: "#60a5fa" },
          data: data.daily.map((d) => d.stress_normal_pct),
        },
        {
          name: "Medium",
          type: "bar",
          stack: "s",
          itemStyle: { color: "#fbbf24" },
          data: data.daily.map((d) => d.stress_medium_pct),
        },
        {
          name: "High",
          type: "bar",
          stack: "s",
          itemStyle: { color: "#f43f5e", borderRadius: [4, 4, 0, 0] },
          data: data.daily.map((d) => d.stress_high_pct),
        },
      ],
    };
  }, [data.daily, shortDates]);

  // 30D Focus Baseline + SMA-7 Hero Chart
  const monthHeroOption = useMemo<EChartsCoreOption>(() => {
    const meta = FOCUS_META[focusMetric];
    const base = data.baselines[focusMetric];
    const sma = data.sma7[focusMetric] ?? [];
    const rawPts = data.daily.map((d) => ({
      value: d[focusMetric],
      symbol: d.is_complete ? "circle" : "emptyCircle",
      symbolSize: d.is_complete ? 6 : 5,
    }));

    return {
      animation: false,
      grid: { left: 52, right: 20, top: 24, bottom: 28 },
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      xAxis: {
        type: "category",
        data: shortDates,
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
          name: `${meta.label} (Daily)`,
          type: "scatter",
          data: rawPts,
          itemStyle: { color: meta.color, opacity: 0.7 },
          markArea: base
            ? {
                silent: true,
                itemStyle: { color: "rgba(148,163,184,0.10)" },
                data: [[{ yAxis: base.low }, { yAxis: base.high }]],
              }
            : undefined,
        },
        {
          name: "7-Day Avg (SMA-7)",
          type: "line",
          data: sma,
          smooth: 0.3,
          showSymbol: false,
          lineStyle: { color: meta.color, width: 2.5 },
        },
      ],
    };
  }, [data.baselines, data.daily, data.sma7, focusMetric, shortDates]);

  // 30D Time-of-Day 24h x 7d Heatmap
  const todHeatmapOption = useMemo<EChartsCoreOption>(() => {
    const pts: Array<[number, number, number]> = [];
    for (const c of data.time_of_day_heatmap) {
      const val = c[heatmapMetric];
      if (val !== null) pts.push([c.hour, c.weekday, val]);
    }
    const vals = pts.map((p) => p[2]);
    const minV = vals.length ? Math.min(...vals) : 0;
    const maxV = vals.length ? Math.max(...vals) : 100;
    return {
      animation: false,
      grid: { left: 42, right: 16, top: 12, bottom: 28 },
      tooltip: {
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        formatter: (p: { value?: [number, number, number] }) => {
          if (!p.value) return "";
          const [h, wd, v] = p.value;
          return `${WEEKDAYS[wd] ?? ""} ${String(h).padStart(2, "0")}:00<br/>Avg: <b>${v}</b>`;
        },
      },
      xAxis: {
        type: "category",
        data: Array.from({ length: 24 }, (_, h) => `${String(h).padStart(2, "0")}h`),
        axisLabel: { color: "#94a3b8", fontSize: 10, interval: 3 },
      },
      yAxis: {
        type: "category",
        data: WEEKDAYS,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      visualMap: {
        show: false,
        min: minV,
        max: maxV === minV ? minV + 1 : maxV,
        inRange: { color: ["#1e293b", "#0ea5e9", "#fbbf24", "#f43f5e"] },
      },
      series: [{ type: "heatmap", data: pts }],
    };
  }, [data.time_of_day_heatmap, heatmapMetric]);

  // 1Y Contribution Heatmap
  const yearHeatmapOption = useMemo<EChartsCoreOption>(() => {
    const calData: Array<[string, number]> = [];
    for (const d of data.daily) {
      const val = d[yearHeatMetric];
      if (val !== null) calData.push([d.date, val]);
    }
    const vals = calData.map((c) => c[1]);
    const minV = vals.length ? Math.min(...vals) : 0;
    const maxV = vals.length ? Math.max(...vals) : 10000;
    return {
      animation: false,
      tooltip: {
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        formatter: (p: { value?: [string, number] }) => {
          if (!p.value) return "";
          const [iso, v] = p.value;
          const formatted =
            yearHeatMetric === "sleep_total_min" ? formatDuration(v) : v.toLocaleString();
          return `${iso}: <b>${formatted}</b>`;
        },
      },
      visualMap: {
        show: false,
        min: minV,
        max: maxV === minV ? minV + 1 : maxV,
        inRange: { color: ["#162032", "#0369a1", "#38bdf8", "#34d399"] },
      },
      calendar: {
        top: 24,
        left: 34,
        right: 14,
        cellSize: ["auto", 14],
        range: [data.start_date, data.end_date],
        itemStyle: {
          color: "rgba(255,255,255,0.03)",
          borderColor: "#090c12",
          borderWidth: 2,
        },
        splitLine: { show: false },
        dayLabel: { color: "#64748b", fontSize: 10 },
        monthLabel: { color: "#94a3b8", fontSize: 10 },
        yearLabel: { show: false },
      },
      series: [{ type: "heatmap", coordinateSystem: "calendar", data: calData }],
    };
  }, [data.daily, data.end_date, data.start_date, yearHeatMetric]);

  // 1Y Weekly/Monthly Trajectory
  const yearTrajectoryOption = useMemo<EChartsCoreOption>(() => {
    const rows = yearGranularity === "week" ? data.weekly_rollups : data.monthly_rollups;
    const labels = rows.map((r) => r.label);
    return {
      animation: false,
      grid: { left: 48, right: 48, top: 26, bottom: 28 },
      legend: { top: 0, textStyle: { color: "#94a3b8", fontSize: 11 } },
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      xAxis: {
        type: "category",
        data: labels,
        axisLabel: { color: "#94a3b8", fontSize: 10 },
      },
      yAxis: [
        {
          type: "value",
          scale: true,
          splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
          axisLabel: { color: "#fb7185", fontSize: 11 },
        },
        {
          type: "value",
          scale: true,
          splitLine: { show: false },
          axisLabel: { color: "#34d399", fontSize: 11, formatter: "{value}ms" },
        },
      ],
      series: [
        {
          name: "Resting HR (avg)",
          type: "line",
          smooth: 0.3,
          data: rows.map((r) => r.resting_hr_avg),
          lineStyle: { color: "#fb7185", width: 2 },
          itemStyle: { color: "#fb7185" },
        },
        {
          name: "Overnight HRV (avg)",
          type: "line",
          yAxisIndex: 1,
          smooth: 0.3,
          data: rows.map((r) => r.overnight_hrv_avg),
          lineStyle: { color: "#34d399", width: 2 },
          itemStyle: { color: "#34d399" },
        },
      ],
    };
  }, [data.monthly_rollups, data.weekly_rollups, yearGranularity]);

  if (data.range === "7d") {
    return (
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div className="viz-card p-5">
          <div className="flex items-center justify-between mb-2">
            <h2 className="text-sm font-semibold">Daily Steps vs. Goal</h2>
            <span className="text-xs text-slate-400">Click any bar to inspect day</span>
          </div>
          <EChartBox
            option={stepsBarOption}
            height={230}
            onPointClick={(p) => {
              if (p.dataIndex !== undefined && dates[p.dataIndex]) {
                onDrillDay(dates[p.dataIndex] as string);
              }
            }}
          />
        </div>

        <div className="viz-card p-5">
          <div className="flex items-center justify-between mb-2">
            <h2 className="text-sm font-semibold">Sleep Stages &amp; Schedule</h2>
            <span className="text-xs text-slate-400">Bedtime / Wake consistency</span>
          </div>
          <EChartBox option={sleepStackOption} height={175} />
          <div className="mt-3 grid grid-cols-7 gap-1 text-center text-[11px] tabular-nums">
            {data.daily.map((d) => (
              <button
                key={d.date}
                type="button"
                onClick={() => onDrillDay(d.date)}
                title={
                  d.sleep_source === "note"
                    ? `Logged sleep (${formatDuration(d.sleep_total_min)})${
                        d.watch_sleep_total_min != null
                          ? ` · Watch: ${formatDuration(d.watch_sleep_total_min)}`
                          : ""
                      }`
                    : undefined
                }
                className={`viz-pill rounded py-1 hover:border-sky-500/40 cursor-pointer ${
                  d.sleep_source === "note" ? "border-indigo-400/40" : ""
                }`}
              >
                <div className="text-slate-400">{formatShortDate(d.date).split(" ")[1]}</div>
                <div className={d.sleep_source === "note" ? "text-indigo-300" : "text-blue-300"}>
                  {formatDecimalHour(d.bedtime_hour)}
                </div>
                <div className="text-slate-300">{formatDecimalHour(d.waketime_hour)}</div>
              </button>
            ))}
          </div>
        </div>

        <div className="viz-card p-5">
          <h2 className="text-sm font-semibold mb-2">Resting HR &amp; Overnight HRV</h2>
          <EChartBox option={hrHrvOption} height={230} />
        </div>

        <div className="viz-card p-5">
          <h2 className="text-sm font-semibold mb-2">Daily Stress Zone Distribution</h2>
          <EChartBox option={stressStackOption} height={230} />
        </div>
      </div>
    );
  }

  if (data.range === "30d" || data.range === "90d") {
    const activeBase = data.baselines[focusMetric];
    const rangeLabel = data.range === "90d" ? "90-Day" : "30-Day";
    return (
      <div className="space-y-4">
        <div className="viz-card p-5">
          <div className="flex items-center justify-between flex-wrap gap-2 mb-3">
            <div>
              <h2 className="text-sm font-semibold">
                {rangeLabel} Personal Baseline &amp; Rolling Trend
              </h2>
              <p className="text-xs text-slate-400">
                {activeBase
                  ? `Baseline μ=${activeBase.mean} ± ${activeBase.std} (${activeBase.sample_days} complete days)`
                  : "Collect at least 5 complete days to unlock the shaded personal baseline band."}
              </p>
            </div>
            <div className="flex flex-wrap gap-1">
              {(Object.keys(FOCUS_META) as FocusMetric[]).map((m) => (
                <button
                  key={m}
                  type="button"
                  onClick={() => setFocusMetric(m)}
                  className={`px-2.5 py-1 rounded-lg text-xs font-medium cursor-pointer ${
                    focusMetric === m
                      ? "bg-sky-500/20 text-sky-300 border border-sky-500/30"
                      : "text-slate-400 hover:text-slate-200"
                  }`}
                >
                  {FOCUS_META[m].label}
                </button>
              ))}
            </div>
          </div>
          <EChartBox
            option={monthHeroOption}
            height={270}
            onPointClick={(p) => {
              if (p.dataIndex !== undefined && dates[p.dataIndex]) {
                onDrillDay(dates[p.dataIndex] as string);
              }
            }}
          />
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
          <div className="viz-card p-5">
            <h2 className="text-sm font-semibold mb-3">{rangeLabel} Activity &amp; Wear Grid</h2>
            <div className="grid grid-cols-7 gap-1.5">
              {data.daily.map((d) => {
                const intensity = d.steps ? Math.min(1, d.steps / Math.max(1, stepGoal)) : 0;
                return (
                  <button
                    key={d.date}
                    type="button"
                    onClick={() => onDrillDay(d.date)}
                    title={`${d.date}: ${d.steps?.toLocaleString() ?? "No"} steps · ${d.wear_coverage_pct}% worn`}
                    className="rounded-lg p-2 text-left border border-white/5 hover:border-sky-400/50 transition-colors cursor-pointer"
                    style={{
                      backgroundColor:
                        intensity > 0
                          ? `rgba(251, 191, 36, ${0.12 + intensity * 0.45})`
                          : "rgba(255,255,255,0.02)",
                    }}
                  >
                    <div className="text-[10px] text-slate-400 tabular-nums">{d.date.slice(8)}</div>
                    <div className="text-xs font-semibold tabular-nums mt-0.5">
                      {d.steps != null ? `${(d.steps / 1000).toFixed(1)}k` : "—"}
                    </div>
                  </button>
                );
              })}
            </div>
          </div>

          <div className="viz-card p-5">
            <div className="flex items-center justify-between mb-2">
              <h2 className="text-sm font-semibold">Time-of-Day Rhythm (24h × Mon–Sun)</h2>
              <div className="flex gap-1">
                {(
                  [
                    ["stress_avg", "Stress"],
                    ["hr_avg", "HR"],
                    ["steps_avg", "Steps"],
                  ] as const
                ).map(([k, label]) => (
                  <button
                    key={k}
                    type="button"
                    onClick={() => setHeatmapMetric(k)}
                    className={`px-2 py-0.5 rounded text-[11px] font-medium cursor-pointer ${
                      heatmapMetric === k ? "bg-sky-500/20 text-sky-300" : "text-slate-400"
                    }`}
                  >
                    {label}
                  </button>
                ))}
              </div>
            </div>
            <EChartBox option={todHeatmapOption} height={240} />
          </div>
        </div>
      </div>
    );
  }

  // Year (1Y)
  return (
    <div className="space-y-4">
      <div className="viz-card p-5">
        <div className="flex items-center justify-between flex-wrap gap-2 mb-2">
          <h2 className="text-sm font-semibold">365-Day Contribution Heatmap</h2>
          <div className="flex gap-1">
            {(
              [
                ["steps", "Steps"],
                ["sleep_total_min", "Sleep"],
                ["energy_peak", "Energy"],
              ] as const
            ).map(([k, label]) => (
              <button
                key={k}
                type="button"
                onClick={() => setYearHeatMetric(k)}
                className={`px-2.5 py-1 rounded-lg text-xs font-medium cursor-pointer ${
                  yearHeatMetric === k ? "bg-sky-500/20 text-sky-300" : "text-slate-400"
                }`}
              >
                {label}
              </button>
            ))}
          </div>
        </div>
        <EChartBox
          option={yearHeatmapOption}
          height={155}
          onPointClick={(p) => {
            if (Array.isArray(p.value) && typeof p.value[0] === "string") {
              onDrillDay(p.value[0]);
            }
          }}
        />
      </div>

      <div className="viz-card p-5">
        <div className="flex items-center justify-between mb-2">
          <h2 className="text-sm font-semibold">Long-Term Recovery Trajectory (RHR &amp; HRV)</h2>
          <div className="flex gap-1">
            {(["week", "month"] as const).map((g) => (
              <button
                key={g}
                type="button"
                onClick={() => setYearGranularity(g)}
                className={`px-2.5 py-1 rounded-lg text-xs font-medium capitalize cursor-pointer ${
                  yearGranularity === g ? "bg-sky-500/20 text-sky-300" : "text-slate-400"
                }`}
              >
                {g}ly
              </button>
            ))}
          </div>
        </div>
        <EChartBox option={yearTrajectoryOption} height={250} />
      </div>

      <div className="viz-card p-5 overflow-x-auto">
        <h2 className="text-sm font-semibold mb-3">Monthly Summary</h2>
        <table className="w-full text-xs text-left tabular-nums">
          <thead className="text-slate-400 border-b border-white/10">
            <tr>
              <th className="py-2 pr-4">Month</th>
              <th className="py-2 pr-4">Wear Days</th>
              <th className="py-2 pr-4">Avg Steps</th>
              <th className="py-2 pr-4">Avg Sleep</th>
              <th className="py-2 pr-4">RHR</th>
              <th className="py-2 pr-4">HRV</th>
              <th className="py-2 pr-4">Stress</th>
              <th className="py-2">Min SpO2</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-white/5">
            {data.monthly_rollups.map((m) => (
              <tr key={m.period_key} className="hover:bg-white/[0.02]">
                <td className="py-2.5 pr-4 font-medium">{m.label}</td>
                <td className="py-2.5 pr-4 text-slate-400">{m.wear_days}</td>
                <td className="py-2.5 pr-4">
                  {m.steps_avg != null ? Math.round(m.steps_avg).toLocaleString() : "—"}
                </td>
                <td className="py-2.5 pr-4">{formatDuration(m.sleep_avg_min)}</td>
                <td className="py-2.5 pr-4 text-rose-300">
                  {m.resting_hr_avg != null ? `${m.resting_hr_avg} bpm` : "—"}
                </td>
                <td className="py-2.5 pr-4 text-emerald-300">
                  {m.overnight_hrv_avg != null ? `${m.overnight_hrv_avg} ms` : "—"}
                </td>
                <td className="py-2.5 pr-4">{m.stress_avg ?? "—"}</td>
                <td className="py-2.5">{m.spo2_min != null ? `${m.spo2_min}%` : "—"}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
