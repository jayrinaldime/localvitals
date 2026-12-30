import type { EChartsCoreOption } from "echarts";
import { Utensils } from "lucide-react";
import { useMemo, useState } from "react";
import { useDailyNote, useDietDay } from "../../api/client";
import type { TodayDashboardResponse } from "../../api/types";
import { usePreferences } from "../../state/preferences";
import { buildTimelineMealPins, formatMealPinTooltipHtml } from "../../utils/dietCharts";
import { formatDuration } from "../../utils/format";
import {
  buildLoggedSleepBands,
  buildSleep5mTimeline,
  buildSleepSwimlaneRuns,
} from "../../utils/sleepTimeline";
import { buildTimelineWorkoutOverlays, formatDurationSec } from "../../utils/workoutCharts";
import { EChartBox } from "./EChartBox";

const GROUP_ID = "intraday-sync";

function buildTimeSlots(stepMin: number): string[] {
  const count = Math.floor(1440 / stepMin);
  return Array.from({ length: count }, (_, i) => {
    const mins = i * stepMin;
    const h = Math.floor(mins / 60);
    const m = mins % 60;
    return `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}`;
  });
}

const SLOTS_5M = buildTimeSlots(5);

function formatAlertTimeLabel(tsUtc: number): string {
  const dt = new Date(tsUtc * 1000);
  const hh = String(dt.getHours()).padStart(2, "0");
  const mm = String(dt.getMinutes()).padStart(2, "0");
  return `${hh}:${mm}`;
}

function formatBucketRange(bucketIndex: number, stepMin: number): string {
  const startMin = bucketIndex * stepMin;
  const endMin = Math.min(1440, startMin + stepMin);
  const fmt = (m: number) => {
    const h = Math.floor(m / 60);
    const rem = m % 60;
    return `${String(h).padStart(2, "0")}:${String(rem).padStart(2, "0")}`;
  };
  return `${fmt(startMin)}–${fmt(endMin)}`;
}

const STRESS_COLORS: Record<string, string> = {
  relaxed: "#2dd4bf",
  normal: "#60a5fa",
  medium: "#fbbf24",
  high: "#f43f5e",
};

const BASE_GRID = { left: 48, right: 18, top: 18, bottom: 26 };

const SLEEP_LANE_LABELS: Record<number, string> = {
  1: "Deep",
  2: "Light",
  3: "REM",
  4: "Awake",
};
const SLEEP_LANE_VALUES = [1, 2, 3, 4];
const EMPTY_5M_ANCHOR = Array(288).fill(2.5);

export function IntradayStack({ data }: { data: TodayDashboardResponse }) {
  const [activityMetric, setActivityMetric] = useState<"steps" | "calories" | "distance_m">(
    "steps",
  );
  const { prefs, updatePrefs } = usePreferences();
  const { data: dailyNote } = useDailyNote(data.date);
  const { data: dietDay } = useDietDay(data.date);

  const mealPins = useMemo(
    () => buildTimelineMealPins(dietDay?.meal_markers ?? []),
    [dietDay?.meal_markers],
  );
  const mealPinBySlot = useMemo(() => {
    const map = new Map<number, (typeof mealPins)[number]>();
    for (const pin of mealPins) map.set(pin.slotIndex, pin);
    return map;
  }, [mealPins]);

  const sleepSlots = useMemo(
    () => buildSleep5mTimeline(data.date, data.sleep_sessions),
    [data.date, data.sleep_sessions],
  );
  const sleepRuns = useMemo(() => buildSleepSwimlaneRuns(sleepSlots), [sleepSlots]);
  const loggedSleepBands = useMemo(() => buildLoggedSleepBands(dailyNote), [dailyNote]);
  const workoutOverlays = useMemo(
    () => buildTimelineWorkoutOverlays(data.workouts ?? []),
    [data.workouts],
  );

  const sleepOption = useMemo<EChartsCoreOption>(() => {
    const hrMap = new Map<number, number>();
    for (const p of data.heart_rate) hrMap.set(p.slot_index, p.bpm);
    const energyMap = new Map<number, number>();
    for (const p of data.energy) energyMap.set(p.slot_index, p.score);
    const stressMap = new Map<number, { stress_value: number; zone: string }>();
    for (const s of data.stress)
      stressMap.set(s.slot_index, { stress_value: s.stress_value, zone: s.zone });
    const hrvMap = new Map<number, number>();
    for (const h of data.hrv) hrvMap.set(h.slot_index, h.hrv_ms);
    const spo2Map = new Map<number, { min_spo2: number; max_spo2: number }>();
    for (const o of data.spo2)
      spo2Map.set(o.hour_index, { min_spo2: o.min_spo2, max_spo2: o.max_spo2 });

    const runColors = sleepRuns.map((r) => r.color);
    const runTuples = sleepRuns.map((r, i) => [r.startSlot, r.endSlot, r.yIndex + 1, i]);

    const markAreaData = loggedSleepBands.map((band) => [
      {
        name: band.isNap ? "Logged Nap" : "Logged Sleep",
        xAxis: SLOTS_5M[band.startSlot],
        itemStyle: {
          color: band.isNap ? "rgba(45, 212, 191, 0.10)" : "rgba(129, 140, 248, 0.12)",
          borderColor: band.isNap ? "rgba(45, 212, 191, 0.45)" : "rgba(129, 140, 248, 0.5)",
          borderWidth: 1,
          borderType: "dashed" as const,
        },
        label: {
          show: true,
          position: "insideTop",
          color: band.isNap ? "#5eead4" : "#818cf8",
          fontSize: 10,
          distance: 2,
        },
      },
      { xAxis: SLOTS_5M[band.endSlot] },
    ]);

    const osaBySlot = new Map<number, typeof data.alerts>();
    const osaMarkPoints: Array<Record<string, unknown>> = [];
    for (const a of data.alerts) {
      if (a.alert_type !== "osa") continue;
      const dt = new Date(a.triggered_ts_utc * 1000);
      const slotIdx = Math.min(
        287,
        Math.max(0, Math.floor((dt.getHours() * 60 + dt.getMinutes()) / 5)),
      );
      const existing = osaBySlot.get(slotIdx) ?? [];
      existing.push(a);
      osaBySlot.set(slotIdx, existing);
      osaMarkPoints.push({
        coord: [SLOTS_5M[slotIdx], 4.35],
        value: a.message,
        itemStyle: { color: "#38bdf8", borderColor: "#0f172a", borderWidth: 1 },
      });
    }

    return {
      animation: false,
      grid: { left: 48, right: 18, top: 12, bottom: 24 },
      tooltip: {
        trigger: "axis",
        axisPointer: { type: "line" },
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        formatter: (params: unknown) => {
          const list = Array.isArray(params) ? params : [];
          const idx = (list[0] as { dataIndex?: number } | undefined)?.dataIndex;
          if (idx === undefined) return "";

          const timeLabel = SLOTS_5M[idx] ?? "";
          const slot = sleepSlots[idx];
          const lines: string[] = [
            `<div style="font-weight:600;margin-bottom:4px">${timeLabel}</div>`,
          ];

          if (slot) {
            const dot = `<span style="display:inline-block;width:8px;height:8px;border-radius:50%;background:${slot.color};margin-right:6px"></span>`;
            lines.push(
              `<div>${dot}<b>${slot.label}</b> · ${slot.segStartLabel}–${slot.segEndLabel} (${formatDuration(slot.segDurationMin)})</div>`,
            );
          } else {
            lines.push(`<div style="color:#94a3b8">No watch sleep recorded</div>`);
          }

          const loggedMatch = loggedSleepBands.find((b) => idx >= b.startSlot && idx <= b.endSlot);
          if (loggedMatch) {
            lines.push(`<div style="color:#6366f1;font-weight:500">✓ ${loggedMatch.label}</div>`);
          }

          const ctxParts: string[] = [];
          const bpm = hrMap.get(idx);
          if (bpm !== undefined) ctxParts.push(`HR: <b>${bpm} bpm</b>`);
          const spo2 = spo2Map.get(Math.floor(idx / 12));
          if (spo2) ctxParts.push(`SpO2: <b>${spo2.min_spo2}–${spo2.max_spo2}%</b>`);
          const hrv = hrvMap.get(Math.floor(idx / 6));
          if (hrv !== undefined) ctxParts.push(`HRV: <b>${hrv} ms</b>`);
          const stress = stressMap.get(Math.floor(idx / 6));
          if (stress) ctxParts.push(`Stress: <b>${stress.stress_value}</b> (${stress.zone})`);
          const energy = energyMap.get(idx);
          if (energy !== undefined) ctxParts.push(`Energy: <b>${energy}</b>`);

          if (ctxParts.length > 0) {
            lines.push(
              `<div style="margin-top:5px;padding-top:4px;border-top:1px solid rgba(148,163,184,0.25);font-size:11px;opacity:0.9">${ctxParts.join(" · ")}</div>`,
            );
          }

          if (prefs.showMealMarkers) {
            const pin = mealPinBySlot.get(idx);
            if (pin) lines.push(formatMealPinTooltipHtml(pin));
          }

          const slotOsa = osaBySlot.get(idx);
          if (slotOsa && slotOsa.length > 0) {
            for (const a of slotOsa) {
              lines.push(
                `<div style="margin-top:4px;padding-top:4px;border-top:1px solid rgba(56,189,248,0.25);color:#7dd3fc">▼ ${formatAlertTimeLabel(a.triggered_ts_utc)} · ${a.message}</div>`,
              );
            }
          }

          return lines.join("");
        },
      },
      xAxis: {
        type: "category",
        data: SLOTS_5M,
        axisLine: { lineStyle: { color: "rgba(148,163,184,0.2)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, interval: 47 },
      },
      yAxis: {
        type: "value",
        min: 0,
        max: 5,
        interval: 1,
        axisLine: { show: false },
        axisTick: { show: false },
        splitLine: { show: false },
        axisLabel: {
          color: "#94a3b8",
          fontSize: 11,
          formatter: (val: number) => SLEEP_LANE_LABELS[val] ?? "",
        },
      },
      series: [
        // 1. Primary 288-slot anchor series (must be index 0 + value yAxis for echarts.connect sync)
        {
          name: "Sleep Stage",
          type: "line",
          z: 2,
          data: EMPTY_5M_ANCHOR,
          showSymbol: false,
          symbol: "none",
          lineStyle: { width: 0, opacity: 0 },
          itemStyle: { opacity: 0 },
          emphasis: { disabled: true },
          markPoint:
            osaMarkPoints.length > 0
              ? {
                  symbol: "triangle",
                  symbolRotate: 180,
                  symbolSize: 9,
                  silent: true,
                  label: { show: false },
                  data: osaMarkPoints,
                }
              : undefined,
          markArea: markAreaData.length > 0 ? { silent: true, data: markAreaData } : undefined,
        },
        // 2. Subtle horizontal swimlane tracks (matching Sleep Architecture style)
        {
          type: "custom",
          silent: true,
          z: 1,
          tooltip: { show: false },
          data: SLEEP_LANE_VALUES,
          renderItem: (
            _params: unknown,
            api: {
              value: (dim: number) => number;
              coord: (val: [number, number]) => [number, number];
              size?: (val: [number, number]) => [number, number];
            },
          ) => {
            const yVal = api.value(0);
            const left = api.coord([0, yVal]);
            const right = api.coord([287, yVal]);
            const slotW = (right[0] - left[0]) / 287;
            const bandH = api.size ? Math.abs(api.size([0, 1])[1]) : 22;
            const barH = Math.max(10, Math.min(15, bandH * 0.62));
            return {
              type: "rect",
              shape: {
                x: left[0] - slotW / 2,
                y: left[1] - barH / 2,
                width: right[0] - left[0] + slotW,
                height: barH,
                r: 4,
              },
              style: {
                fill: "rgba(148, 163, 184, 0.08)",
              },
            };
          },
        },
        // 3. Contiguous horizontal sleep stage pills inside their swimlane
        {
          type: "custom",
          silent: true,
          z: 3,
          tooltip: { show: false },
          data: runTuples,
          renderItem: (
            _params: unknown,
            api: {
              value: (dim: number) => number;
              coord: (val: [number, number]) => [number, number];
              size?: (val: [number, number]) => [number, number];
            },
          ) => {
            const startSlot = api.value(0);
            const endSlot = api.value(1);
            const yVal = api.value(2);
            const colorIdx = api.value(3);
            const left = api.coord([startSlot, yVal]);
            const right = api.coord([endSlot, yVal]);
            const slotW = api.size ? api.size([1, 0])[0] : 2;
            const bandH = api.size ? Math.abs(api.size([0, 1])[1]) : 22;
            const barH = Math.max(10, Math.min(15, bandH * 0.62));
            return {
              type: "rect",
              shape: {
                x: left[0] - slotW / 2,
                y: left[1] - barH / 2,
                width: Math.max(3, right[0] - left[0] + slotW),
                height: barH,
                r: 3,
              },
              style: {
                fill: runColors[colorIdx] ?? "#60a5fa",
              },
            };
          },
        },
      ],
    };
  }, [
    data.alerts,
    data.energy,
    data.heart_rate,
    data.hrv,
    data.spo2,
    data.stress,
    loggedSleepBands,
    mealPinBySlot,
    prefs.showMealMarkers,
    sleepRuns,
    sleepSlots,
  ]);

  const hrOption = useMemo<EChartsCoreOption>(() => {
    const arr: Array<number | null> = Array(288).fill(null);
    for (const p of data.heart_rate) arr[p.slot_index] = p.bpm;

    const alertsBySlot = new Map<number, typeof data.alerts>();
    const alertMarkPoints: Array<Record<string, unknown>> = [];
    for (const a of data.alerts) {
      if (a.alert_type === "wear_fit") continue;
      const dt = new Date(a.triggered_ts_utc * 1000);
      const slotIdx = Math.min(
        287,
        Math.max(0, Math.floor((dt.getHours() * 60 + dt.getMinutes()) / 5)),
      );
      const existing = alertsBySlot.get(slotIdx) ?? [];
      existing.push(a);
      alertsBySlot.set(slotIdx, existing);
      const yVal = arr[slotIdx];
      if (yVal !== null && yVal !== undefined) {
        alertMarkPoints.push({
          coord: [SLOTS_5M[slotIdx], yVal],
          value: a.message,
          itemStyle: { color: "#fbbf24", borderColor: "#111827", borderWidth: 1 },
        });
      }
    }

    const markLineItems: Array<Record<string, unknown>> = [];
    if (data.resting_hr_bpm) {
      markLineItems.push({
        yAxis: data.resting_hr_bpm,
        lineStyle: { color: "#fb7185", type: "dashed", opacity: 0.6 },
        label: {
          formatter: `RHR ${Math.round(data.resting_hr_bpm)}`,
          color: "#fb7185",
          fontSize: 10,
        },
      });
    }
    if (prefs.showMealMarkers) {
      for (const pin of mealPins) {
        markLineItems.push({
          xAxis: SLOTS_5M[pin.slotIndex],
          lineStyle: { color: "#38bdf8", type: "dashed", width: 1.5, opacity: 0.75 },
          label: {
            formatter: pin.pinLabel,
            color: "#38bdf8",
            fontSize: 10,
            position: "insideEndTop",
            backgroundColor: "rgba(17, 22, 34, 0.85)",
            padding: [2, 4],
            borderRadius: 4,
          },
        });
      }
    }

    return {
      animation: false,
      grid: BASE_GRID,
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        formatter: (params: unknown) => {
          const list = Array.isArray(params) ? params : [];
          const first = list[0] as { dataIndex?: number; value?: number | null } | undefined;
          const idx = first?.dataIndex;
          if (idx === undefined) return "";
          const timeLabel = SLOTS_5M[idx] ?? "";
          const bpmVal = first?.value;
          const lines = [
            `<div style="font-weight:600;margin-bottom:2px">${timeLabel}</div>`,
            `<div>Heart Rate: <b>${bpmVal !== null && bpmVal !== undefined ? `${bpmVal} bpm` : "—"}</b></div>`,
          ];
          if (prefs.showMealMarkers) {
            const pin = mealPinBySlot.get(idx);
            if (pin) lines.push(formatMealPinTooltipHtml(pin));
          }
          const activeWorkouts = workoutOverlays.bands.filter(
            (b) => idx >= b.startSlot && idx <= b.endSlot,
          );
          for (const w of activeWorkouts) {
            const calStr =
              w.caloriesBurned !== null
                ? `${Math.round(w.caloriesBurned)} kcal (${w.caloriesSource})`
                : "—";
            lines.push(
              `<div style="margin-top:4px;padding-top:4px;border-top:1px solid rgba(148,163,184,0.2)"><b style="color:#fb923c">${w.title}</b> · ${formatDurationSec(w.durationSec)}<br/>Avg/Max HR: ${w.avgHrBpm ?? "—"}/${w.maxHrBpm ?? "—"} bpm · ${calStr}</div>`,
            );
          }
          const slotAlerts = alertsBySlot.get(idx);
          if (slotAlerts && slotAlerts.length > 0) {
            for (const a of slotAlerts) {
              lines.push(
                `<div style="margin-top:4px;padding-top:4px;border-top:1px solid rgba(251,191,36,0.25);color:#fcd34d">▲ ${formatAlertTimeLabel(a.triggered_ts_utc)} · ${a.message}</div>`,
              );
            }
          }
          return lines.join("");
        },
      },
      xAxis: {
        type: "category",
        data: SLOTS_5M,
        axisLine: { lineStyle: { color: "rgba(148,163,184,0.2)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, interval: 47 },
      },
      yAxis: {
        type: "value",
        scale: true,
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      series: [
        {
          name: "Heart Rate (bpm)",
          type: "line",
          data: arr,
          showSymbol: false,
          connectNulls: false,
          smooth: 0.2,
          lineStyle: { color: "#fb7185", width: 2 },
          areaStyle: { color: "rgba(251, 113, 133, 0.14)" },
          markPoint:
            alertMarkPoints.length > 0
              ? {
                  symbol: "diamond",
                  symbolSize: 8,
                  silent: true,
                  label: { show: false },
                  data: alertMarkPoints,
                }
              : undefined,
          markLine:
            markLineItems.length > 0
              ? {
                  silent: true,
                  symbol: "none",
                  data: markLineItems,
                }
              : undefined,
          markArea:
            workoutOverlays.bands.length > 0
              ? {
                  silent: true,
                  itemStyle: { color: "rgba(249, 115, 22, 0.14)" },
                  label: {
                    color: "#fb923c",
                    fontSize: 10,
                    position: "insideTopLeft",
                  },
                  data: workoutOverlays.bands.map((b) => [
                    { name: b.title, xAxis: SLOTS_5M[b.startSlot] },
                    { xAxis: SLOTS_5M[b.endSlot] },
                  ]),
                }
              : undefined,
        },
        ...(workoutOverlays.hrBySlot.some((v) => v !== null)
          ? [
              {
                name: "Workout Live HR (5s)",
                type: "line",
                data: workoutOverlays.hrBySlot,
                showSymbol: false,
                connectNulls: false,
                smooth: 0.15,
                z: 4,
                lineStyle: { color: "#f97316", width: 2.5 },
              },
            ]
          : []),
      ],
    };
  }, [
    data.alerts,
    data.heart_rate,
    data.resting_hr_bpm,
    mealPinBySlot,
    mealPins,
    prefs.showMealMarkers,
    workoutOverlays,
  ]);

  const energyOption = useMemo<EChartsCoreOption>(() => {
    const arr: Array<number | null> = Array(288).fill(null);
    for (const p of data.energy) arr[p.slot_index] = p.score;
    return {
      animation: false,
      grid: BASE_GRID,
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      xAxis: {
        type: "category",
        data: SLOTS_5M,
        axisLine: { lineStyle: { color: "rgba(148,163,184,0.2)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, interval: 47 },
      },
      yAxis: {
        type: "value",
        min: 0,
        max: 100,
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      series: [
        {
          name: "Energy Score",
          type: "line",
          data: arr,
          showSymbol: false,
          connectNulls: false,
          smooth: 0.25,
          lineStyle: { color: "#38bdf8", width: 2 },
          areaStyle: { color: "rgba(56, 189, 248, 0.16)" },
        },
      ],
    };
  }, [data.energy]);

  const activityOption = useMemo<EChartsCoreOption>(() => {
    const bySlot15 = new Map<number, number>();
    const arr: Array<number | null> = Array(288).fill(null);
    for (const p of data.activity) {
      bySlot15.set(p.slot_index, p[activityMetric]);
      const start5m = p.slot_index * 3;
      if (start5m >= 0 && start5m < 288) {
        arr[start5m] = p[activityMetric];
      }
    }
    const labelMap = {
      steps: "Steps",
      calories: "Calories (kcal)",
      distance_m: "Distance (m)",
    };
    const metricLabel = labelMap[activityMetric];
    return {
      animation: false,
      grid: BASE_GRID,
      tooltip: {
        trigger: "axis",
        axisPointer: { type: "line" },
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        formatter: (params: unknown) => {
          const list = Array.isArray(params) ? params : [];
          const idx = (list[0] as { dataIndex?: number } | undefined)?.dataIndex;
          if (idx === undefined) return "";
          const slot15 = Math.floor(idx / 3);
          const rangeLabel = formatBucketRange(slot15, 15);
          const val = bySlot15.get(slot15);
          if (val === undefined) return `${rangeLabel}<br/>No activity data`;
          return `${rangeLabel}<br/>${metricLabel}: <b>${val.toLocaleString()}</b>`;
        },
      },
      xAxis: {
        type: "category",
        data: SLOTS_5M,
        axisLine: { lineStyle: { color: "rgba(148,163,184,0.2)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, interval: 47 },
      },
      yAxis: {
        type: "value",
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      series: [
        {
          name: metricLabel,
          type: "bar",
          data: arr,
          barWidth: 6,
          itemStyle: { color: "#fbbf24", borderRadius: [3, 3, 0, 0] },
        },
      ],
    };
  }, [activityMetric, data.activity]);

  const stressHrvOption = useMemo<EChartsCoreOption>(() => {
    const stressBy30 = new Map<number, { stress_value: number; zone: string }>();
    const stressArr: Array<{ value: number; itemStyle: { color: string } } | null> =
      Array(288).fill(null);
    for (const s of data.stress) {
      stressBy30.set(s.slot_index, { stress_value: s.stress_value, zone: s.zone });
      const start5m = s.slot_index * 6;
      if (start5m >= 0 && start5m < 288) {
        stressArr[start5m] = {
          value: s.stress_value,
          itemStyle: { color: STRESS_COLORS[s.zone] ?? "#60a5fa" },
        };
      }
    }

    const hrvBy30 = new Map<number, number>();
    const sortedHrv = [...data.hrv].sort((a, b) => a.slot_index - b.slot_index);
    const hrvPoints: Array<[number, number | null]> = [];
    for (let i = 0; i < sortedHrv.length; i++) {
      const h = sortedHrv[i];
      if (!h) continue;
      hrvBy30.set(h.slot_index, h.hrv_ms);
      const prev = sortedHrv[i - 1];
      if (prev && h.slot_index - prev.slot_index > 1) {
        hrvPoints.push([prev.slot_index * 6 + 3, null]);
      }
      hrvPoints.push([h.slot_index * 6, h.hrv_ms]);
    }

    return {
      animation: false,
      grid: { left: 48, right: 42, top: 18, bottom: 26 },
      tooltip: {
        trigger: "axis",
        axisPointer: { type: "line" },
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        formatter: (params: unknown) => {
          const list = Array.isArray(params) ? params : [];
          const idx = (list[0] as { dataIndex?: number } | undefined)?.dataIndex;
          if (idx === undefined) return "";
          const slot30 = Math.floor(idx / 6);
          const rangeLabel = formatBucketRange(slot30, 30);
          const s = stressBy30.get(slot30);
          const h = hrvBy30.get(slot30);
          const lines = [`<div style="font-weight:600;margin-bottom:2px">${rangeLabel}</div>`];
          if (s) {
            const c = STRESS_COLORS[s.zone] ?? "#60a5fa";
            lines.push(
              `<div><span style="display:inline-block;width:8px;height:8px;border-radius:50%;background:${c};margin-right:6px"></span>Stress: <b>${s.stress_value}</b> (${s.zone})</div>`,
            );
          }
          if (h !== undefined) {
            lines.push(
              `<div><span style="display:inline-block;width:8px;height:8px;border-radius:50%;background:#34d399;margin-right:6px"></span>HRV: <b>${h} ms</b></div>`,
            );
          }
          if (!s && h === undefined) {
            lines.push(`<div style="color:#94a3b8">No Stress / HRV reading</div>`);
          }
          return lines.join("");
        },
      },
      xAxis: {
        type: "category",
        data: SLOTS_5M,
        axisLine: { lineStyle: { color: "rgba(148,163,184,0.2)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, interval: 47 },
      },
      yAxis: [
        {
          type: "value",
          min: 0,
          max: 100,
          splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
          axisLabel: { color: "#94a3b8", fontSize: 11 },
        },
        {
          type: "value",
          scale: true,
          splitLine: { show: false },
          axisLabel: { color: "#34d399", fontSize: 11, formatter: "{value} ms" },
        },
      ],
      series: [
        {
          name: "Stress",
          type: "bar",
          data: stressArr,
          barWidth: 9,
          itemStyle: { borderRadius: [3, 3, 0, 0] },
        },
        {
          name: "HRV (ms)",
          type: "line",
          yAxisIndex: 1,
          data: hrvPoints,
          connectNulls: false,
          symbolSize: 6,
          lineStyle: { color: "#34d399", width: 2 },
          itemStyle: { color: "#34d399" },
        },
      ],
    };
  }, [data.hrv, data.stress]);

  const spo2Option = useMemo<EChartsCoreOption>(() => {
    const byHour = new Map<number, { min_spo2: number; max_spo2: number }>();
    const lows: Array<number | null> = Array(288).fill(null);
    const spans: Array<{ value: number; itemStyle: { color: string } } | null> =
      Array(288).fill(null);
    for (const o of data.spo2) {
      byHour.set(o.hour_index, { min_spo2: o.min_spo2, max_spo2: o.max_spo2 });
      const start5m = o.hour_index * 12;
      if (start5m >= 0 && start5m < 288) {
        lows[start5m] = o.min_spo2;
        spans[start5m] = {
          value: Math.max(0.8, o.max_spo2 - o.min_spo2),
          itemStyle: { color: o.min_spo2 < 95 ? "#f43f5e" : "#818cf8" },
        };
      }
    }
    return {
      animation: false,
      grid: BASE_GRID,
      tooltip: {
        trigger: "axis",
        axisPointer: { type: "line" },
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        formatter: (params: unknown) => {
          const list = Array.isArray(params) ? params : [];
          const idx = (list[0] as { dataIndex?: number } | undefined)?.dataIndex;
          if (idx === undefined) return "";
          const hourIdx = Math.floor(idx / 12);
          const rangeLabel = formatBucketRange(hourIdx, 60);
          const pt = byHour.get(hourIdx);
          if (!pt) return `${rangeLabel}<br/>No SpO2 reading`;
          return `${rangeLabel}<br/>SpO2: <b>${pt.min_spo2}% – ${pt.max_spo2}%</b>`;
        },
      },
      xAxis: {
        type: "category",
        data: SLOTS_5M,
        axisLine: { lineStyle: { color: "rgba(148,163,184,0.2)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, interval: 47 },
      },
      yAxis: {
        type: "value",
        min: 85,
        max: 100,
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, formatter: "{value}%" },
      },
      series: [
        {
          name: "Base",
          type: "bar",
          stack: "spo2",
          data: lows,
          barWidth: 12,
          itemStyle: { color: "transparent" },
          emphasis: { disabled: true },
        },
        {
          name: "SpO2 Range",
          type: "bar",
          stack: "spo2",
          data: spans,
          barWidth: 12,
          itemStyle: { borderRadius: 4 },
          markLine: {
            silent: true,
            symbol: "none",
            lineStyle: { color: "#f43f5e", type: "dashed", opacity: 0.55 },
            label: { formatter: "95%", color: "#f43f5e", fontSize: 10 },
            data: [{ yAxis: 95 }],
          },
        },
      ],
    };
  }, [data.spo2]);

  const hrStats = useMemo(() => {
    if (!data.heart_rate.length) return "No HR samples";
    const bpms = data.heart_rate.map((p) => p.bpm);
    const avg = Math.round(bpms.reduce((a, b) => a + b, 0) / bpms.length);
    return `Min ${Math.min(...bpms)} · Avg ${avg} · Max ${Math.max(...bpms)} bpm`;
  }, [data.heart_rate]);

  const mainSleep = useMemo(
    () => data.sleep_sessions.find((s) => !s.is_nap && s.local_date === data.date),
    [data.date, data.sleep_sessions],
  );

  const sleepStats = useMemo(() => {
    const naps = data.sleep_sessions.filter((s) => s.is_nap && s.local_date === data.date);
    const parts: string[] = [];
    if (mainSleep) {
      parts.push(`Watch ${formatDuration(mainSleep.total_min)}`);
    } else {
      parts.push("No watch sleep");
    }
    if (naps.length > 0) {
      parts.push(`${naps.length} nap${naps.length > 1 ? "s" : ""}`);
    }
    if (dailyNote?.actual_sleep_duration_min) {
      const effStart = dailyNote.actual_sleep_start ?? dailyNote.watch_sleep_start;
      const effEnd = dailyNote.actual_sleep_end ?? dailyNote.watch_sleep_end;
      if (effStart && effEnd) {
        parts.push(
          `Logged ${effStart}→${effEnd} (${formatDuration(dailyNote.actual_sleep_duration_min)})`,
        );
      }
    }
    return parts.join(" · ");
  }, [dailyNote, data.date, data.sleep_sessions, mainSleep]);

  const skinTempPoints = data.skin_temperature ?? [];
  const respRatePoints = data.respiratory_rate ?? [];
  const hr1mPoints = data.heart_rate_1m ?? [];
  const hrRes = hr1mPoints.length > 0 ? "1m" : (data.hr_resolution ?? "5m");

  const hr1mOption = useMemo<EChartsCoreOption | null>(() => {
    if (hr1mPoints.length === 0) return null;
    const labels = hr1mPoints.map((p) => p.time_label);
    const labelToIdx = new Map<string, number>();
    labels.forEach((lbl, i) => labelToIdx.set(lbl, i));

    const alertsByIdx = new Map<number, typeof data.alerts>();
    const alertMarkPoints: Array<Record<string, unknown>> = [];
    for (const a of data.alerts) {
      if (a.alert_type === "wear_fit") continue;
      const lbl = formatAlertTimeLabel(a.triggered_ts_utc);
      const idx = labelToIdx.get(lbl);
      if (idx === undefined) continue;
      const list = alertsByIdx.get(idx) ?? [];
      list.push(a);
      alertsByIdx.set(idx, list);
      const pt = hr1mPoints[idx];
      if (!pt) continue;
      alertMarkPoints.push({
        coord: [lbl, pt.avg_bpm],
        value: a.message,
        itemStyle: { color: "#fbbf24", borderColor: "#111827", borderWidth: 1 },
      });
    }

    return {
      animation: false,
      grid: BASE_GRID,
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        formatter: (params: unknown) => {
          const list = Array.isArray(params) ? params : [];
          const first = list[0] as { dataIndex?: number; axisValueLabel?: string } | undefined;
          const idx = first?.dataIndex;
          if (idx === undefined || !hr1mPoints[idx]) return "";
          const pt = hr1mPoints[idx];
          const lines = [
            `<div style="font-weight:600;margin-bottom:2px">${pt.time_label}</div>`,
            `<div>Avg HR: <b>${pt.avg_bpm} bpm</b> (${pt.min_bpm}–${pt.max_bpm})</div>`,
          ];
          const ptAlerts = alertsByIdx.get(idx);
          if (ptAlerts && ptAlerts.length > 0) {
            for (const a of ptAlerts) {
              lines.push(
                `<div style="margin-top:4px;padding-top:4px;border-top:1px solid rgba(251,191,36,0.25);color:#fcd34d">▲ ${formatAlertTimeLabel(a.triggered_ts_utc)} · ${a.message}</div>`,
              );
            }
          }
          return lines.join("");
        },
      },
      xAxis: {
        type: "category",
        data: labels,
        axisLabel: { color: "#94a3b8", fontSize: 10 },
      },
      yAxis: {
        type: "value",
        scale: true,
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 10 },
      },
      series: [
        {
          name: "Min BPM",
          type: "line",
          data: hr1mPoints.map((p) => p.min_bpm),
          lineStyle: { opacity: 0 },
          stack: "hr1m-band",
          symbol: "none",
          silent: true,
        },
        {
          name: "Range",
          type: "line",
          data: hr1mPoints.map((p) => Math.max(0, p.max_bpm - p.min_bpm)),
          lineStyle: { opacity: 0 },
          areaStyle: { color: "rgba(251, 113, 133, 0.16)" },
          stack: "hr1m-band",
          symbol: "none",
          silent: true,
        },
        {
          name: "Avg BPM (1m)",
          type: "line",
          data: hr1mPoints.map((p) => p.avg_bpm),
          showSymbol: false,
          lineStyle: { color: "#fb7185", width: 1.5 },
          markPoint:
            alertMarkPoints.length > 0
              ? {
                  symbol: "diamond",
                  symbolSize: 8,
                  silent: true,
                  label: { show: false },
                  data: alertMarkPoints,
                }
              : undefined,
        },
      ],
    };
  }, [data.alerts, hr1mPoints]);

  const skinTempOption = useMemo<EChartsCoreOption | null>(() => {
    if (skinTempPoints.length === 0) return null;
    return {
      animation: false,
      grid: BASE_GRID,
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        valueFormatter: (v: unknown) => (typeof v === "number" ? `${v.toFixed(2)} °C` : String(v)),
      },
      xAxis: {
        type: "category",
        data: skinTempPoints.map((p) => p.time_label),
        axisLabel: { color: "#94a3b8", fontSize: 10 },
      },
      yAxis: {
        type: "value",
        scale: true,
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 10, formatter: "{value}°C" },
      },
      series: [
        {
          name: "Skin Temp",
          type: "line",
          data: skinTempPoints.map((p) => p.temp_c),
          showSymbol: false,
          smooth: 0.25,
          lineStyle: { color: "#f97316", width: 1.6 },
          areaStyle: { color: "rgba(249, 115, 22, 0.12)" },
        },
      ],
    };
  }, [skinTempPoints]);

  const respRateOption = useMemo<EChartsCoreOption | null>(() => {
    if (respRatePoints.length === 0) return null;
    return {
      animation: false,
      grid: BASE_GRID,
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        valueFormatter: (v: unknown) =>
          typeof v === "number" ? `${v.toFixed(1)} brpm` : String(v),
      },
      xAxis: {
        type: "category",
        data: respRatePoints.map((p) => p.time_label),
        axisLabel: { color: "#94a3b8", fontSize: 10 },
      },
      yAxis: {
        type: "value",
        scale: true,
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 10 },
      },
      series: [
        {
          name: "Resp Rate",
          type: "line",
          data: respRatePoints.map((p) => p.breaths_per_min),
          showSymbol: false,
          smooth: 0.25,
          lineStyle: { color: "#2dd4bf", width: 1.6 },
          areaStyle: { color: "rgba(45, 212, 191, 0.12)" },
        },
      ],
    };
  }, [respRatePoints]);

  return (
    <div className="viz-card p-4 sm:p-5 space-y-5">
      <div className="flex items-center justify-between flex-wrap gap-2">
        <div>
          <h2 className="text-sm font-semibold">Synchronized Intraday Timeline</h2>
          <p className="text-xs text-slate-400">
            Hover any chart to inspect aligned 24-hour sleep &amp; biometrics
          </p>
        </div>
        <div className="flex items-center gap-3 flex-wrap">
          <button
            type="button"
            onClick={() => updatePrefs({ showMealMarkers: !prefs.showMealMarkers })}
            aria-pressed={prefs.showMealMarkers}
            className={`px-2.5 py-1 rounded-lg text-xs font-medium border flex items-center gap-1.5 cursor-pointer transition-colors ${
              prefs.showMealMarkers
                ? "bg-sky-500/15 text-sky-300 border-sky-500/30"
                : "bg-white/5 text-slate-400 border-white/10 hover:text-slate-200"
            }`}
          >
            <Utensils className="w-3 h-3" />
            <span>Show Meals</span>
            {mealPins.length > 0 && (
              <span className="tabular-nums opacity-80">({mealPins.length})</span>
            )}
          </button>
          <span className="text-xs text-slate-400 tabular-nums">
            Wear coverage: <strong className="text-slate-200">{data.wear_coverage_pct}%</strong> (
            {data.hr_slots_count}/{data.expected_hr_slots} slots)
          </span>
        </div>
      </div>

      {/* Energy Score */}
      <div>
        <div className="flex items-center justify-between mb-1">
          <span className="text-xs font-semibold text-sky-400">Energy Score (5-min)</span>
          <span className="text-xs text-slate-400 tabular-nums">
            {data.energy.length ? `${data.energy.length} buckets computed` : "Run watchctl energy"}
          </span>
        </div>
        <EChartBox option={energyOption} height={130} connectGroup={GROUP_ID} />
      </div>

      {/* Heart Rate */}
      <div>
        <div className="flex items-center justify-between mb-1">
          <div className="flex items-center gap-2">
            <span className="text-xs font-semibold text-rose-400">
              Heart Rate ({hrRes === "1m" ? "1-min" : "5-min"})
            </span>
            {hrRes === "1m" && (
              <span className="text-[10px] font-semibold px-1.5 py-0.5 rounded bg-rose-500/15 text-rose-300 border border-rose-500/25">
                1m min–max band
              </span>
            )}
          </div>
          <span className="text-xs text-slate-400 tabular-nums">{hrStats}</span>
        </div>
        {hr1mOption ? (
          <EChartBox option={hr1mOption} height={155} />
        ) : (
          <EChartBox option={hrOption} height={155} connectGroup={GROUP_ID} />
        )}
      </div>

      {/* Activity 15m */}
      <div>
        <div className="flex items-center justify-between mb-1">
          <span className="text-xs font-semibold text-amber-400">Activity (15-min)</span>
          <div className="flex gap-1">
            {(
              [
                ["steps", "Steps"],
                ["calories", "Cal"],
                ["distance_m", "Dist"],
              ] as const
            ).map(([k, label]) => (
              <button
                key={k}
                type="button"
                onClick={() => setActivityMetric(k)}
                className={`px-2 py-0.5 rounded text-[11px] font-medium cursor-pointer ${
                  activityMetric === k ? "bg-amber-500/20 text-amber-300" : "text-slate-400"
                }`}
              >
                {label}
              </button>
            ))}
          </div>
        </div>
        <EChartBox option={activityOption} height={125} connectGroup={GROUP_ID} />
      </div>

      {/* Sleep Stages 5m */}
      <div>
        <div className="flex items-center justify-between gap-2 mb-1 flex-wrap">
          <div className="flex items-center gap-2.5 flex-wrap">
            <span className="text-xs font-semibold text-blue-400">Sleep Stages (5-min)</span>
            <div className="flex items-center gap-2 text-[10px] text-slate-400 tabular-nums flex-wrap">
              {[
                ["Deep", "#3b82f6", mainSleep?.deep_min],
                ["Light", "#60a5fa", mainSleep?.light_min],
                ["REM", "#a855f7", mainSleep?.rem_min],
                ["Awake", "#f97316", mainSleep?.awake_min],
                ["Nap", "#2dd4bf", undefined],
              ].map(([label, color, mins]) => (
                <span key={String(label)} className="inline-flex items-center gap-1">
                  <span className="w-2 h-2 rounded-sm" style={{ backgroundColor: String(color) }} />
                  {label}
                  {typeof mins === "number" && mins > 0 ? ` ${formatDuration(mins)}` : ""}
                </span>
              ))}
            </div>
          </div>
          <span className="text-xs text-slate-400 tabular-nums">{sleepStats}</span>
        </div>
        <EChartBox option={sleepOption} height={125} connectGroup={GROUP_ID} />
      </div>

      {/* Stress & HRV 30m */}
      <div>
        <div className="flex items-center justify-between mb-1">
          <span className="text-xs font-semibold text-emerald-400">
            Stress Zones &amp; HRV (30-min)
          </span>
          <span className="text-xs text-slate-400">Bars = Stress · Line = HRV (ms)</span>
        </div>
        <EChartBox option={stressHrvOption} height={140} connectGroup={GROUP_ID} />
      </div>

      {/* SpO2 Hourly */}
      <div>
        <div className="flex items-center justify-between mb-1">
          <span className="text-xs font-semibold text-indigo-400">
            Blood Oxygen / SpO2 (Hourly Min–Max)
          </span>
          <span className="text-xs text-slate-400 tabular-nums">
            {data.spo2.length
              ? `Min ${Math.min(...data.spo2.map((s) => s.min_spo2))}% · Max ${Math.max(...data.spo2.map((s) => s.max_spo2))}%`
              : "No hourly SpO2"}
          </span>
        </div>
        <EChartBox option={spo2Option} height={120} connectGroup={GROUP_ID} />
      </div>

      {/* Skin Temperature (1-min, conditional) */}
      {skinTempOption && (
        <div>
          <div className="flex items-center justify-between mb-1">
            <span className="text-xs font-semibold text-orange-400">Skin Temperature (1-min)</span>
            <span className="text-xs text-slate-400 tabular-nums">
              {data.daily_readiness?.avg_skin_temp_c !== null &&
              data.daily_readiness?.avg_skin_temp_c !== undefined
                ? `Nocturnal avg ${data.daily_readiness.avg_skin_temp_c.toFixed(2)}°C`
                : `${skinTempPoints.length} readings`}
              {data.daily_readiness?.skin_temp_delta_c !== null &&
              data.daily_readiness?.skin_temp_delta_c !== undefined
                ? ` · Δ ${data.daily_readiness.skin_temp_delta_c > 0 ? "+" : ""}${data.daily_readiness.skin_temp_delta_c.toFixed(2)}°C`
                : ""}
            </span>
          </div>
          <EChartBox option={skinTempOption} height={120} />
        </div>
      )}

      {/* Overnight Respiratory Rate (conditional) */}
      {respRateOption && (
        <div>
          <div className="flex items-center justify-between mb-1">
            <span className="text-xs font-semibold text-teal-400">
              Overnight Respiratory Rate (brpm)
            </span>
            <span className="text-xs text-slate-400 tabular-nums">
              {respRatePoints.length} samples
            </span>
          </div>
          <EChartBox option={respRateOption} height={115} />
        </div>
      )}
    </div>
  );
}
