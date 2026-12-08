import type { EChartsCoreOption } from "echarts";
import {
  Check,
  ChevronLeft,
  ChevronRight,
  Copy,
  Droplets,
  Flame,
  MapPin,
  Pencil,
  Plus,
  Settings2,
  Trash2,
  Utensils,
  Wine,
  X,
} from "lucide-react";
import { useMemo, useState } from "react";
import {
  mealPhotoImageUrl,
  useCopyYesterdayMeals,
  useCreateMealEntry,
  useCreateWaterLog,
  useDeleteMealEntry,
  useDeleteMealPhoto,
  useDietDay,
  useDietFoods,
  useDietRange,
  useMeta,
  useTodayDashboard,
  useUpdateMealEntry,
  useUpsertDietGoals,
} from "../api/client";
import type { MealEntryDto, MealType } from "../api/types";
import { EChartBox } from "../components/charts/EChartBox";
import { FoodLibrarySection } from "../components/diet/FoodLibrarySection";
import { GoalSettingsModal } from "../components/diet/GoalSettingsModal";
import { usePreferences } from "../state/preferences";
import { useProfile } from "../state/profile";
import { shiftIsoDate } from "../state/timeframe";
import {
  FOOD_SOURCE_LABELS,
  GOAL_TYPE_LABELS,
  MEAL_TYPE_LABELS,
  buildTimelineMealPins,
  classifyDayIntakeColor,
  formatMealPinTooltipHtml,
  goalPolarityBadgeClass,
} from "../utils/dietCharts";
import { formatFullDate } from "../utils/format";

type DietTimeframe = "today" | "7d" | "30d" | "90d";

const DIET_TIMEFRAMES: Array<{ id: DietTimeframe; label: string }> = [
  { id: "today", label: "Today" },
  { id: "7d", label: "7D" },
  { id: "30d", label: "30D" },
  { id: "90d", label: "90D" },
];

const KG_TO_LB = 2.2046226218;

function buildSlots5m(): string[] {
  return Array.from({ length: 288 }, (_, i) => {
    const m = i * 5;
    return `${String(Math.floor(m / 60)).padStart(2, "0")}:${String(m % 60).padStart(2, "0")}`;
  });
}

const SLOTS_5M = buildSlots5m();

function formatTimeHm(tsUtc: number): string {
  const d = new Date(tsUtc * 1000);
  return `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
}

function formatWeight(kg: number | null, units: "metric" | "imperial"): string {
  if (kg === null) return "—";
  if (units === "imperial") return `${(kg * KG_TO_LB).toFixed(1)} lb`;
  return `${kg.toFixed(1)} kg`;
}

function formatWeightDelta(deltaKg: number | null, units: "metric" | "imperial"): string {
  if (deltaKg === null) return "—";
  const val = units === "imperial" ? deltaKg * KG_TO_LB : deltaKg;
  const u = units === "imperial" ? "lb" : "kg";
  const sign = val > 0 ? "+" : "";
  return `${sign}${val.toFixed(2)} ${u}/wk`;
}

export function DietPage() {
  const { data: meta } = useMeta();
  const { prefs } = usePreferences();
  const { activeUserId } = useProfile();
  const todayIso = useMemo(() => new Date().toISOString().slice(0, 10), []);
  const [anchorDate, setAnchorDate] = useState<string>(todayIso);
  const [timeframe, setTimeframe] = useState<DietTimeframe>("today");
  const [goalsOpen, setGoalsOpen] = useState(false);

  // Add / Edit meal entry draft state (protected from background auto-refresh)
  const [addingMeal, setAddingMeal] = useState(false);
  const [mealType, setMealType] = useState<MealType>("lunch");
  const [selectedFoodId, setSelectedFoodId] = useState<string>("");
  const [mealName, setMealName] = useState("");
  const [mealServing, setMealServing] = useState("1 serving");
  const [mealKcal, setMealKcal] = useState("");
  const [mealProtein, setMealProtein] = useState("");
  const [mealCarbs, setMealCarbs] = useState("");
  const [mealFat, setMealFat] = useState("");
  const [mealAlcoholKcal, setMealAlcoholKcal] = useState("");

  const [editingEntryId, setEditingEntryId] = useState<number | null>(null);
  const [editMealType, setEditMealType] = useState<MealType>("lunch");
  const [editName, setEditName] = useState("");
  const [editKcal, setEditKcal] = useState("");
  const [editProtein, setEditProtein] = useState("");
  const [editCarbs, setEditCarbs] = useState("");
  const [editFat, setEditFat] = useState("");

  const rangeDays =
    timeframe === "today" ? 7 : timeframe === "7d" ? 7 : timeframe === "30d" ? 30 : 90;
  const rangeFrom = useMemo(
    () => shiftIsoDate(anchorDate, -(rangeDays - 1)),
    [anchorDate, rangeDays],
  );

  const dayQuery = useDietDay(anchorDate);
  const rangeQuery = useDietRange(rangeFrom, anchorDate);
  const todayTelemetryQuery = useTodayDashboard(anchorDate, prefs.stepGoal);
  const foodsQuery = useDietFoods(undefined, false, 100);

  const upsertGoals = useUpsertDietGoals();
  const createMeal = useCreateMealEntry();
  const updateMeal = useUpdateMealEntry();
  const deleteMeal = useDeleteMealEntry();
  const deleteMealPhoto = useDeleteMealPhoto();
  const [photoViewerEntryId, setPhotoViewerEntryId] = useState<number | null>(null);
  const [photoViewerIndex, setPhotoViewerIndex] = useState(0);
  const copyYesterday = useCopyYesterdayMeals();
  const createWater = useCreateWaterLog();

  const day = dayQuery.data;
  const range = rangeQuery.data;
  const telemetry = todayTelemetryQuery.data;
  const stepDays = timeframe === "today" ? 1 : rangeDays;

  const calorieChartOption = useMemo<EChartsCoreOption>(() => {
    const points = range?.days ?? [];
    const goalType = day?.goal.goal_type ?? "maintenance";
    const fallbackTarget = day?.goal.target_kcal ?? null;
    const dates = points.map((d) => d.local_date.slice(5));
    const bars = points.map((d) => {
      const target = d.target_kcal ?? fallbackTarget;
      return {
        value: Math.round(d.kcal),
        itemStyle: {
          color: classifyDayIntakeColor(d.kcal, target, goalType),
          borderRadius: [4, 4, 0, 0],
        },
      };
    });

    return {
      animation: false,
      grid: { left: 48, right: 16, top: 20, bottom: 28 },
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
        formatter: (params: unknown) => {
          const list = Array.isArray(params) ? params : [];
          const idx = (list[0] as { dataIndex?: number } | undefined)?.dataIndex;
          if (idx === undefined || !points[idx]) return "";
          const pt = points[idx];
          const target = pt.target_kcal ?? fallbackTarget;
          return [
            `<div style="font-weight:600;margin-bottom:3px">${pt.local_date}</div>`,
            `<div>Intake: <b>${Math.round(pt.kcal)} kcal</b></div>`,
            target ? `<div>Target: <b>${Math.round(target)} kcal</b></div>` : "",
            `<div>P ${Math.round(pt.protein_g)}g · C ${Math.round(pt.carbs_g)}g · F ${Math.round(pt.fat_g)}g</div>`,
          ].join("");
        },
      },
      xAxis: {
        type: "category",
        data: dates,
        axisLine: { lineStyle: { color: "rgba(148,163,184,0.2)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      yAxis: {
        type: "value",
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      series: [
        {
          name: "Intake (kcal)",
          type: "bar",
          barMaxWidth: 28,
          data: bars,
          markLine: fallbackTarget
            ? {
                silent: true,
                symbol: "none",
                lineStyle: { color: "#94a3b8", type: "dashed", opacity: 0.7 },
                label: {
                  formatter: `Target ${Math.round(fallbackTarget)}`,
                  color: "#94a3b8",
                  fontSize: 10,
                },
                data: [{ yAxis: fallbackTarget }],
              }
            : undefined,
        },
      ],
    };
  }, [day?.goal.goal_type, day?.goal.target_kcal, range?.days]);

  const macroTrendOption = useMemo<EChartsCoreOption>(() => {
    const points = range?.days ?? [];
    return {
      animation: false,
      grid: { left: 48, right: 16, top: 24, bottom: 28 },
      legend: {
        top: 0,
        right: 8,
        textStyle: { color: "#94a3b8", fontSize: 11 },
        itemWidth: 10,
        itemHeight: 8,
      },
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      xAxis: {
        type: "category",
        data: points.map((d) => d.local_date.slice(5)),
        axisLine: { lineStyle: { color: "rgba(148,163,184,0.2)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      yAxis: {
        type: "value",
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, formatter: "{value}g" },
      },
      series: [
        {
          name: "Protein",
          type: "line",
          smooth: 0.2,
          showSymbol: false,
          lineStyle: { color: "#34d399", width: 2 },
          itemStyle: { color: "#34d399" },
          data: points.map((d) => Math.round(d.protein_g)),
        },
        {
          name: "Carbs",
          type: "line",
          smooth: 0.2,
          showSymbol: false,
          lineStyle: { color: "#38bdf8", width: 2 },
          itemStyle: { color: "#38bdf8" },
          data: points.map((d) => Math.round(d.carbs_g)),
        },
        {
          name: "Fat",
          type: "line",
          smooth: 0.2,
          showSymbol: false,
          lineStyle: { color: "#fbbf24", width: 2 },
          itemStyle: { color: "#fbbf24" },
          data: points.map((d) => Math.round(d.fat_g)),
        },
      ],
    };
  }, [range?.days]);

  const mealTimelineOption = useMemo<EChartsCoreOption>(() => {
    const hrArr: Array<number | null> = Array(288).fill(null);
    for (const p of telemetry?.heart_rate ?? []) {
      hrArr[p.slot_index] = p.bpm;
    }
    const pins = buildTimelineMealPins(day?.meal_markers ?? []);
    const pinBySlot = new Map(pins.map((p) => [p.slotIndex, p]));
    const markLineData = pins.map((pin) => ({
      xAxis: SLOTS_5M[pin.slotIndex],
      lineStyle: { color: "#38bdf8", type: "dashed", width: 1.5, opacity: 0.8 },
      label: {
        formatter: pin.pinLabel,
        color: "#38bdf8",
        fontSize: 10,
        position: "insideEndTop",
        backgroundColor: "rgba(17, 22, 34, 0.85)",
        padding: [2, 4],
        borderRadius: 4,
      },
    }));

    return {
      animation: false,
      grid: { left: 46, right: 16, top: 24, bottom: 28 },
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
          const lines = [`<div style="font-weight:600;margin-bottom:2px">${SLOTS_5M[idx]}</div>`];
          if (first?.value !== null && first?.value !== undefined) {
            lines.push(`<div>Heart Rate: <b>${first.value} bpm</b></div>`);
          }
          const pin = pinBySlot.get(idx);
          if (pin) lines.push(formatMealPinTooltipHtml(pin));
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
          name: "Heart Rate",
          type: "line",
          data: hrArr,
          showSymbol: false,
          connectNulls: false,
          smooth: 0.2,
          lineStyle: { color: "#fb7185", width: 2 },
          areaStyle: { color: "rgba(251, 113, 133, 0.14)" },
          markLine:
            markLineData.length > 0
              ? { silent: true, symbol: "none", data: markLineData }
              : undefined,
        },
      ],
    };
  }, [day?.meal_markers, telemetry?.heart_rate]);

  const toggleEatback = () => {
    if (!day) return;
    const nextPct = day.goal.workout_eatback_pct === 0 ? 50 : 0;
    upsertGoals.mutate({
      goal_type: day.goal.goal_type,
      target_rate_kg_per_week: day.goal.target_rate_kg_per_week,
      target_body_fat_pct: day.goal.target_body_fat_pct,
      target_kcal: day.goal.target_kcal,
      target_protein_g: day.goal.target_protein_g,
      target_carbs_g: day.goal.target_carbs_g,
      target_fat_g: day.goal.target_fat_g,
      workout_eatback_pct: nextPct,
      water_goal_ml: day.goal.water_goal_ml,
    });
  };

  const handleSelectFoodPreset = (foodIdStr: string) => {
    setSelectedFoodId(foodIdStr);
    const id = Number(foodIdStr);
    const found = (foodsQuery.data ?? []).find((f) => f.food_id === id);
    if (!found) return;
    setMealName(found.name);
    setMealServing(found.serving_size_label);
    setMealKcal(String(Math.round(found.kcal)));
    setMealProtein(found.protein_g !== null ? String(found.protein_g) : "");
    setMealCarbs(found.carbs_g !== null ? String(found.carbs_g) : "");
    setMealFat(found.fat_g !== null ? String(found.fat_g) : "");
    setMealAlcoholKcal(found.alcohol_kcal !== null ? String(found.alcohol_kcal) : "");
  };

  const handleAddMeal = (e: React.FormEvent) => {
    e.preventDefault();
    const kcal = Number(mealKcal);
    if (!mealName.trim() || !Number.isFinite(kcal) || kcal < 0) return;
    createMeal.mutate(
      {
        local_date: anchorDate,
        meal_type: mealType,
        food_item_id: selectedFoodId ? Number(selectedFoodId) : null,
        name: mealName.trim(),
        serving_label: mealServing.trim() || "1 serving",
        kcal,
        protein_g: mealProtein.trim() ? Number(mealProtein) : null,
        carbs_g: mealCarbs.trim() ? Number(mealCarbs) : null,
        fat_g: mealFat.trim() ? Number(mealFat) : null,
        alcohol_kcal: mealAlcoholKcal.trim() ? Number(mealAlcoholKcal) : null,
        source: "manual",
      },
      {
        onSuccess: () => {
          setAddingMeal(false);
          setSelectedFoodId("");
          setMealName("");
          setMealServing("1 serving");
          setMealKcal("");
          setMealProtein("");
          setMealCarbs("");
          setMealFat("");
          setMealAlcoholKcal("");
        },
      },
    );
  };

  const startEditEntry = (entry: MealEntryDto) => {
    setEditingEntryId(entry.entry_id);
    setEditMealType(entry.meal_type);
    setEditName(entry.name);
    setEditKcal(String(Math.round(entry.kcal)));
    setEditProtein(entry.protein_g !== null ? String(entry.protein_g) : "");
    setEditCarbs(entry.carbs_g !== null ? String(entry.carbs_g) : "");
    setEditFat(entry.fat_g !== null ? String(entry.fat_g) : "");
  };

  const saveEditEntry = (entryId: number) => {
    const kcal = Number(editKcal);
    if (!editName.trim() || !Number.isFinite(kcal) || kcal < 0) return;
    updateMeal.mutate(
      {
        entryId,
        payload: {
          meal_type: editMealType,
          name: editName.trim(),
          kcal,
          protein_g: editProtein.trim() ? Number(editProtein) : null,
          carbs_g: editCarbs.trim() ? Number(editCarbs) : null,
          fat_g: editFat.trim() ? Number(editFat) : null,
        },
      },
      { onSuccess: () => setEditingEntryId(null) },
    );
  };

  if (dayQuery.isLoading && !day) {
    return <div className="text-sm text-slate-400 py-10">Loading nutrition telemetry…</div>;
  }
  if (!day) {
    return <div className="text-sm text-rose-400 py-10">Unable to load diet data.</div>;
  }

  const gs = day.goal_summary;
  const totals = day.totals;
  const tdee = range?.adaptive_tdee;
  const waterGoal = day.goal.water_goal_ml || 2000;
  const waterPct = Math.min(100, Math.round((totals.water_ml / waterGoal) * 100));

  return (
    <div className="space-y-5">
      {/* Page Header & Timeframe Controls */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-lg font-semibold tracking-tight flex items-center gap-2">
            <Utensils className="w-4 h-4 text-sky-400" />
            <span>Diet &amp; Calorie Balance</span>
          </h1>
          <p className="text-xs text-slate-400">
            {meta?.active_user?.display_name ?? "Active Profile"} · {formatFullDate(anchorDate)}
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <div
            className="flex items-center p-0.5 rounded-lg viz-pill"
            role="tablist"
            aria-label="Diet timeframe"
          >
            {DIET_TIMEFRAMES.map((tf) => (
              <button
                key={tf.id}
                type="button"
                role="tab"
                aria-selected={timeframe === tf.id}
                onClick={() => setTimeframe(tf.id)}
                className={`px-2.5 py-1 rounded-md text-xs font-semibold cursor-pointer transition-colors ${
                  timeframe === tf.id
                    ? "bg-sky-500 text-slate-950"
                    : "text-slate-400 hover:text-slate-200"
                }`}
              >
                {tf.label}
              </button>
            ))}
          </div>

          <div className="flex items-center gap-1 viz-pill rounded-lg px-1 py-0.5 text-xs">
            <button
              type="button"
              onClick={() => setAnchorDate(shiftIsoDate(anchorDate, -stepDays))}
              aria-label="Previous period"
              className="p-1 rounded hover:bg-white/5 text-slate-300 cursor-pointer"
            >
              <ChevronLeft className="w-3.5 h-3.5" />
            </button>
            <input
              type="date"
              value={anchorDate}
              max={todayIso}
              onChange={(e) => {
                if (e.target.value) setAnchorDate(e.target.value);
              }}
              aria-label="Select date"
              className="bg-transparent text-xs text-slate-200 px-1 tabular-nums focus:outline-none"
            />
            <button
              type="button"
              onClick={() => setAnchorDate(shiftIsoDate(anchorDate, stepDays))}
              disabled={anchorDate >= todayIso}
              aria-label="Next period"
              className="p-1 rounded hover:bg-white/5 text-slate-300 disabled:opacity-40 cursor-pointer"
            >
              <ChevronRight className="w-3.5 h-3.5" />
            </button>
          </div>

          <button
            type="button"
            onClick={() => setGoalsOpen(true)}
            className="px-3 py-1.5 rounded-lg text-xs font-medium bg-white/5 hover:bg-white/10 border border-white/10 text-slate-200 flex items-center gap-1.5 cursor-pointer"
          >
            <Settings2 className="w-3.5 h-3.5 text-sky-400" />
            <span>Goal Settings</span>
          </button>

          <button
            type="button"
            onClick={() => setAddingMeal((v) => !v)}
            className="px-3 py-1.5 rounded-lg text-xs font-semibold bg-sky-500 text-slate-950 hover:bg-sky-400 flex items-center gap-1 cursor-pointer"
          >
            <Plus className="w-3.5 h-3.5" />
            <span>Log Meal</span>
          </button>
        </div>
      </div>

      {/* Daily Goal Summary KPI Strip */}
      <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-3.5 tabular-nums">
        {/* Card 1: Intake vs Target */}
        <div className="viz-card p-4 space-y-2">
          <div className="flex items-center justify-between text-xs">
            <span className="text-slate-400 font-medium">TODAY INTAKE vs TARGET</span>
            <span
              className={`px-2 py-0.5 rounded-full text-[11px] font-semibold border ${goalPolarityBadgeClass(
                gs.alert_polarity,
              )}`}
            >
              {GOAL_TYPE_LABELS[gs.goal_type]}
            </span>
          </div>
          <div className="text-xl font-bold text-slate-100">
            {Math.round(gs.consumed_kcal).toLocaleString()}{" "}
            <span className="text-sm font-normal text-slate-400">
              / {Math.round(gs.effective_target_kcal).toLocaleString()} kcal
            </span>
          </div>
          <div className="flex items-center justify-between text-[11px] text-slate-400">
            <span>
              {gs.remaining_kcal >= 0
                ? `${Math.round(gs.remaining_kcal)} kcal left`
                : `${Math.abs(Math.round(gs.remaining_kcal))} kcal over`}
            </span>
            <div className="flex items-center gap-1.5">
              <button
                type="button"
                onClick={toggleEatback}
                title="Toggle workout calorie eat-back (0% vs 50%)"
                className="px-1.5 py-0.5 rounded bg-white/5 hover:bg-white/10 border border-white/10 text-slate-300 cursor-pointer"
              >
                {day.goal.workout_eatback_pct === 0 ? "Fixed (0%)" : "+50% Burn"}
              </button>
              {gs.workout_burn_kcal > 0 && (
                <span className="text-amber-300 flex items-center gap-0.5">
                  <Flame className="w-3 h-3" />
                  {Math.round(gs.workout_burn_kcal)}
                </span>
              )}
            </div>
          </div>
        </div>

        {/* Card 2: Protein, Micros & Hydration */}
        <div className="viz-card p-4 space-y-2">
          <div className="flex items-center justify-between text-xs">
            <span className="text-slate-400 font-medium">PROTEIN &amp; HYDRATION</span>
            <button
              type="button"
              onClick={() => createWater.mutate({ localDate: anchorDate, amountMl: 250 })}
              className="px-2 py-0.5 rounded-md bg-indigo-500/20 text-indigo-300 border border-indigo-500/30 hover:bg-indigo-500/30 text-[11px] font-medium flex items-center gap-1 cursor-pointer"
            >
              <Droplets className="w-3 h-3" /> +250ml
            </button>
          </div>
          <div className="text-xl font-bold text-emerald-300">
            {Math.round(gs.consumed_protein_g)} g{" "}
            <span className="text-sm font-normal text-slate-400">
              / {Math.round(gs.target_protein_g)} g
            </span>
          </div>
          <div className="text-[11px] text-slate-400 space-y-1">
            <div>
              C {Math.round(totals.carbs_g)}g · F {Math.round(totals.fat_g)}g · Fiber{" "}
              {Math.round(totals.fiber_g)}g · Na {Math.round(totals.sodium_mg)}mg
            </div>
            <div className="flex items-center gap-2">
              <div className="flex-1 h-1.5 rounded-full bg-white/5 overflow-hidden">
                <div
                  className="h-full rounded-full bg-indigo-400"
                  style={{ width: `${waterPct}%` }}
                />
              </div>
              <span>
                {(totals.water_ml / 1000).toFixed(2)} / {(waterGoal / 1000).toFixed(1)} L
              </span>
            </div>
          </div>
        </div>

        {/* Card 3: Weekly Adaptive TDEE */}
        <div className="viz-card p-4 space-y-2">
          <div className="text-xs text-slate-400 font-medium">WEEKLY ADAPTIVE TDEE</div>
          <div className="text-xl font-bold text-slate-100">
            {tdee?.status === "ok" && tdee.adaptive_tdee_kcal !== null ? (
              <>
                {Math.round(tdee.adaptive_tdee_kcal).toLocaleString()}{" "}
                <span className="text-sm font-normal text-slate-400">kcal/day</span>
              </>
            ) : (
              <span className="text-base text-slate-400">Calibrating…</span>
            )}
          </div>
          <div className="text-[11px] text-slate-400">
            {tdee?.status === "ok" ? (
              <span>
                Rec. Target {Math.round(tdee.recommended_target_kcal ?? gs.target_kcal)} kcal · Goal{" "}
                {day.goal.target_rate_kg_per_week > 0 ? "+" : ""}
                {day.goal.target_rate_kg_per_week} kg/wk
                {day.goal.target_body_fat_pct !== null
                  ? ` · BF ${day.goal.target_body_fat_pct}%`
                  : ""}
              </span>
            ) : (
              <span>{tdee?.message || "Log meals & weigh-ins for 14+ days"}</span>
            )}
          </div>
        </div>

        {/* Card 4: Daily Goal Summary */}
        <div className="viz-card p-4 space-y-2">
          <div className="flex items-center justify-between text-xs">
            <span className="text-slate-400 font-medium">DAILY GOAL SUMMARY</span>
            {totals.alcohol_kcal > 0 && (
              <span className="px-1.5 py-0.5 rounded bg-rose-500/15 text-rose-300 border border-rose-500/30 text-[10px] flex items-center gap-1">
                <Wine className="w-3 h-3" /> #alcohol
              </span>
            )}
          </div>
          <div className="text-xl font-bold text-slate-100">
            {formatWeightDelta(gs.weight_7d_delta_kg, prefs.units)}
          </div>
          <div className="text-[11px] text-slate-400">
            7D Avg {formatWeight(gs.weight_7d_avg_kg, prefs.units)}
            {range?.avg_kcal !== null && range?.avg_kcal !== undefined
              ? ` · ${rangeDays}D Avg ${Math.round(range.avg_kcal)} kcal`
              : ""}
            {gs.steps !== null ? ` · ${gs.steps.toLocaleString()} steps` : ""}
          </div>
        </div>
      </div>

      {/* Charts Row */}
      <div className="grid grid-cols-1 xl:grid-cols-12 gap-4">
        <div className="xl:col-span-6 viz-card p-4 space-y-2">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold">Calorie Intake vs. Target ({rangeDays}D)</h2>
            <span className="text-xs text-slate-400 tabular-nums">
              {range?.logged_days ?? 0}/{rangeDays} days logged
            </span>
          </div>
          <EChartBox option={calorieChartOption} height={220} />
        </div>

        <div className="xl:col-span-6 viz-card p-4 space-y-2">
          {timeframe === "today" ? (
            <>
              <div className="flex items-center justify-between">
                <h2 className="text-sm font-semibold">24h Synchronized Timeline — Meal Markers</h2>
                <span className="text-xs text-slate-400 tabular-nums">
                  {day.meal_markers.length} meal pins · HR overlay
                </span>
              </div>
              <EChartBox option={mealTimelineOption} height={220} />
            </>
          ) : (
            <>
              <div className="flex items-center justify-between">
                <h2 className="text-sm font-semibold">Macro Split Trend ({rangeDays}D)</h2>
                <span className="text-xs text-slate-400 tabular-nums">
                  Avg Protein {range?.avg_protein_g ? `${Math.round(range.avg_protein_g)} g` : "—"}
                </span>
              </div>
              <EChartBox option={macroTrendOption} height={220} />
            </>
          )}
        </div>
      </div>

      {/* Today's Meal Log Table */}
      <section className="viz-card p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-sm font-semibold">Meal Log · {formatFullDate(anchorDate)}</h2>
            <p className="text-xs text-slate-400">
              {totals.meal_count} entries · {Math.round(totals.kcal)} kcal total
            </p>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => copyYesterday.mutate({ targetDate: anchorDate })}
              disabled={copyYesterday.isPending}
              className="px-3 py-1.5 rounded-lg text-xs font-medium bg-white/5 hover:bg-white/10 border border-white/10 text-slate-200 flex items-center gap-1.5 cursor-pointer"
            >
              <Copy className="w-3.5 h-3.5 text-sky-400" />
              <span>Copy Yesterday</span>
            </button>
            <button
              type="button"
              onClick={() => setAddingMeal((v) => !v)}
              className="px-3 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 border border-sky-500/30 hover:bg-sky-500/30 flex items-center gap-1 cursor-pointer"
            >
              <Plus className="w-3.5 h-3.5" />
              <span>Add Entry</span>
            </button>
          </div>
        </div>

        {addingMeal && (
          <form
            onSubmit={handleAddMeal}
            className="p-3.5 rounded-xl bg-white/[0.03] border border-sky-500/25 space-y-3 text-xs"
          >
            <div className="grid grid-cols-1 sm:grid-cols-4 gap-2.5">
              <label className="space-y-1">
                <span className="text-[11px] text-slate-400">Meal Slot</span>
                <select
                  value={mealType}
                  onChange={(e) => setMealType(e.target.value as MealType)}
                  className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100"
                >
                  {(Object.keys(MEAL_TYPE_LABELS) as MealType[]).map((mt) => (
                    <option key={mt} value={mt}>
                      {MEAL_TYPE_LABELS[mt]}
                    </option>
                  ))}
                </select>
              </label>

              <label className="space-y-1 sm:col-span-2">
                <span className="text-[11px] text-slate-400">Quick-Pick from Food Library</span>
                <select
                  value={selectedFoodId}
                  onChange={(e) => handleSelectFoodPreset(e.target.value)}
                  className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100"
                >
                  <option value="">— Custom / Manual Entry —</option>
                  {(foodsQuery.data ?? []).map((f) => (
                    <option key={f.food_id} value={f.food_id}>
                      {f.is_favorite ? "★ " : ""}
                      {f.name} ({Math.round(f.kcal)} kcal)
                    </option>
                  ))}
                </select>
              </label>

              <label className="space-y-1">
                <span className="text-[11px] text-slate-400">Serving</span>
                <input
                  type="text"
                  value={mealServing}
                  onChange={(e) => setMealServing(e.target.value)}
                  className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100"
                />
              </label>
            </div>

            <div className="grid grid-cols-2 sm:grid-cols-7 gap-2.5 items-end">
              <label className="col-span-2 space-y-1">
                <span className="text-[11px] text-slate-400">Item Name</span>
                <input
                  type="text"
                  required
                  value={mealName}
                  onChange={(e) => setMealName(e.target.value)}
                  placeholder="e.g. Grilled Salmon + Rice"
                  className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100"
                />
              </label>
              <label className="space-y-1">
                <span className="text-[11px] text-slate-400">Calories</span>
                <input
                  type="number"
                  required
                  min="0"
                  step="1"
                  value={mealKcal}
                  onChange={(e) => setMealKcal(e.target.value)}
                  className="w-full px-2 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100 tabular-nums"
                />
              </label>
              <label className="space-y-1">
                <span className="text-[11px] text-slate-400">Protein (g)</span>
                <input
                  type="number"
                  min="0"
                  step="0.5"
                  value={mealProtein}
                  onChange={(e) => setMealProtein(e.target.value)}
                  className="w-full px-2 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100 tabular-nums"
                />
              </label>
              <label className="space-y-1">
                <span className="text-[11px] text-slate-400">Carbs (g)</span>
                <input
                  type="number"
                  min="0"
                  step="0.5"
                  value={mealCarbs}
                  onChange={(e) => setMealCarbs(e.target.value)}
                  className="w-full px-2 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100 tabular-nums"
                />
              </label>
              <label className="space-y-1">
                <span className="text-[11px] text-slate-400">Fat / Alc</span>
                <div className="flex gap-1">
                  <input
                    type="number"
                    min="0"
                    step="0.5"
                    placeholder="Fat"
                    value={mealFat}
                    onChange={(e) => setMealFat(e.target.value)}
                    className="w-1/2 px-1.5 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100 tabular-nums"
                  />
                  <input
                    type="number"
                    min="0"
                    step="1"
                    placeholder="Alc"
                    title="Alcohol kcal (auto-tags #alcohol)"
                    value={mealAlcoholKcal}
                    onChange={(e) => setMealAlcoholKcal(e.target.value)}
                    className="w-1/2 px-1.5 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100 tabular-nums"
                  />
                </div>
              </label>
              <div className="flex gap-1">
                <button
                  type="submit"
                  disabled={createMeal.isPending}
                  className="flex-1 py-1.5 rounded-lg bg-sky-500 text-slate-950 font-semibold cursor-pointer"
                >
                  Save
                </button>
                <button
                  type="button"
                  onClick={() => setAddingMeal(false)}
                  className="px-2 py-1.5 rounded-lg bg-white/5 text-slate-400 cursor-pointer"
                >
                  <X className="w-3.5 h-3.5" />
                </button>
              </div>
            </div>
          </form>
        )}

        {day.entries.length === 0 ? (
          <div className="text-xs text-slate-400 py-6 text-center">
            No meals logged for {anchorDate}. Use <strong>+ Add Entry</strong> or{" "}
            <strong>Copy Yesterday</strong>.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-xs">
              <thead>
                <tr className="text-left text-[11px] text-slate-400 border-b border-white/10">
                  <th className="py-2 pr-3">Meal</th>
                  <th className="py-2 pr-3">Item</th>
                  <th className="py-2 pr-3">Source</th>
                  <th className="py-2 pr-3 text-right">Calories</th>
                  <th className="py-2 pr-3 text-right">Protein</th>
                  <th className="py-2 pr-3 text-right">Carbs</th>
                  <th className="py-2 pr-3 text-right">Fat</th>
                  <th className="py-2 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-white/5 tabular-nums">
                {day.entries.map((entry) => {
                  const isEditing = editingEntryId === entry.entry_id;
                  return (
                    <tr key={entry.entry_id} className="hover:bg-white/[0.02]">
                      <td className="py-2 pr-3 whitespace-nowrap">
                        {isEditing ? (
                          <select
                            value={editMealType}
                            onChange={(e) => setEditMealType(e.target.value as MealType)}
                            className="px-1.5 py-1 rounded bg-slate-900 border border-white/15 text-slate-100"
                          >
                            {(Object.keys(MEAL_TYPE_LABELS) as MealType[]).map((mt) => (
                              <option key={mt} value={mt}>
                                {MEAL_TYPE_LABELS[mt]}
                              </option>
                            ))}
                          </select>
                        ) : (
                          <div>
                            <span className="font-medium text-slate-200">
                              {MEAL_TYPE_LABELS[entry.meal_type] ?? entry.meal_type}
                            </span>
                            <span className="ml-1.5 text-slate-500">
                              {formatTimeHm(entry.logged_ts_utc)}
                            </span>
                          </div>
                        )}
                      </td>
                      <td className="py-2 pr-3">
                        {isEditing ? (
                          <input
                            type="text"
                            value={editName}
                            onChange={(e) => setEditName(e.target.value)}
                            className="px-2 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-44"
                          />
                        ) : (
                          <div className="flex items-center gap-2.5">
                            {entry.photo_uuids?.[0] && (
                              <button
                                type="button"
                                onClick={() => {
                                  setPhotoViewerEntryId(entry.entry_id);
                                  setPhotoViewerIndex(0);
                                }}
                                className="relative w-10 h-10 rounded-lg overflow-hidden border border-white/15 shrink-0 cursor-pointer hover:border-sky-400/60 transition"
                                aria-label={`View photos for ${entry.name}`}
                              >
                                <img
                                  src={mealPhotoImageUrl(entry.photo_uuids[0], activeUserId)}
                                  alt={entry.name}
                                  className="w-full h-full object-cover"
                                />
                                {entry.photo_uuids.length > 1 && (
                                  <span className="absolute bottom-0 right-0 px-1 text-[9px] font-semibold bg-black/75 text-white rounded-tl">
                                    +{entry.photo_uuids.length - 1}
                                  </span>
                                )}
                              </button>
                            )}
                            <div>
                              <div className="flex items-center gap-1.5">
                                <span className="font-medium text-slate-100">{entry.name}</span>
                                <span className="text-slate-400">
                                  ({entry.quantity_mult !== 1 ? `${entry.quantity_mult}× ` : ""}
                                  {entry.serving_label})
                                </span>
                                {entry.latitude != null && entry.longitude != null && (
                                  <a
                                    href={`https://maps.google.com/?q=${entry.latitude},${entry.longitude}`}
                                    target="_blank"
                                    rel="noopener noreferrer"
                                    title="Open in Google Maps"
                                    className="inline-flex items-center text-sky-400 hover:text-sky-300"
                                  >
                                    <MapPin className="w-3.5 h-3.5" />
                                  </a>
                                )}
                              </div>
                            </div>
                          </div>
                        )}
                      </td>
                      <td className="py-2 pr-3">
                        <span className="px-1.5 py-0.5 rounded bg-white/5 text-[10px] text-slate-300 border border-white/10">
                          {FOOD_SOURCE_LABELS[entry.source] ?? entry.source}
                        </span>
                      </td>
                      <td className="py-2 pr-3 text-right font-medium">
                        {isEditing ? (
                          <input
                            type="number"
                            value={editKcal}
                            onChange={(e) => setEditKcal(e.target.value)}
                            className="px-1.5 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-16 text-right"
                          />
                        ) : (
                          `${Math.round(entry.kcal)} kcal`
                        )}
                      </td>
                      <td className="py-2 pr-3 text-right text-emerald-300">
                        {isEditing ? (
                          <input
                            type="number"
                            value={editProtein}
                            onChange={(e) => setEditProtein(e.target.value)}
                            className="px-1.5 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-14 text-right"
                          />
                        ) : entry.protein_g !== null ? (
                          `${entry.protein_g.toFixed(1)} g`
                        ) : (
                          "—"
                        )}
                      </td>
                      <td className="py-2 pr-3 text-right text-sky-300">
                        {isEditing ? (
                          <input
                            type="number"
                            value={editCarbs}
                            onChange={(e) => setEditCarbs(e.target.value)}
                            className="px-1.5 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-14 text-right"
                          />
                        ) : entry.carbs_g !== null ? (
                          `${entry.carbs_g.toFixed(1)} g`
                        ) : (
                          "—"
                        )}
                      </td>
                      <td className="py-2 pr-3 text-right text-amber-300">
                        {isEditing ? (
                          <input
                            type="number"
                            value={editFat}
                            onChange={(e) => setEditFat(e.target.value)}
                            className="px-1.5 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-14 text-right"
                          />
                        ) : entry.fat_g !== null ? (
                          `${entry.fat_g.toFixed(1)} g`
                        ) : (
                          "—"
                        )}
                      </td>
                      <td className="py-2 text-right">
                        <div className="inline-flex items-center gap-1">
                          {isEditing ? (
                            <>
                              <button
                                type="button"
                                onClick={() => saveEditEntry(entry.entry_id)}
                                aria-label="Save meal edit"
                                className="p-1 rounded bg-emerald-500/20 text-emerald-300 cursor-pointer"
                              >
                                <Check className="w-3.5 h-3.5" />
                              </button>
                              <button
                                type="button"
                                onClick={() => setEditingEntryId(null)}
                                aria-label="Cancel meal edit"
                                className="p-1 rounded bg-white/5 text-slate-400 cursor-pointer"
                              >
                                <X className="w-3.5 h-3.5" />
                              </button>
                            </>
                          ) : (
                            <>
                              <button
                                type="button"
                                onClick={() => startEditEntry(entry)}
                                aria-label={`Edit ${entry.name}`}
                                className="p-1 rounded text-slate-400 hover:text-slate-200 hover:bg-white/5 cursor-pointer"
                              >
                                <Pencil className="w-3.5 h-3.5" />
                              </button>
                              <button
                                type="button"
                                onClick={() => deleteMeal.mutate(entry.entry_id)}
                                aria-label={`Delete ${entry.name}`}
                                className="p-1 rounded text-slate-400 hover:text-rose-400 hover:bg-white/5 cursor-pointer"
                              >
                                <Trash2 className="w-3.5 h-3.5" />
                              </button>
                            </>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {/* Food Library & Saved Combos Manager */}
      <FoodLibrarySection activeDate={anchorDate} />

      {goalsOpen && <GoalSettingsModal goal={day.goal} onClose={() => setGoalsOpen(false)} />}

      {(() => {
        const viewerEntry = day.entries.find((e) => e.entry_id === photoViewerEntryId);
        const photos = viewerEntry?.photo_uuids ?? [];
        if (!viewerEntry || photos.length === 0) return null;
        const safeIdx = Math.min(photoViewerIndex, photos.length - 1);
        const activeUuid = photos[safeIdx];
        if (!activeUuid) return null;
        return (
          <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4">
            <div className="bg-slate-900 border border-white/15 rounded-2xl max-w-lg w-full p-4 space-y-3 shadow-2xl">
              <div className="flex items-center justify-between">
                <div>
                  <h3 className="text-sm font-semibold text-slate-100">{viewerEntry.name}</h3>
                  <p className="text-xs text-slate-400">
                    Photo {safeIdx + 1} of {photos.length}
                  </p>
                </div>
                <div className="flex items-center gap-2">
                  {viewerEntry.latitude != null && viewerEntry.longitude != null && (
                    <a
                      href={`https://maps.google.com/?q=${viewerEntry.latitude},${viewerEntry.longitude}`}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-sky-500/15 text-sky-300 text-xs hover:bg-sky-500/25"
                    >
                      <MapPin className="w-3.5 h-3.5" />
                      Maps
                    </a>
                  )}
                  <button
                    type="button"
                    onClick={() => setPhotoViewerEntryId(null)}
                    aria-label="Close photo viewer"
                    className="p-1.5 rounded-lg text-slate-400 hover:text-slate-100 hover:bg-white/10 cursor-pointer"
                  >
                    <X className="w-4 h-4" />
                  </button>
                </div>
              </div>

              <div className="relative rounded-xl overflow-hidden bg-black flex items-center justify-center max-h-96">
                <img
                  src={mealPhotoImageUrl(activeUuid, activeUserId)}
                  alt={`${viewerEntry.name} angle ${safeIdx + 1}`}
                  className="max-h-96 w-auto object-contain"
                />
              </div>

              {photos.length > 1 && (
                <div className="flex items-center gap-2 overflow-x-auto pb-1">
                  {photos.map((puuid, idx) => (
                    <button
                      key={puuid}
                      type="button"
                      onClick={() => setPhotoViewerIndex(idx)}
                      className={`w-12 h-12 rounded-lg overflow-hidden border shrink-0 cursor-pointer ${
                        idx === safeIdx ? "border-sky-400" : "border-white/15 opacity-70"
                      }`}
                    >
                      <img
                        src={mealPhotoImageUrl(puuid, activeUserId)}
                        alt={`Angle ${idx + 1}`}
                        className="w-full h-full object-cover"
                      />
                    </button>
                  ))}
                </div>
              )}

              <div className="flex items-center justify-between pt-1">
                <button
                  type="button"
                  onClick={() => {
                    deleteMealPhoto.mutate(activeUuid, {
                      onSuccess: () => {
                        if (photos.length <= 1) {
                          setPhotoViewerEntryId(null);
                        } else {
                          setPhotoViewerIndex((i) => Math.max(0, i - 1));
                        }
                      },
                    });
                  }}
                  disabled={deleteMealPhoto.isPending}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-rose-500/15 text-rose-300 text-xs font-medium hover:bg-rose-500/25 cursor-pointer"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  Delete Photo
                </button>
                <span className="text-xs text-slate-400">
                  {Math.round(viewerEntry.kcal)} kcal · P {viewerEntry.protein_g ?? 0}g · C{" "}
                  {viewerEntry.carbs_g ?? 0}g · F {viewerEntry.fat_g ?? 0}g
                </span>
              </div>
            </div>
          </div>
        );
      })()}
    </div>
  );
}
