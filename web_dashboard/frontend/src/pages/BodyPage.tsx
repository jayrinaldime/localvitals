import type { EChartsCoreOption } from "echarts";
import { ChevronDown, Plus, Ruler, Scale, Trash2 } from "lucide-react";
import { useMemo, useState } from "react";
import {
  useBodyMeasurementsSummary,
  useBodySummary,
  useCreateHeightLog,
  useCreateTapeSession,
  useCreateWeightLog,
  useDeleteHeightLog,
  useDeleteTapeSession,
  useDeleteWeightLog,
  useUpdateHeightLog,
  useUpdateTapeSession,
  useUpdateWeightLog,
} from "../api/client";
import type {
  BmiCategory,
  BodyHeightLogEntry,
  BodyMeasurementSessionEntry,
  BodyRangePreset,
  BodyWeightLogEntry,
  HeightUnit,
  OmronRating,
  TapeUnit,
  WeightUnit,
} from "../api/types";
import {
  HeightLogModal,
  ManualWeightModal,
  OmronRatingPill,
  ScaleWeighInModal,
  formatHeightVal,
  formatWeightNum,
  formatWeightVal,
} from "../components/body/BodyScaleModals";
import { BodyTapeSessionModal } from "../components/body/BodyTapeSessionModal";
import { BodyTapeTab } from "../components/body/BodyTapeTab";
import { EChartBox } from "../components/charts/EChartBox";
import { useProfile } from "../state/profile";

type BodyRange = BodyRangePreset;
type BodySubTab = "weight_scale" | "tape";
type CompChartMode = "fat_muscle" | "lean_fat" | "visceral" | "segmental";
type HistoryTab = "weight" | "height";

const KG_TO_LB = 2.2046226218;

function todayIso(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, "0");
  const d = String(now.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

function formatWeightDelta(deltaKg: number | null | undefined, unit: WeightUnit): string {
  if (deltaKg == null) return "—";
  const val = unit === "lb" ? deltaKg * KG_TO_LB : deltaKg;
  const sign = val > 0 ? "+" : "";
  return `${sign}${val.toFixed(1)} ${unit}`;
}

function formatPctDelta(delta: number | null | undefined): string | null {
  if (delta == null) return null;
  const sign = delta > 0 ? "+" : "";
  return `${sign}${delta.toFixed(1)}%`;
}

function bmiBadgeClass(category: BmiCategory | null): string {
  switch (category) {
    case "normal":
      return "bg-emerald-500/15 text-emerald-400 border-emerald-500/30";
    case "underweight":
      return "bg-sky-500/15 text-sky-400 border-sky-500/30";
    case "overweight":
      return "bg-amber-500/15 text-amber-400 border-amber-500/30";
    case "obese":
      return "bg-rose-500/15 text-rose-400 border-rose-500/30";
    default:
      return "viz-pill text-[var(--text-secondary)]";
  }
}

export function BodyPage() {
  const { activeUser } = useProfile();
  const [subTab, setSubTab] = useState<BodySubTab>("weight_scale");
  const [range, setRange] = useState<BodyRange>("90d");
  const [compMode, setCompMode] = useState<CompChartMode>("fat_muscle");
  const [historyTab, setHistoryTab] = useState<HistoryTab>("weight");
  const [logMenuOpen, setLogMenuOpen] = useState(false);

  const [weightModalState, setWeightModalState] = useState<{
    open: boolean;
    editing: BodyWeightLogEntry | null;
  }>({ open: false, editing: null });
  const [heightModalState, setHeightModalState] = useState<{
    open: boolean;
    editing: BodyHeightLogEntry | null;
  }>({ open: false, editing: null });
  const [tapeModalState, setTapeModalState] = useState<{
    open: boolean;
    editing: BodyMeasurementSessionEntry | null;
  }>({ open: false, editing: null });
  const [scaleDetailEntry, setScaleDetailEntry] = useState<BodyWeightLogEntry | null>(null);

  const { data: summary, isLoading, error } = useBodySummary(undefined, undefined, 500, range);
  const { data: tapeSummary } = useBodyMeasurementsSummary(range);
  const createWeight = useCreateWeightLog();
  const updateWeight = useUpdateWeightLog();
  const deleteWeight = useDeleteWeightLog();
  const createHeight = useCreateHeightLog();
  const updateHeight = useUpdateHeightLog();
  const deleteHeight = useDeleteHeightLog();
  const createTapeSession = useCreateTapeSession();
  const updateTapeSession = useUpdateTapeSession();
  const deleteTapeSession = useDeleteTapeSession();

  const unitSystem = summary?.unit_system ?? activeUser?.unit_system ?? "metric";
  const weightUnit: WeightUnit =
    summary?.weight_unit ?? activeUser?.weight_unit ?? (unitSystem === "imperial" ? "lb" : "kg");
  const heightUnit: HeightUnit =
    summary?.height_unit ?? activeUser?.height_unit ?? (unitSystem === "imperial" ? "ft_in" : "cm");
  const tapeUnit: TapeUnit =
    tapeSummary?.tape_unit ??
    summary?.tape_unit ??
    activeUser?.tape_unit ??
    (unitSystem === "imperial" ? "in" : "cm");

  const latestWeight = summary?.latest_weight ?? null;
  const latestScale =
    summary?.latest_scale_entry ?? (latestWeight?.source === "ble_scale" ? latestWeight : null);
  const comp = summary?.composition ?? latestScale?.composition ?? null;
  const derived = summary?.derived ?? latestScale?.derived ?? null;
  const stats = summary?.weight_stats ?? null;
  const deltas = summary?.period_deltas ?? null;
  const effectiveHeightCm = summary?.profile_height_cm ?? summary?.latest_height?.height_cm ?? null;
  const isMixedMode = Boolean(latestWeight && latestWeight.source !== "ble_scale" && latestScale);

  const weightOption = useMemo<EChartsCoreOption>(() => {
    const pts = summary?.weight_trend ?? [];
    return {
      backgroundColor: "transparent",
      tooltip: {
        trigger: "axis",
        backgroundColor: "#111622",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      legend: {
        data: [`Weight (${weightUnit})`, `7D Avg (${weightUnit})`],
        top: 0,
        textStyle: { color: "#94a3b8", fontSize: 11 },
      },
      grid: { left: 48, right: 20, top: 34, bottom: 26 },
      xAxis: {
        type: "category",
        data: pts.map((p) => p.local_date),
        axisLabel: { color: "#94a3b8", fontSize: 11 },
        axisLine: { lineStyle: { color: "rgba(255,255,255,0.12)" } },
      },
      yAxis: {
        type: "value",
        scale: true,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
        splitLine: { lineStyle: { color: "rgba(255,255,255,0.06)" } },
      },
      series: [
        {
          name: `Weight (${weightUnit})`,
          type: "line",
          smooth: true,
          symbolSize: 6,
          data: pts.map((p) => formatWeightNum(p.weight_kg, weightUnit)),
          itemStyle: { color: "#38bdf8" },
          lineStyle: { width: 2.5, color: "#38bdf8" },
          areaStyle: { color: "rgba(56, 189, 248, 0.12)" },
        },
        {
          name: `7D Avg (${weightUnit})`,
          type: "line",
          smooth: true,
          symbol: "none",
          data: pts.map((p) =>
            p.rolling_7d_avg_kg != null ? formatWeightNum(p.rolling_7d_avg_kg, weightUnit) : null,
          ),
          lineStyle: { width: 2, type: "dashed", color: "#34d399" },
          itemStyle: { color: "#34d399" },
        },
      ],
    };
  }, [summary?.weight_trend, weightUnit]);

  const compOption = useMemo<EChartsCoreOption>(() => {
    const pts = summary?.composition_trend ?? [];
    const dates = pts.map((p) => p.local_date);
    let series: Record<string, unknown>[] = [];
    let legendData: string[] = [];

    if (compMode === "fat_muscle") {
      legendData = ["Body Fat", "Skeletal Muscle"];
      series = [
        {
          name: "Body Fat",
          type: "line",
          smooth: true,
          data: pts.map((p) => p.body_fat_pct),
          itemStyle: { color: "#fbbf24" },
          lineStyle: { width: 2.5, color: "#fbbf24" },
        },
        {
          name: "Skeletal Muscle",
          type: "line",
          smooth: true,
          data: pts.map((p) => p.skeletal_muscle_pct),
          itemStyle: { color: "#34d399" },
          lineStyle: { width: 2.5, color: "#34d399" },
        },
      ];
    } else if (compMode === "lean_fat") {
      legendData = [`Lean Mass (${weightUnit})`, `Fat Mass (${weightUnit})`];
      series = [
        {
          name: `Lean Mass (${weightUnit})`,
          type: "line",
          smooth: true,
          data: pts.map((p) =>
            p.lean_mass_kg != null ? formatWeightNum(p.lean_mass_kg, weightUnit) : null,
          ),
          itemStyle: { color: "#34d399" },
          lineStyle: { width: 2.5, color: "#34d399" },
        },
        {
          name: `Fat Mass (${weightUnit})`,
          type: "line",
          smooth: true,
          data: pts.map((p) =>
            p.fat_mass_kg != null ? formatWeightNum(p.fat_mass_kg, weightUnit) : null,
          ),
          itemStyle: { color: "#fb7185" },
          lineStyle: { width: 2.5, color: "#fb7185" },
        },
      ];
    } else if (compMode === "visceral") {
      legendData = ["Visceral Fat Level"];
      series = [
        {
          name: "Visceral Fat Level",
          type: "line",
          smooth: true,
          data: pts.map((p) => p.visceral_fat_level),
          itemStyle: { color: "#a855f7" },
          lineStyle: { width: 2.5, color: "#a855f7" },
          areaStyle: { color: "rgba(168, 85, 247, 0.12)" },
        },
      ];
    } else {
      legendData = ["Arms Muscle %", "Trunk Muscle %", "Legs Muscle %"];
      series = [
        {
          name: "Arms Muscle %",
          type: "line",
          smooth: true,
          data: pts.map((p) => p.skeletal_muscle_arms_pct),
          itemStyle: { color: "#38bdf8" },
        },
        {
          name: "Trunk Muscle %",
          type: "line",
          smooth: true,
          data: pts.map((p) => p.skeletal_muscle_trunk_pct),
          itemStyle: { color: "#34d399" },
        },
        {
          name: "Legs Muscle %",
          type: "line",
          smooth: true,
          data: pts.map((p) => p.skeletal_muscle_legs_pct),
          itemStyle: { color: "#818cf8" },
        },
      ];
    }

    return {
      backgroundColor: "transparent",
      tooltip: {
        trigger: "axis",
        backgroundColor: "#111622",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      legend: {
        data: legendData,
        top: 0,
        textStyle: { color: "#94a3b8", fontSize: 11 },
      },
      grid: { left: 48, right: 20, top: 34, bottom: 26 },
      xAxis: {
        type: "category",
        data: dates,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
        axisLine: { lineStyle: { color: "rgba(255,255,255,0.12)" } },
      },
      yAxis: {
        type: "value",
        scale: true,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
        splitLine: { lineStyle: { color: "rgba(255,255,255,0.06)" } },
      },
      series,
    };
  }, [summary?.composition_trend, compMode, weightUnit]);

  const weightLogs = summary?.weight_logs ?? [];
  const heightLogs = summary?.height_logs ?? [];
  const latest1d = weightLogs[0];
  const prev1d = weightLogs[1];

  return (
    <div className="space-y-6">
      {/* Top Sub-Tab + Range Bar + [+ Log] Dropdown */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <div className="viz-pill inline-flex rounded-xl p-1 text-xs font-medium">
            <button
              type="button"
              onClick={() => setSubTab("weight_scale")}
              className={`rounded-lg px-3 py-1 transition ${
                subTab === "weight_scale"
                  ? "bg-sky-500/20 font-semibold text-sky-400"
                  : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
              }`}
            >
              Weight &amp; Scale
            </button>
            <button
              type="button"
              onClick={() => setSubTab("tape")}
              className={`rounded-lg px-3 py-1 transition ${
                subTab === "tape"
                  ? "bg-sky-500/20 font-semibold text-sky-400"
                  : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
              }`}
            >
              Tape Measurements
            </button>
          </div>
          <div className="viz-pill inline-flex rounded-xl p-1 text-xs">
            {(["1d", "30d", "90d", "1y", "all"] as BodyRange[]).map((r) => (
              <button
                key={r}
                type="button"
                onClick={() => setRange(r)}
                className={`rounded-lg px-2.5 py-1 uppercase transition ${
                  range === r
                    ? "bg-sky-500/20 font-semibold text-sky-400"
                    : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
                }`}
              >
                {r}
              </button>
            ))}
          </div>
        </div>

        <div className="relative">
          <button
            type="button"
            onClick={() => setLogMenuOpen((v) => !v)}
            className="inline-flex items-center gap-1.5 rounded-xl bg-sky-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-sky-500"
          >
            <Plus className="h-3.5 w-3.5" />
            Log
            <ChevronDown className="h-3.5 w-3.5" />
          </button>
          {logMenuOpen && (
            <div className="viz-card absolute right-0 z-30 mt-2 w-48 p-1.5 shadow-xl text-xs">
              <button
                type="button"
                onClick={() => {
                  setLogMenuOpen(false);
                  setTapeModalState({ open: true, editing: null });
                }}
                className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-[var(--text-primary)] hover:bg-sky-500/10"
              >
                <Ruler className="h-3.5 w-3.5 text-sky-400" />
                Log Tape Session
              </button>
              <button
                type="button"
                onClick={() => {
                  setLogMenuOpen(false);
                  setWeightModalState({ open: true, editing: null });
                }}
                className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-[var(--text-primary)] hover:bg-sky-500/10"
              >
                <Scale className="h-3.5 w-3.5 text-sky-400" />
                Log Manual Weight
              </button>
              <button
                type="button"
                onClick={() => {
                  setLogMenuOpen(false);
                  setHeightModalState({ open: true, editing: null });
                }}
                className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-[var(--text-primary)] hover:bg-sky-500/10"
              >
                <Ruler className="h-3.5 w-3.5 text-emerald-400" />
                Log Height
              </button>
            </div>
          )}
        </div>
      </div>

      {isLoading && (
        <div className="viz-card p-6 text-sm text-[var(--text-secondary)]">
          Loading body metrics...
        </div>
      )}
      {error && (
        <div className="viz-card p-6 text-sm text-rose-400">
          Failed to load body metrics: {(error as Error).message}
        </div>
      )}

      {!isLoading && !error && subTab === "tape" && (
        <BodyTapeTab
          tapeSummary={tapeSummary}
          bodySummary={summary}
          tapeUnit={tapeUnit}
          weightUnit={weightUnit}
          onEditSession={(session) => setTapeModalState({ open: true, editing: session })}
          onDeleteSession={(sid) => {
            void deleteTapeSession.mutateAsync(sid);
          }}
        />
      )}

      {!isLoading && !error && subTab === "weight_scale" && (
        <>
          {/* 4-Card KPI Strip */}
          <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
            <div className="viz-card p-4 space-y-2">
              <div className="flex items-center justify-between text-xs text-[var(--text-secondary)]">
                <span>Latest Weight</span>
                {latestWeight && (
                  <span className="viz-pill rounded-full px-2 py-0.5 text-[10px]">
                    {latestWeight.source === "ble_scale" ? "Smart Scale" : "Manual"}
                  </span>
                )}
              </div>
              <div className="text-2xl font-bold tabular-nums text-[var(--text-primary)]">
                {latestWeight ? formatWeightVal(latestWeight.weight_kg, weightUnit) : "—"}
              </div>
              <div className="flex items-center justify-between text-[11px] text-[var(--text-secondary)] tabular-nums">
                <span>Delta: {formatWeightDelta(deltas?.weight_delta_kg, weightUnit)}</span>
                {stats?.min_kg != null && stats?.median_kg != null && (
                  <span>
                    Min {formatWeightNum(stats.min_kg, weightUnit)} · Med{" "}
                    {formatWeightNum(stats.median_kg, weightUnit)}
                  </span>
                )}
              </div>
            </div>

            <div className="viz-card p-4 space-y-2">
              <div className="flex items-center justify-between text-xs text-[var(--text-secondary)]">
                <span>Body Fat &amp; Lean Mass</span>
                <OmronRatingPill rating={comp?.body_fat_rating} />
              </div>
              <div className="flex items-baseline gap-2.5 tabular-nums">
                <span className="text-2xl font-bold text-[var(--text-primary)]">
                  {latestScale?.body_fat_pct != null
                    ? `${latestScale.body_fat_pct.toFixed(1)}%`
                    : "—"}
                </span>
                <span className="text-xs text-emerald-400 font-medium">
                  Lean{" "}
                  {derived?.lean_mass_kg != null
                    ? formatWeightVal(derived.lean_mass_kg, weightUnit)
                    : "—"}
                </span>
              </div>
              <div className="text-[11px] text-[var(--text-secondary)]">
                {isMixedMode && latestScale
                  ? `Latest Scale · ${latestScale.local_date}`
                  : comp?.skeletal_muscle_pct != null
                    ? `Muscle ${comp.skeletal_muscle_pct.toFixed(1)}%`
                    : "No scale reading yet"}
              </div>
            </div>

            <div className="viz-card p-4 space-y-2">
              <div className="flex items-center justify-between text-xs text-[var(--text-secondary)]">
                <span>BMI &amp; Height</span>
                <div className="flex items-center gap-1.5">
                  <OmronRatingPill rating={comp?.bmi_rating} />
                  {summary?.bmi_category && (
                    <span
                      className={`rounded-full border px-2 py-0.5 text-[10px] capitalize ${bmiBadgeClass(summary.bmi_category)}`}
                    >
                      {summary.bmi_category}
                    </span>
                  )}
                </div>
              </div>
              <div className="flex items-baseline gap-2.5 tabular-nums">
                <span className="text-2xl font-bold text-[var(--text-primary)]">
                  {summary?.bmi != null ? summary.bmi.toFixed(1) : "—"}
                </span>
                <span className="text-xs text-[var(--text-secondary)]">
                  Height{" "}
                  {effectiveHeightCm != null ? formatHeightVal(effectiveHeightCm, heightUnit) : "—"}
                </span>
              </div>
              <div className="text-[11px] text-[var(--text-secondary)] tabular-nums">
                Muscle{" "}
                {comp?.skeletal_muscle_pct != null
                  ? `${comp.skeletal_muscle_pct.toFixed(1)}%`
                  : "—"}{" "}
                <OmronRatingPill rating={comp?.skeletal_muscle_rating} positiveHigh />
              </div>
            </div>

            <div className="viz-card p-4 space-y-2">
              <div className="flex items-center justify-between text-xs text-[var(--text-secondary)]">
                <span>Visceral &amp; BMR</span>
                <OmronRatingPill rating={comp?.visceral_fat_rating} />
              </div>
              <div className="flex items-baseline gap-2.5 tabular-nums">
                <span className="text-2xl font-bold text-[var(--text-primary)]">
                  {comp?.visceral_fat_level != null ? comp.visceral_fat_level.toFixed(1) : "—"}
                </span>
                <span className="text-xs text-[var(--text-secondary)]">
                  BMR {comp?.bmr_kcal != null ? `${comp.bmr_kcal} kcal` : "—"}
                </span>
              </div>
              <div className="text-[11px] text-[var(--text-secondary)] tabular-nums">
                Body Age {comp?.body_age_years != null ? `${comp.body_age_years} yr` : "—"}
              </div>
            </div>
          </div>

          {/* Synchronized Stacked Charts */}
          <div className="space-y-4">
            <div className="viz-card p-4 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-sm font-semibold text-[var(--text-primary)]">Weight Trend</h2>
                {stats && stats.count > 0 && (
                  <div className="flex flex-wrap gap-3 text-[11px] text-[var(--text-secondary)] tabular-nums">
                    <span>
                      Min {stats.min_kg != null ? formatWeightVal(stats.min_kg, weightUnit) : "—"}
                    </span>
                    <span>
                      Max {stats.max_kg != null ? formatWeightVal(stats.max_kg, weightUnit) : "—"}
                    </span>
                    <span>
                      Mean{" "}
                      {stats.mean_kg != null ? formatWeightVal(stats.mean_kg, weightUnit) : "—"}
                    </span>
                    <span>
                      Med{" "}
                      {stats.median_kg != null ? formatWeightVal(stats.median_kg, weightUnit) : "—"}
                    </span>
                  </div>
                )}
              </div>
              {range === "1d" && latest1d && prev1d ? (
                <div className="viz-pill rounded-xl p-4 flex items-center justify-between text-xs tabular-nums">
                  <div>
                    <div className="text-[var(--text-secondary)]">
                      Latest ({latest1d.local_date})
                    </div>
                    <div className="text-lg font-bold text-[var(--text-primary)]">
                      {formatWeightVal(latest1d.weight_kg, weightUnit)}
                    </div>
                  </div>
                  <div className="text-center">
                    <div className="text-[var(--text-secondary)]">Change</div>
                    <div className="text-sm font-semibold text-sky-400">
                      {formatWeightDelta(latest1d.weight_kg - prev1d.weight_kg, weightUnit)}
                    </div>
                  </div>
                  <div className="text-right">
                    <div className="text-[var(--text-secondary)]">
                      Previous ({prev1d.local_date})
                    </div>
                    <div className="text-lg font-bold text-[var(--text-primary)]">
                      {formatWeightVal(prev1d.weight_kg, weightUnit)}
                    </div>
                  </div>
                </div>
              ) : (summary?.weight_trend.length ?? 0) > 0 ? (
                <EChartBox option={weightOption} height={240} connectGroup="body-scale-sync" />
              ) : (
                <p className="text-xs text-[var(--text-muted)] py-8 text-center">
                  No weight data in this range.
                </p>
              )}
            </div>

            {(summary?.composition_trend?.length ?? 0) > 0 && (
              <div className="viz-card p-4 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h2 className="text-sm font-semibold text-[var(--text-primary)]">
                    Scale Body Composition Trend
                  </h2>
                  <div className="viz-pill inline-flex rounded-lg p-0.5 text-[11px]">
                    {(
                      [
                        ["fat_muscle", "Body Fat & Skeletal Muscle"],
                        ["lean_fat", "Lean vs Fat"],
                        ["visceral", "Visceral"],
                        ["segmental", "Segmental Zones"],
                      ] as [CompChartMode, string][]
                    ).map(([mode, label]) => (
                      <button
                        key={mode}
                        type="button"
                        onClick={() => setCompMode(mode)}
                        className={`rounded-md px-2.5 py-1 transition ${
                          compMode === mode
                            ? "bg-sky-500/20 font-semibold text-sky-400"
                            : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
                        }`}
                      >
                        {label}
                      </button>
                    ))}
                  </div>
                </div>
                <EChartBox option={compOption} height={230} connectGroup="body-scale-sync" />
              </div>
            )}
          </div>

          {/* 2-Column 8-Electrode Segmental Zones + Derived Metrics */}
          {latestScale && comp && (
            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              <div className="viz-card p-4 space-y-3">
                <div className="flex items-center justify-between">
                  <h2 className="text-sm font-semibold text-[var(--text-primary)]">
                    8-Electrode Segmental Zones
                  </h2>
                  <span className="text-[11px] text-[var(--text-secondary)]">
                    {latestScale.local_date}
                  </span>
                </div>
                <div className="space-y-3">
                  <SegmentalZoneCard
                    title="Whole Body"
                    musclePct={comp.skeletal_muscle_pct}
                    muscleDelta={formatPctDelta(deltas?.skeletal_muscle_pct_delta)}
                    muscleRating={comp.skeletal_muscle_rating}
                    fatPct={comp.subcutaneous_fat_pct}
                    fatRating={comp.subcutaneous_fat_rating}
                  />
                  <SegmentalZoneCard
                    title="Both Arms"
                    musclePct={comp.skeletal_muscle_arms_pct}
                    muscleDelta={formatPctDelta(deltas?.skeletal_muscle_arms_pct_delta)}
                    muscleRating={comp.skeletal_muscle_arms_rating}
                    fatPct={comp.subcutaneous_fat_arms_pct}
                    fatDelta={formatPctDelta(deltas?.subcutaneous_fat_arms_pct_delta)}
                    fatRating={comp.subcutaneous_fat_arms_rating}
                  />
                  <SegmentalZoneCard
                    title="Trunk"
                    musclePct={comp.skeletal_muscle_trunk_pct}
                    muscleDelta={formatPctDelta(deltas?.skeletal_muscle_trunk_pct_delta)}
                    muscleRating={comp.skeletal_muscle_trunk_rating}
                    fatPct={comp.subcutaneous_fat_trunk_pct}
                    fatDelta={formatPctDelta(deltas?.subcutaneous_fat_trunk_pct_delta)}
                    fatRating={comp.subcutaneous_fat_trunk_rating}
                  />
                  <SegmentalZoneCard
                    title="Both Legs"
                    musclePct={comp.skeletal_muscle_legs_pct}
                    muscleDelta={formatPctDelta(deltas?.skeletal_muscle_legs_pct_delta)}
                    muscleRating={comp.skeletal_muscle_legs_rating}
                    fatPct={comp.subcutaneous_fat_legs_pct}
                    fatDelta={formatPctDelta(deltas?.subcutaneous_fat_legs_pct_delta)}
                    fatRating={comp.subcutaneous_fat_legs_rating}
                  />
                </div>
              </div>

              <div className="viz-card p-4 space-y-3">
                <h2 className="text-sm font-semibold text-[var(--text-primary)]">
                  Body Mass &amp; Ratios
                </h2>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 text-xs">
                  <DerivedTile
                    label="Fat Mass"
                    value={
                      derived?.fat_mass_kg != null
                        ? formatWeightVal(derived.fat_mass_kg, weightUnit)
                        : "—"
                    }
                    sub={
                      deltas?.fat_mass_kg_delta != null
                        ? formatWeightDelta(deltas.fat_mass_kg_delta, weightUnit)
                        : undefined
                    }
                  />
                  <DerivedTile
                    label="Lean / Fat-Free Mass"
                    value={
                      derived?.lean_mass_kg != null
                        ? formatWeightVal(derived.lean_mass_kg, weightUnit)
                        : "—"
                    }
                    sub={
                      deltas?.lean_mass_kg_delta != null
                        ? formatWeightDelta(deltas.lean_mass_kg_delta, weightUnit)
                        : undefined
                    }
                  />
                  <DerivedTile
                    label="Skeletal Muscle Mass"
                    value={
                      derived?.skeletal_muscle_mass_kg != null
                        ? formatWeightVal(derived.skeletal_muscle_mass_kg, weightUnit)
                        : "—"
                    }
                  />
                  <DerivedTile
                    label="Subcutaneous Fat Mass"
                    value={
                      derived?.subcutaneous_fat_mass_kg != null
                        ? formatWeightVal(derived.subcutaneous_fat_mass_kg, weightUnit)
                        : "—"
                    }
                  />
                  <DerivedTile
                    label="Internal Fat"
                    value={
                      derived?.internal_fat_pct != null
                        ? `${derived.internal_fat_pct.toFixed(1)}%`
                        : "—"
                    }
                  />
                  <DerivedTile
                    label="Internal Fat Mass"
                    value={
                      derived?.internal_fat_mass_kg != null
                        ? formatWeightVal(derived.internal_fat_mass_kg, weightUnit)
                        : "—"
                    }
                  />
                  <DerivedTile
                    label="FFMI"
                    value={derived?.ffmi != null ? `${derived.ffmi.toFixed(1)} kg/m²` : "—"}
                  />
                  <DerivedTile
                    label="FMI"
                    value={derived?.fmi != null ? `${derived.fmi.toFixed(1)} kg/m²` : "—"}
                  />
                  <DerivedTile
                    label="Skeletal Muscle / Body Fat"
                    value={
                      derived?.muscle_to_fat_ratio != null
                        ? derived.muscle_to_fat_ratio.toFixed(2)
                        : "—"
                    }
                  />
                </div>
              </div>
            </div>
          )}

          {/* History Section */}
          <div className="viz-card p-4 space-y-3">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-semibold text-[var(--text-primary)]">History</h2>
              <div className="viz-pill inline-flex rounded-lg p-0.5 text-xs">
                <button
                  type="button"
                  onClick={() => setHistoryTab("weight")}
                  className={`rounded-md px-3 py-1 transition ${
                    historyTab === "weight"
                      ? "bg-sky-500/20 font-semibold text-sky-400"
                      : "text-[var(--text-secondary)]"
                  }`}
                >
                  Weight &amp; Scale ({weightLogs.length})
                </button>
                <button
                  type="button"
                  onClick={() => setHistoryTab("height")}
                  className={`rounded-md px-3 py-1 transition ${
                    historyTab === "height"
                      ? "bg-sky-500/20 font-semibold text-sky-400"
                      : "text-[var(--text-secondary)]"
                  }`}
                >
                  Height ({heightLogs.length})
                </button>
              </div>
            </div>

            {historyTab === "weight" ? (
              weightLogs.length === 0 ? (
                <p className="text-xs text-[var(--text-muted)] py-4">No weight logs yet.</p>
              ) : (
                <div className="divide-y divide-[var(--border-subtle)] max-h-[380px] overflow-y-auto">
                  {weightLogs.map((row) => (
                    <div
                      key={row.log_id}
                      className="flex items-center justify-between gap-3 py-2.5 px-2 text-xs rounded-lg hover:bg-[var(--bg-elevated)]"
                    >
                      <button
                        type="button"
                        onClick={() => {
                          if (row.source === "ble_scale") setScaleDetailEntry(row);
                          else setWeightModalState({ open: true, editing: row });
                        }}
                        className="flex flex-1 items-center gap-2.5 min-w-0 text-left"
                      >
                        <span className="tabular-nums text-[var(--text-secondary)]">
                          {row.local_date}
                        </span>
                        <span
                          className={`rounded-full border px-2 py-0.5 text-[10px] font-medium ${
                            row.source === "ble_scale"
                              ? "bg-sky-500/15 border-sky-500/30 text-sky-400"
                              : "viz-pill text-[var(--text-secondary)]"
                          }`}
                        >
                          {row.source === "ble_scale"
                            ? `Scale${row.scale_slot_index ? ` · S${row.scale_slot_index}` : ""}`
                            : "Manual"}
                        </span>
                        <span className="font-semibold tabular-nums text-[var(--text-primary)]">
                          {formatWeightVal(row.weight_kg, weightUnit)}
                        </span>
                        {row.source === "ble_scale" && row.body_fat_pct != null && (
                          <span className="tabular-nums text-[var(--text-secondary)]">
                            · {row.body_fat_pct.toFixed(1)}%
                          </span>
                        )}
                        {row.notes && (
                          <span className="truncate text-[var(--text-muted)]">{row.notes}</span>
                        )}
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          void deleteWeight.mutateAsync(row.log_id);
                        }}
                        className="rounded p-1 text-[var(--text-muted)] hover:text-rose-400"
                        title="Delete"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                      </button>
                    </div>
                  ))}
                </div>
              )
            ) : heightLogs.length === 0 ? (
              <p className="text-xs text-[var(--text-muted)] py-4">No height logs yet.</p>
            ) : (
              <div className="divide-y divide-[var(--border-subtle)] max-h-[380px] overflow-y-auto">
                {heightLogs.map((row) => (
                  <div
                    key={row.log_id}
                    className="flex items-center justify-between gap-3 py-2.5 px-2 text-xs rounded-lg hover:bg-[var(--bg-elevated)]"
                  >
                    <button
                      type="button"
                      onClick={() => setHeightModalState({ open: true, editing: row })}
                      className="flex flex-1 items-center gap-2.5 min-w-0 text-left"
                    >
                      <span className="tabular-nums text-[var(--text-secondary)]">
                        {row.local_date}
                      </span>
                      <span className="font-semibold tabular-nums text-[var(--text-primary)]">
                        {formatHeightVal(row.height_cm, heightUnit)}
                      </span>
                      {row.notes && (
                        <span className="truncate text-[var(--text-muted)]">{row.notes}</span>
                      )}
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        void deleteHeight.mutateAsync(row.log_id);
                      }}
                      className="rounded p-1 text-[var(--text-muted)] hover:text-rose-400"
                      title="Delete"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>
        </>
      )}

      {/* Modals */}
      <BodyTapeSessionModal
        open={tapeModalState.open}
        editing={tapeModalState.editing}
        tapeUnit={tapeUnit}
        customParts={tapeSummary?.custom_parts ?? []}
        isSaving={
          createTapeSession.isPending || updateTapeSession.isPending || deleteTapeSession.isPending
        }
        onSave={async (payload) => {
          if (tapeModalState.editing) {
            await updateTapeSession.mutateAsync({
              sessionId: tapeModalState.editing.session_id,
              payload,
            });
          } else {
            await createTapeSession.mutateAsync(payload);
          }
        }}
        onDelete={
          tapeModalState.editing
            ? async (sid) => {
                await deleteTapeSession.mutateAsync(sid);
              }
            : undefined
        }
        onClose={() => setTapeModalState({ open: false, editing: null })}
      />

      {weightModalState.open && (
        <ManualWeightModal
          editing={weightModalState.editing}
          weightUnit={weightUnit}
          defaultDate={todayIso()}
          isSaving={createWeight.isPending || updateWeight.isPending || deleteWeight.isPending}
          onSave={async (payload) => {
            if (weightModalState.editing) {
              await updateWeight.mutateAsync({
                logId: weightModalState.editing.log_id,
                payload,
              });
            } else {
              await createWeight.mutateAsync(payload);
            }
          }}
          onDelete={
            weightModalState.editing
              ? async () => {
                  if (weightModalState.editing) {
                    await deleteWeight.mutateAsync(weightModalState.editing.log_id);
                  }
                }
              : undefined
          }
          onClose={() => setWeightModalState({ open: false, editing: null })}
        />
      )}

      {heightModalState.open && (
        <HeightLogModal
          editing={heightModalState.editing}
          heightUnit={heightUnit}
          defaultDate={todayIso()}
          isSaving={createHeight.isPending || updateHeight.isPending || deleteHeight.isPending}
          onSave={async (payload) => {
            if (heightModalState.editing) {
              await updateHeight.mutateAsync({
                logId: heightModalState.editing.log_id,
                payload,
              });
            } else {
              await createHeight.mutateAsync(payload);
            }
          }}
          onDelete={
            heightModalState.editing
              ? async () => {
                  if (heightModalState.editing) {
                    await deleteHeight.mutateAsync(heightModalState.editing.log_id);
                  }
                }
              : undefined
          }
          onClose={() => setHeightModalState({ open: false, editing: null })}
        />
      )}

      {scaleDetailEntry && (
        <ScaleWeighInModal
          entry={scaleDetailEntry}
          weightUnit={weightUnit}
          isSaving={updateWeight.isPending || deleteWeight.isPending}
          onSaveNotes={async (notes) => {
            await updateWeight.mutateAsync({
              logId: scaleDetailEntry.log_id,
              payload: { notes },
            });
          }}
          onDelete={async () => {
            await deleteWeight.mutateAsync(scaleDetailEntry.log_id);
          }}
          onClose={() => setScaleDetailEntry(null)}
        />
      )}
    </div>
  );
}

function SegmentalZoneCard({
  title,
  musclePct,
  muscleDelta,
  muscleRating,
  fatPct,
  fatDelta,
  fatRating,
}: {
  title: string;
  musclePct: number | null;
  muscleDelta?: string | null;
  muscleRating?: OmronRating | null;
  fatPct: number | null;
  fatDelta?: string | null;
  fatRating?: OmronRating | null;
}) {
  return (
    <div className="viz-pill rounded-xl p-3 space-y-2 text-xs">
      <div className="font-semibold text-[var(--text-primary)]">{title}</div>
      <div className="space-y-1">
        <div className="flex items-center justify-between gap-2">
          <span className="text-[var(--text-secondary)]">Skeletal Muscle</span>
          <div className="flex items-center gap-1.5 tabular-nums">
            {muscleDelta && (
              <span className="text-[11px] text-[var(--text-muted)]">{muscleDelta}</span>
            )}
            <span className="font-semibold text-[var(--text-primary)]">
              {musclePct != null ? `${musclePct.toFixed(1)}%` : "—"}
            </span>
            <OmronRatingPill rating={muscleRating} positiveHigh />
          </div>
        </div>
        <div className="h-1.5 w-full rounded-full bg-[var(--bg-surface)] overflow-hidden">
          <div
            className="h-full rounded-full bg-emerald-400"
            style={{ width: `${Math.min(100, Math.max(0, ((musclePct ?? 0) / 60) * 100))}%` }}
          />
        </div>
      </div>
      <div className="space-y-1">
        <div className="flex items-center justify-between gap-2">
          <span className="text-[var(--text-secondary)]">Body Fat</span>
          <div className="flex items-center gap-1.5 tabular-nums">
            {fatDelta && <span className="text-[11px] text-[var(--text-muted)]">{fatDelta}</span>}
            <span className="font-semibold text-[var(--text-primary)]">
              {fatPct != null ? `${fatPct.toFixed(1)}%` : "—"}
            </span>
            <OmronRatingPill rating={fatRating} />
          </div>
        </div>
        <div className="h-1.5 w-full rounded-full bg-[var(--bg-surface)] overflow-hidden">
          <div
            className="h-full rounded-full bg-amber-400"
            style={{ width: `${Math.min(100, Math.max(0, ((fatPct ?? 0) / 50) * 100))}%` }}
          />
        </div>
      </div>
    </div>
  );
}

function DerivedTile({ label, value, sub }: { label: string; value: string; sub?: string }) {
  return (
    <div className="viz-pill rounded-xl p-3 space-y-0.5">
      <div className="text-[11px] text-[var(--text-secondary)]">{label}</div>
      <div className="text-sm font-semibold tabular-nums text-[var(--text-primary)]">{value}</div>
      {sub && <div className="text-[10px] tabular-nums text-[var(--text-muted)]">{sub}</div>}
    </div>
  );
}
