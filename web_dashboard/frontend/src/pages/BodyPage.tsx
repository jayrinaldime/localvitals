import type { EChartsCoreOption } from "echarts";
import { Check, Pencil, Plus, Ruler, Scale, Trash2, X } from "lucide-react";
import { useMemo, useState } from "react";
import {
  useBodySummary,
  useCreateHeightLog,
  useCreateWeightLog,
  useDeleteHeightLog,
  useDeleteWeightLog,
  useUpdateHeightLog,
  useUpdateWeightLog,
} from "../api/client";
import type {
  BmiCategory,
  BodyHeightLogEntry,
  BodyRangePreset,
  BodyWeightLogEntry,
  UnitSystem,
} from "../api/types";
import { EChartBox } from "../components/charts/EChartBox";
import { useProfile } from "../state/profile";

type BodyRange = BodyRangePreset;

const KG_TO_LB = 2.2046226218;
const CM_TO_IN = 0.3937007874;

function todayIso(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, "0");
  const d = String(now.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

function kgToDisplay(kg: number, unit: UnitSystem): number {
  return unit === "imperial" ? Number((kg * KG_TO_LB).toFixed(1)) : Number(kg.toFixed(1));
}

function displayToKg(val: number, unit: UnitSystem): number {
  return unit === "imperial" ? Number((val / KG_TO_LB).toFixed(3)) : Number(val.toFixed(3));
}

function cmToDisplay(cm: number, unit: UnitSystem): number {
  return unit === "imperial" ? Number((cm * CM_TO_IN).toFixed(1)) : Number(cm.toFixed(1));
}

function displayToCm(val: number, unit: UnitSystem): number {
  return unit === "imperial" ? Number((val / CM_TO_IN).toFixed(2)) : Number(val.toFixed(2));
}

function formatHeightDisplay(cm: number, unit: UnitSystem): string {
  if (unit === "imperial") {
    const totalIn = cm * CM_TO_IN;
    const ft = Math.floor(totalIn / 12);
    const remIn = totalIn - ft * 12;
    return `${ft}'${remIn.toFixed(1)}" (${totalIn.toFixed(1)} in)`;
  }
  return `${cm.toFixed(1)} cm`;
}

function formatWeightDelta(deltaKg: number | null, unit: UnitSystem): string {
  if (deltaKg === null) return "—";
  const val = unit === "imperial" ? deltaKg * KG_TO_LB : deltaKg;
  const u = unit === "imperial" ? "lb" : "kg";
  const sign = val > 0 ? "+" : "";
  return `${sign}${val.toFixed(1)} ${u}`;
}

function formatHeightDelta(deltaCm: number | null, unit: UnitSystem): string {
  if (deltaCm === null) return "—";
  const val = unit === "imperial" ? deltaCm * CM_TO_IN : deltaCm;
  const u = unit === "imperial" ? "in" : "cm";
  const sign = val > 0 ? "+" : "";
  return `${sign}${val.toFixed(1)} ${u}`;
}

function bmiBadgeClass(category: BmiCategory | null): string {
  switch (category) {
    case "normal":
      return "bg-emerald-500/15 text-emerald-300 border-emerald-500/30";
    case "underweight":
      return "bg-sky-500/15 text-sky-300 border-sky-500/30";
    case "overweight":
      return "bg-amber-500/15 text-amber-300 border-amber-500/30";
    case "obese":
      return "bg-rose-500/15 text-rose-300 border-rose-500/30";
    default:
      return "bg-slate-500/15 text-slate-400 border-slate-500/30";
  }
}

export function BodyPage() {
  const { activeUser } = useProfile();
  const [range, setRange] = useState<BodyRange>("90d");
  const [showDerived, setShowDerived] = useState(false);

  const { data: summary, isLoading, error } = useBodySummary(undefined, undefined, 500, range);
  const createWeight = useCreateWeightLog();
  const updateWeight = useUpdateWeightLog();
  const deleteWeight = useDeleteWeightLog();
  const createHeight = useCreateHeightLog();
  const updateHeight = useUpdateHeightLog();
  const deleteHeight = useDeleteHeightLog();

  const unitSystem: UnitSystem = summary?.unit_system ?? activeUser?.unit_system ?? "metric";
  const weightUnit = unitSystem === "imperial" ? "lb" : "kg";
  const heightUnit = unitSystem === "imperial" ? "in" : "cm";

  // Weight quick-add form state (manual: Weight + optional BMI + Notes)
  const [wDate, setWDate] = useState(todayIso);
  const [wValue, setWValue] = useState("");
  const [wBmi, setWBmi] = useState("");
  const [wNotes, setWNotes] = useState("");
  const [wError, setWError] = useState<string | null>(null);

  // Height quick-add form state
  const [hDate, setHDate] = useState(todayIso);
  const [hValue, setHValue] = useState("");
  const [hNotes, setHNotes] = useState("");
  const [hError, setHError] = useState<string | null>(null);

  // Inline edit state for weight
  const [editWeightId, setEditWeightId] = useState<number | null>(null);
  const [editWDate, setEditWDate] = useState("");
  const [editWValue, setEditWValue] = useState("");
  const [editWFat, setEditWFat] = useState("");
  const [editWNotes, setEditWNotes] = useState("");

  // Inline edit state for height
  const [editHeightId, setEditHeightId] = useState<number | null>(null);
  const [editHDate, setEditHDate] = useState("");
  const [editHValue, setEditHValue] = useState("");
  const [editHNotes, setEditHNotes] = useState("");

  const handleAddWeight = async (e: React.FormEvent) => {
    e.preventDefault();
    setWError(null);
    const parsedVal = Number.parseFloat(wValue);
    if (!Number.isFinite(parsedVal) || parsedVal <= 0) {
      setWError(`Enter a valid weight in ${weightUnit}.`);
      return;
    }
    const kg = displayToKg(parsedVal, unitSystem);
    if (kg <= 0 || kg > 500) {
      setWError("Weight must be between 0 and 500 kg.");
      return;
    }
    const parsedBmi = wBmi.trim() ? Number.parseFloat(wBmi) : null;
    if (parsedBmi !== null && (!Number.isFinite(parsedBmi) || parsedBmi <= 0 || parsedBmi >= 100)) {
      setWError("BMI must be between 0 and 100.");
      return;
    }
    try {
      await createWeight.mutateAsync({
        local_date: wDate,
        weight_kg: kg,
        bmi: parsedBmi,
        notes: wNotes.trim(),
      });
      setWValue("");
      setWBmi("");
      setWNotes("");
    } catch (err) {
      setWError((err as Error).message);
    }
  };

  const handleAddHeight = async (e: React.FormEvent) => {
    e.preventDefault();
    setHError(null);
    const parsedVal = Number.parseFloat(hValue);
    if (!Number.isFinite(parsedVal) || parsedVal <= 0) {
      setHError(`Enter a valid height in ${heightUnit}.`);
      return;
    }
    const cm = displayToCm(parsedVal, unitSystem);
    if (cm <= 0 || cm > 300) {
      setHError("Height must be between 0 and 300 cm.");
      return;
    }
    try {
      await createHeight.mutateAsync({
        local_date: hDate,
        height_cm: cm,
        notes: hNotes.trim(),
      });
      setHValue("");
      setHNotes("");
    } catch (err) {
      setHError((err as Error).message);
    }
  };

  const startEditWeight = (entry: BodyWeightLogEntry) => {
    setEditWeightId(entry.log_id);
    setEditWDate(entry.local_date);
    setEditWValue(String(kgToDisplay(entry.weight_kg, unitSystem)));
    setEditWFat(entry.body_fat_pct !== null ? String(entry.body_fat_pct) : "");
    setEditWNotes(entry.notes);
  };

  const saveEditWeight = async (logId: number) => {
    const parsedVal = Number.parseFloat(editWValue);
    if (!Number.isFinite(parsedVal) || parsedVal <= 0) return;
    const parsedFat = editWFat.trim() ? Number.parseFloat(editWFat) : null;
    await updateWeight.mutateAsync({
      logId,
      payload: {
        local_date: editWDate,
        weight_kg: displayToKg(parsedVal, unitSystem),
        body_fat_pct: parsedFat,
        notes: editWNotes.trim(),
      },
    });
    setEditWeightId(null);
  };

  const startEditHeight = (entry: BodyHeightLogEntry) => {
    setEditHeightId(entry.log_id);
    setEditHDate(entry.local_date);
    setEditHValue(String(cmToDisplay(entry.height_cm, unitSystem)));
    setEditHNotes(entry.notes);
  };

  const saveEditHeight = async (logId: number) => {
    const parsedVal = Number.parseFloat(editHValue);
    if (!Number.isFinite(parsedVal) || parsedVal <= 0) return;
    await updateHeight.mutateAsync({
      logId,
      payload: {
        local_date: editHDate,
        height_cm: displayToCm(parsedVal, unitSystem),
        notes: editHNotes.trim(),
      },
    });
    setEditHeightId(null);
  };

  const weightChartOption = useMemo<EChartsCoreOption>(() => {
    const pts = summary?.weight_trend ?? [];
    const dates = pts.map((p) => p.local_date);
    const rawVals = pts.map((p) => kgToDisplay(p.weight_kg, unitSystem));
    const avgVals = pts.map((p) =>
      p.rolling_7d_avg_kg !== null ? kgToDisplay(p.rolling_7d_avg_kg, unitSystem) : null,
    );
    return {
      tooltip: {
        trigger: "axis",
        backgroundColor: "#0f172a",
        borderColor: "rgba(148,163,184,0.2)",
        textStyle: { color: "#f8fafc", fontSize: 12 },
      },
      legend: {
        top: 0,
        right: 8,
        textStyle: { color: "#94a3b8", fontSize: 11 },
      },
      grid: { top: 30, right: 18, bottom: 28, left: 48 },
      xAxis: {
        type: "category",
        data: dates,
        axisLine: { lineStyle: { color: "rgba(148,163,184,0.2)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      yAxis: {
        type: "value",
        scale: true,
        name: weightUnit,
        nameTextStyle: { color: "#94a3b8", fontSize: 11 },
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.1)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      series: [
        {
          name: `Weight (${weightUnit})`,
          type: "line",
          data: rawVals,
          symbol: "circle",
          symbolSize: 6,
          smooth: 0.2,
          itemStyle: { color: "#38bdf8" },
          lineStyle: { color: "#38bdf8", width: 2 },
          areaStyle: {
            color: {
              type: "linear",
              x: 0,
              y: 0,
              x2: 0,
              y2: 1,
              colorStops: [
                { offset: 0, color: "rgba(56,189,248,0.24)" },
                { offset: 1, color: "rgba(56,189,248,0.0)" },
              ],
            },
          },
        },
        {
          name: "7D Avg",
          type: "line",
          data: avgVals,
          symbol: "none",
          smooth: 0.3,
          itemStyle: { color: "#a78bfa" },
          lineStyle: { color: "#a78bfa", width: 2, type: "dashed" },
        },
      ],
    };
  }, [summary?.weight_trend, unitSystem, weightUnit]);

  const heightChartOption = useMemo<EChartsCoreOption>(() => {
    const pts = summary?.height_trend ?? [];
    const dates = pts.map((p) => p.local_date);
    const vals = pts.map((p) => cmToDisplay(p.height_cm, unitSystem));
    return {
      tooltip: {
        trigger: "axis",
        backgroundColor: "#0f172a",
        borderColor: "rgba(148,163,184,0.2)",
        textStyle: { color: "#f8fafc", fontSize: 12 },
      },
      grid: { top: 24, right: 18, bottom: 28, left: 48 },
      xAxis: {
        type: "category",
        data: dates,
        axisLine: { lineStyle: { color: "rgba(148,163,184,0.2)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      yAxis: {
        type: "value",
        scale: true,
        name: heightUnit,
        nameTextStyle: { color: "#94a3b8", fontSize: 11 },
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.1)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      series: [
        {
          name: `Height (${heightUnit})`,
          type: "line",
          data: vals,
          symbol: "circle",
          symbolSize: 7,
          smooth: 0.15,
          itemStyle: { color: "#34d399" },
          lineStyle: { color: "#34d399", width: 2.5 },
          areaStyle: {
            color: {
              type: "linear",
              x: 0,
              y: 0,
              x2: 0,
              y2: 1,
              colorStops: [
                { offset: 0, color: "rgba(52,211,153,0.22)" },
                { offset: 1, color: "rgba(52,211,153,0.0)" },
              ],
            },
          },
        },
      ],
    };
  }, [summary?.height_trend, unitSystem, heightUnit]);

  const effectiveHeightCm = summary?.latest_height?.height_cm ?? summary?.profile_height_cm ?? null;

  return (
    <div className="space-y-6">
      {/* Header + Range selector */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-lg font-semibold flex items-center gap-2">
            <Scale className="w-5 h-5 text-sky-400" />
            Body Weight &amp; Height
          </h1>
          <p className="text-xs text-slate-400 mt-0.5">
            Track dated body weight and height entries for{" "}
            <span className="text-slate-200 font-medium">
              {activeUser?.display_name ?? "this profile"}
            </span>{" "}
            ({unitSystem === "imperial" ? "Imperial: lb / in" : "Metric: kg / cm"}).
          </p>
        </div>

        <div className="flex items-center gap-1 p-1 rounded-xl viz-pill">
          {(["1d", "30d", "90d", "1y", "all"] as BodyRange[]).map((r) => (
            <button
              key={r}
              type="button"
              onClick={() => setRange(r)}
              className={`px-2.5 py-1 rounded-lg text-xs font-medium cursor-pointer transition-colors ${
                range === r
                  ? "bg-sky-500/20 text-sky-300 border border-sky-500/30"
                  : "text-slate-400 hover:text-slate-200"
              }`}
            >
              {r === "all" ? "All" : r.toUpperCase()}
            </button>
          ))}
        </div>
      </div>

      {error && (
        <div className="viz-card p-4 border-rose-500/30 text-xs text-rose-300">
          Failed to load body metrics: {(error as Error).message}
        </div>
      )}

      {/* KPI Strip */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
        <div className="viz-card p-4 space-y-1">
          <div className="flex items-center justify-between text-xs text-slate-400">
            <span>Latest Weight</span>
            <Scale className="w-4 h-4 text-sky-400" />
          </div>
          <div className="text-2xl font-semibold tabular-nums">
            {summary?.latest_weight
              ? `${kgToDisplay(summary.latest_weight.weight_kg, unitSystem)} ${weightUnit}`
              : "—"}
          </div>
          <div className="text-[11px] text-slate-400 flex items-center justify-between">
            <span>{summary?.latest_weight?.local_date ?? "No logs yet"}</span>
            {summary?.weight_delta_30d_kg !== null &&
              summary?.weight_delta_30d_kg !== undefined && (
                <span className="text-slate-300">
                  30d: {formatWeightDelta(summary.weight_delta_30d_kg, unitSystem)}
                </span>
              )}
          </div>
        </div>

        <div className="viz-card p-4 space-y-1">
          <div className="flex items-center justify-between text-xs text-slate-400">
            <span>Latest Height</span>
            <Ruler className="w-4 h-4 text-emerald-400" />
          </div>
          <div className="text-2xl font-semibold tabular-nums">
            {effectiveHeightCm !== null ? formatHeightDisplay(effectiveHeightCm, unitSystem) : "—"}
          </div>
          <div className="text-[11px] text-slate-400 flex items-center justify-between">
            <span>{summary?.latest_height?.local_date ?? "No logs yet"}</span>
            {summary?.height_delta_total_cm !== null &&
              summary?.height_delta_total_cm !== undefined && (
                <span className="text-emerald-300">
                  Total: {formatHeightDelta(summary.height_delta_total_cm, unitSystem)}
                </span>
              )}
          </div>
        </div>

        <div className="viz-card p-4 space-y-1">
          <div className="flex items-center justify-between text-xs text-slate-400">
            <span>BMI</span>
            {summary?.bmi_category && (
              <span
                className={`px-2 py-0.5 rounded-full text-[10px] font-medium border capitalize ${bmiBadgeClass(
                  summary.bmi_category,
                )}`}
              >
                {summary.bmi_category}
              </span>
            )}
          </div>
          <div className="text-2xl font-semibold tabular-nums">
            {summary?.bmi !== null && summary?.bmi !== undefined ? summary.bmi.toFixed(1) : "—"}
          </div>
          <div className="text-[11px] text-slate-400">
            {summary?.bmi !== null && summary?.bmi !== undefined
              ? "Derived from latest weight & height"
              : "Log both weight & height to calculate"}
          </div>
        </div>

        <div className="viz-card p-4 space-y-1">
          <div className="flex items-center justify-between text-xs text-slate-400">
            <span>Logged Entries</span>
          </div>
          <div className="text-2xl font-semibold tabular-nums">
            {(summary?.weight_count ?? 0) + (summary?.height_count ?? 0)}
          </div>
          <div className="text-[11px] text-slate-400">
            {summary?.weight_count ?? 0} weight · {summary?.height_count ?? 0} height
          </div>
        </div>
      </div>

      {/* Period Weight Stats & Scale Body Composition */}
      {(summary?.weight_stats?.count ?? 0) > 0 && (
        <div className="viz-card p-4 space-y-2">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-xs font-semibold uppercase tracking-wide text-slate-400">
              Period Weight Statistics ({range.toUpperCase()})
            </h2>
            {summary?.period_deltas?.weight_delta_kg !== null &&
              summary?.period_deltas?.weight_delta_kg !== undefined && (
                <span className="text-xs text-sky-300">
                  Change: {formatWeightDelta(summary.period_deltas.weight_delta_kg, unitSystem)} (
                  {summary.period_deltas.start_date} → {summary.period_deltas.end_date})
                </span>
              )}
          </div>
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
            <div className="rounded-lg bg-slate-900/60 p-2.5">
              <div className="text-slate-400">Min</div>
              <div className="text-base font-semibold tabular-nums">
                {summary?.weight_stats?.min_kg != null
                  ? `${kgToDisplay(summary.weight_stats.min_kg, unitSystem)} ${weightUnit}`
                  : "—"}
              </div>
            </div>
            <div className="rounded-lg bg-slate-900/60 p-2.5">
              <div className="text-slate-400">Max</div>
              <div className="text-base font-semibold tabular-nums">
                {summary?.weight_stats?.max_kg != null
                  ? `${kgToDisplay(summary.weight_stats.max_kg, unitSystem)} ${weightUnit}`
                  : "—"}
              </div>
            </div>
            <div className="rounded-lg bg-slate-900/60 p-2.5">
              <div className="text-slate-400">Mean</div>
              <div className="text-base font-semibold tabular-nums">
                {summary?.weight_stats?.mean_kg != null
                  ? `${kgToDisplay(summary.weight_stats.mean_kg, unitSystem)} ${weightUnit}`
                  : "—"}
              </div>
            </div>
            <div className="rounded-lg bg-slate-900/60 p-2.5">
              <div className="text-slate-400">Median</div>
              <div className="text-base font-semibold tabular-nums">
                {summary?.weight_stats?.median_kg != null
                  ? `${kgToDisplay(summary.weight_stats.median_kg, unitSystem)} ${weightUnit}`
                  : "—"}
              </div>
            </div>
          </div>
        </div>
      )}

      {summary?.composition && (
        <div className="viz-card p-4 space-y-3">
          <div className="flex items-center justify-between">
            <h2 className="text-xs font-semibold uppercase tracking-wide text-slate-400">
              Latest Scale Body Composition
            </h2>
            {summary.derived && (
              <button
                type="button"
                onClick={() => setShowDerived((v) => !v)}
                className="text-xs text-sky-400 hover:text-sky-300 cursor-pointer"
              >
                {showDerived ? "Hide 9 Derived Metrics" : "Show 9 Derived Metrics"}
              </button>
            )}
          </div>
          <div className="grid grid-cols-2 sm:grid-cols-5 gap-3 text-xs">
            <div className="rounded-lg bg-slate-900/60 p-2.5">
              <div className="text-slate-400">Body Fat</div>
              <div className="text-base font-semibold tabular-nums">
                {summary.latest_weight?.body_fat_pct != null
                  ? `${summary.latest_weight.body_fat_pct.toFixed(1)}%`
                  : "—"}
              </div>
            </div>
            <div className="rounded-lg bg-slate-900/60 p-2.5">
              <div className="text-slate-400">Skeletal Muscle</div>
              <div className="text-base font-semibold tabular-nums">
                {summary.composition.skeletal_muscle_pct != null
                  ? `${summary.composition.skeletal_muscle_pct.toFixed(1)}%`
                  : "—"}
              </div>
            </div>
            <div className="rounded-lg bg-slate-900/60 p-2.5">
              <div className="text-slate-400">Visceral Fat</div>
              <div className="text-base font-semibold tabular-nums">
                {summary.composition.visceral_fat_level != null
                  ? summary.composition.visceral_fat_level.toFixed(1)
                  : "—"}
              </div>
            </div>
            <div className="rounded-lg bg-slate-900/60 p-2.5">
              <div className="text-slate-400">BMR</div>
              <div className="text-base font-semibold tabular-nums">
                {summary.composition.bmr_kcal != null ? `${summary.composition.bmr_kcal} kcal` : "—"}
              </div>
            </div>
            <div className="rounded-lg bg-slate-900/60 p-2.5">
              <div className="text-slate-400">Body Age</div>
              <div className="text-base font-semibold tabular-nums">
                {summary.composition.body_age_years != null
                  ? `${summary.composition.body_age_years} yr`
                  : "—"}
              </div>
            </div>
          </div>
          {showDerived && summary.derived && (
            <div className="grid grid-cols-2 sm:grid-cols-5 gap-2 border-t border-white/10 pt-3 text-xs">
              <div>Fat Mass: {summary.derived.fat_mass_kg ?? "—"} kg</div>
              <div>Lean Mass: {summary.derived.lean_mass_kg ?? "—"} kg</div>
              <div>Muscle Mass: {summary.derived.skeletal_muscle_mass_kg ?? "—"} kg</div>
              <div>FFMI: {summary.derived.ffmi ?? "—"}</div>
              <div>FMI: {summary.derived.fmi ?? "—"}</div>
              <div>Muscle/Fat: {summary.derived.muscle_to_fat_ratio ?? "—"}</div>
              <div>Subcut. Mass: {summary.derived.subcutaneous_fat_mass_kg ?? "—"} kg</div>
              <div>Internal Mass: {summary.derived.internal_fat_mass_kg ?? "—"} kg</div>
              <div>Internal %: {summary.derived.internal_fat_pct ?? "—"}%</div>
            </div>
          )}
        </div>
      )}

      {/* Charts */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div className="viz-card p-4 space-y-2">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold">Weight Trend</h2>
            <span className="text-[11px] text-slate-400">
              {summary?.weight_trend.length ?? 0} days
            </span>
          </div>
          {isLoading ? (
            <div className="h-[240px] flex items-center justify-center text-xs text-slate-400">
              Loading weight trend…
            </div>
          ) : (summary?.weight_trend.length ?? 0) > 0 ? (
            <EChartBox option={weightChartOption} height={240} />
          ) : (
            <div className="h-[240px] flex items-center justify-center text-xs text-slate-500">
              Add a weight entry below to visualize your weight trend.
            </div>
          )}
        </div>

        <div className="viz-card p-4 space-y-2">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold">Height History</h2>
            <span className="text-[11px] text-slate-400">
              {summary?.height_trend.length ?? 0} days
            </span>
          </div>
          {isLoading ? (
            <div className="h-[240px] flex items-center justify-center text-xs text-slate-400">
              Loading height history…
            </div>
          ) : (summary?.height_trend.length ?? 0) > 0 ? (
            <EChartBox option={heightChartOption} height={240} />
          ) : (
            <div className="h-[240px] flex items-center justify-center text-xs text-slate-500">
              Add a height entry below to track height over time.
            </div>
          )}
        </div>
      </div>

      {/* Entry Forms & History Lists */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {/* Weight Card */}
        <section className="viz-card p-4 space-y-4">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold flex items-center gap-2">
              <Scale className="w-4 h-4 text-sky-400" />
              Log Body Weight
            </h2>
            <span className="text-[11px] text-slate-400">
              Stored in kg · Displayed in {weightUnit}
            </span>
          </div>

          <form onSubmit={(e) => void handleAddWeight(e)} className="space-y-3">
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
              <label className="block text-xs">
                <span className="text-slate-400">Date</span>
                <input
                  type="date"
                  required
                  value={wDate}
                  onChange={(e) => setWDate(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                />
              </label>

              <label className="block text-xs">
                <span className="text-slate-400">Weight ({weightUnit}) *</span>
                <input
                  type="number"
                  step="0.1"
                  min="0.1"
                  required
                  placeholder={unitSystem === "imperial" ? "155.0" : "70.5"}
                  value={wValue}
                  onChange={(e) => setWValue(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                />
              </label>

              <label className="block text-xs">
                <span className="text-slate-400">BMI (opt.)</span>
                <input
                  type="number"
                  step="0.1"
                  min="1"
                  max="99"
                  placeholder="22.5"
                  value={wBmi}
                  onChange={(e) => setWBmi(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                />
              </label>
            </div>

            <div className="flex gap-2">
              <input
                type="text"
                value={wNotes}
                onChange={(e) => setWNotes(e.target.value)}
                placeholder="Optional note (e.g., morning fasted)"
                className="flex-1 rounded-lg px-2.5 py-1.5 text-xs viz-pill"
              />
              <button
                type="submit"
                disabled={createWeight.isPending}
                className="flex items-center gap-1.5 px-3.5 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/35 cursor-pointer disabled:opacity-50"
              >
                <Plus className="w-3.5 h-3.5" />
                {createWeight.isPending ? "Saving…" : "Add"}
              </button>
            </div>
            {wError && <p className="text-xs text-rose-400">{wError}</p>}
          </form>

          {/* Weight History */}
          <div className="border-t border-slate-800/70 pt-3 space-y-2 max-h-[340px] overflow-y-auto">
            {(summary?.weight_logs ?? []).length === 0 ? (
              <p className="text-xs text-slate-500 py-4 text-center">
                No weight logs in this range.
              </p>
            ) : (
              (summary?.weight_logs ?? []).map((entry) => (
                <div
                  key={entry.log_id}
                  className="rounded-lg px-3 py-2 bg-slate-900/40 border border-slate-800/60 flex items-center justify-between gap-2 text-xs"
                >
                  {editWeightId === entry.log_id ? (
                    <div className="flex-1 flex flex-wrap items-center gap-2">
                      <input
                        type="date"
                        value={editWDate}
                        onChange={(e) => setEditWDate(e.target.value)}
                        className="rounded px-2 py-1 text-xs viz-pill"
                      />
                      <input
                        type="number"
                        step="0.1"
                        value={editWValue}
                        onChange={(e) => setEditWValue(e.target.value)}
                        className="w-20 rounded px-2 py-1 text-xs viz-pill"
                      />
                      <input
                        type="number"
                        step="0.1"
                        placeholder="BF%"
                        value={editWFat}
                        onChange={(e) => setEditWFat(e.target.value)}
                        className="w-16 rounded px-2 py-1 text-xs viz-pill"
                      />
                      <input
                        type="text"
                        placeholder="Note"
                        value={editWNotes}
                        onChange={(e) => setEditWNotes(e.target.value)}
                        className="flex-1 min-w-[100px] rounded px-2 py-1 text-xs viz-pill"
                      />
                      <button
                        type="button"
                        aria-label="Save weight edit"
                        onClick={() => void saveEditWeight(entry.log_id)}
                        className="p-1 text-emerald-400 hover:text-emerald-300 cursor-pointer"
                      >
                        <Check className="w-4 h-4" />
                      </button>
                      <button
                        type="button"
                        aria-label="Cancel weight edit"
                        onClick={() => setEditWeightId(null)}
                        className="p-1 text-slate-400 hover:text-slate-200 cursor-pointer"
                      >
                        <X className="w-4 h-4" />
                      </button>
                    </div>
                  ) : (
                    <>
                      <div className="min-w-0">
                        <div className="flex items-center gap-2">
                          <span className="font-mono text-slate-400">{entry.local_date}</span>
                          <span className="font-semibold text-slate-100 tabular-nums">
                            {kgToDisplay(entry.weight_kg, unitSystem)} {weightUnit}
                          </span>
                          {entry.body_fat_pct !== null && (
                            <span className="text-[11px] text-slate-400 tabular-nums">
                              · {entry.body_fat_pct.toFixed(1)}% BF
                            </span>
                          )}
                        </div>
                        {entry.notes && (
                          <p className="text-[11px] text-slate-400 truncate mt-0.5">
                            {entry.notes}
                          </p>
                        )}
                      </div>
                      <div className="flex items-center gap-1 shrink-0">
                        <button
                          type="button"
                          aria-label="Edit weight entry"
                          onClick={() => startEditWeight(entry)}
                          className="p-1 text-slate-400 hover:text-sky-300 cursor-pointer"
                        >
                          <Pencil className="w-3.5 h-3.5" />
                        </button>
                        <button
                          type="button"
                          aria-label="Delete weight entry"
                          onClick={() => void deleteWeight.mutateAsync(entry.log_id)}
                          className="p-1 text-slate-400 hover:text-rose-400 cursor-pointer"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </>
                  )}
                </div>
              ))
            )}
          </div>
        </section>

        {/* Height Card */}
        <section className="viz-card p-4 space-y-4">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold flex items-center gap-2">
              <Ruler className="w-4 h-4 text-emerald-400" />
              Log Body Height
            </h2>
            <span className="text-[11px] text-slate-400">Stored in cm · Syncs to profile</span>
          </div>

          <form onSubmit={(e) => void handleAddHeight(e)} className="space-y-3">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              <label className="block text-xs">
                <span className="text-slate-400">Date</span>
                <input
                  type="date"
                  required
                  value={hDate}
                  onChange={(e) => setHDate(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                />
              </label>

              <label className="block text-xs">
                <span className="text-slate-400">Height ({heightUnit}) *</span>
                <input
                  type="number"
                  step="0.1"
                  min="1"
                  required
                  placeholder={unitSystem === "imperial" ? "69.0" : "175.0"}
                  value={hValue}
                  onChange={(e) => setHValue(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                />
              </label>
            </div>

            <div className="flex gap-2">
              <input
                type="text"
                value={hNotes}
                onChange={(e) => setHNotes(e.target.value)}
                placeholder="Optional note (e.g., annual checkup)"
                className="flex-1 rounded-lg px-2.5 py-1.5 text-xs viz-pill"
              />
              <button
                type="submit"
                disabled={createHeight.isPending}
                className="flex items-center gap-1.5 px-3.5 py-1.5 rounded-lg text-xs font-semibold bg-emerald-500/20 text-emerald-300 hover:bg-emerald-500/30 border border-emerald-500/35 cursor-pointer disabled:opacity-50"
              >
                <Plus className="w-3.5 h-3.5" />
                {createHeight.isPending ? "Saving…" : "Add"}
              </button>
            </div>
            {hError && <p className="text-xs text-rose-400">{hError}</p>}
          </form>

          {/* Height History */}
          <div className="border-t border-slate-800/70 pt-3 space-y-2 max-h-[340px] overflow-y-auto">
            {(summary?.height_logs ?? []).length === 0 ? (
              <p className="text-xs text-slate-500 py-4 text-center">
                No height logs in this range.
              </p>
            ) : (
              (summary?.height_logs ?? []).map((entry) => (
                <div
                  key={entry.log_id}
                  className="rounded-lg px-3 py-2 bg-slate-900/40 border border-slate-800/60 flex items-center justify-between gap-2 text-xs"
                >
                  {editHeightId === entry.log_id ? (
                    <div className="flex-1 flex flex-wrap items-center gap-2">
                      <input
                        type="date"
                        value={editHDate}
                        onChange={(e) => setEditHDate(e.target.value)}
                        className="rounded px-2 py-1 text-xs viz-pill"
                      />
                      <input
                        type="number"
                        step="0.1"
                        value={editHValue}
                        onChange={(e) => setEditHValue(e.target.value)}
                        className="w-24 rounded px-2 py-1 text-xs viz-pill"
                      />
                      <input
                        type="text"
                        placeholder="Note"
                        value={editHNotes}
                        onChange={(e) => setEditHNotes(e.target.value)}
                        className="flex-1 min-w-[100px] rounded px-2 py-1 text-xs viz-pill"
                      />
                      <button
                        type="button"
                        aria-label="Save height edit"
                        onClick={() => void saveEditHeight(entry.log_id)}
                        className="p-1 text-emerald-400 hover:text-emerald-300 cursor-pointer"
                      >
                        <Check className="w-4 h-4" />
                      </button>
                      <button
                        type="button"
                        aria-label="Cancel height edit"
                        onClick={() => setEditHeightId(null)}
                        className="p-1 text-slate-400 hover:text-slate-200 cursor-pointer"
                      >
                        <X className="w-4 h-4" />
                      </button>
                    </div>
                  ) : (
                    <>
                      <div className="min-w-0">
                        <div className="flex items-center gap-2">
                          <span className="font-mono text-slate-400">{entry.local_date}</span>
                          <span className="font-semibold text-slate-100 tabular-nums">
                            {formatHeightDisplay(entry.height_cm, unitSystem)}
                          </span>
                        </div>
                        {entry.notes && (
                          <p className="text-[11px] text-slate-400 truncate mt-0.5">
                            {entry.notes}
                          </p>
                        )}
                      </div>
                      <div className="flex items-center gap-1 shrink-0">
                        <button
                          type="button"
                          aria-label="Edit height entry"
                          onClick={() => startEditHeight(entry)}
                          className="p-1 text-slate-400 hover:text-emerald-300 cursor-pointer"
                        >
                          <Pencil className="w-3.5 h-3.5" />
                        </button>
                        <button
                          type="button"
                          aria-label="Delete height entry"
                          onClick={() => void deleteHeight.mutateAsync(entry.log_id)}
                          className="p-1 text-slate-400 hover:text-rose-400 cursor-pointer"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </>
                  )}
                </div>
              ))
            )}
          </div>
        </section>
      </div>
    </div>
  );
}
