import type { AlertPolarity, FoodSource, GoalType, MealMarkerDto, MealType } from "../api/types";

export const GOAL_TYPE_LABELS: Record<GoalType, string> = {
  fat_loss: "Fat Loss",
  lean_bulk: "Lean Bulk",
  recomp: "Recomp",
  maintenance: "Maintenance",
  performance: "Performance",
};

export const MEAL_TYPE_LABELS: Record<MealType, string> = {
  breakfast: "Breakfast",
  lunch: "Lunch",
  dinner: "Dinner",
  snack: "Snack",
  pre_workout: "Pre-Workout",
  post_workout: "Post-Workout",
};

export const FOOD_SOURCE_LABELS: Record<FoodSource, string> = {
  manual: "Manual",
  open_food_facts: "Barcode",
  ocr: "Label OCR",
  vision_ai: "Vision AI",
};

export function goalPolarityColor(polarity: AlertPolarity): string {
  switch (polarity) {
    case "on_track":
      return "#34d399"; // Emerald
    case "over_cut":
      return "#fb7185"; // Rose
    case "under_cut":
    case "under_bulk":
    case "over_bulk":
    case "above_band":
    case "below_band":
      return "#fbbf24"; // Amber
    default:
      return "#38bdf8"; // Sky
  }
}

export function goalPolarityBadgeClass(polarity: AlertPolarity): string {
  switch (polarity) {
    case "on_track":
      return "bg-emerald-500/15 text-emerald-300 border-emerald-500/30";
    case "over_cut":
      return "bg-rose-500/15 text-rose-300 border-rose-500/30";
    case "under_cut":
    case "under_bulk":
    case "over_bulk":
    case "above_band":
    case "below_band":
      return "bg-amber-500/15 text-amber-300 border-amber-500/30";
    default:
      return "bg-sky-500/15 text-sky-300 border-sky-500/30";
  }
}

export function classifyDayIntakeColor(
  kcal: number,
  targetKcal: number | null,
  goalType: GoalType,
): string {
  if (kcal <= 0 || targetKcal === null || targetKcal <= 0) {
    return "rgba(148, 163, 184, 0.35)";
  }
  const diff = kcal - targetKcal;
  switch (goalType) {
    case "fat_loss":
      if (diff > 100) return "#fb7185"; // Rose over budget
      if (diff < -500) return "#fbbf24"; // Amber aggressive under-eating
      return "#38bdf8"; // Sky on-track
    case "lean_bulk":
      if (diff < -300 || diff > 300) return "#fbbf24"; // Amber under-eating or excessive surplus
      return "#34d399"; // Emerald lean surplus
    case "performance":
      if (diff < -250) return "#fbbf24";
      return "#34d399";
    case "recomp":
    case "maintenance":
      if (Math.abs(diff) > 250) return "#fbbf24";
      return "#38bdf8";
  }
}

export interface TimelineMealPin {
  slotIndex: number;
  slotLabel: string;
  timeLabel: string;
  pinLabel: string;
  totalKcal: number;
  entries: MealMarkerDto[];
}

function pad2(n: number): string {
  return String(n).padStart(2, "0");
}

/**
 * Group MealMarkerDto items into 5-minute timeline slots (0..287) in local time.
 * Multiple items logged within the same 5-minute bucket are combined into one pin.
 */
export function buildTimelineMealPins(markers: MealMarkerDto[]): TimelineMealPin[] {
  const bySlot = new Map<number, MealMarkerDto[]>();
  for (const m of markers) {
    const dt = new Date(m.logged_ts_utc * 1000);
    const mins = dt.getHours() * 60 + dt.getMinutes();
    const slotIndex = Math.max(0, Math.min(287, Math.floor(mins / 5)));
    const bucket = bySlot.get(slotIndex);
    if (bucket) {
      bucket.push(m);
    } else {
      bySlot.set(slotIndex, [m]);
    }
  }

  const pins: TimelineMealPin[] = [];
  for (const [slotIndex, entries] of [...bySlot.entries()].sort((a, b) => a[0] - b[0])) {
    const slotMins = slotIndex * 5;
    const slotLabel = `${pad2(Math.floor(slotMins / 60))}:${pad2(slotMins % 60)}`;
    const firstEntry = entries[0];
    if (!firstEntry) continue;
    const firstDt = new Date(firstEntry.logged_ts_utc * 1000);
    const timeLabel = `${pad2(firstDt.getHours())}:${pad2(firstDt.getMinutes())}`;
    const totalKcal = Math.round(entries.reduce((acc, e) => acc + e.kcal, 0));
    pins.push({
      slotIndex,
      slotLabel,
      timeLabel,
      pinLabel: `${timeLabel}·${totalKcal}`,
      totalKcal,
      entries,
    });
  }
  return pins;
}

export function formatMealPinTooltipHtml(pin: TimelineMealPin): string {
  const items = pin.entries
    .map((e) => {
      const mealLabel = MEAL_TYPE_LABELS[e.meal_type] ?? e.meal_type;
      const macros: string[] = [];
      if (e.protein_g !== null) macros.push(`P ${Math.round(e.protein_g)}g`);
      if (e.carbs_g !== null) macros.push(`C ${Math.round(e.carbs_g)}g`);
      const macroText = macros.length > 0 ? ` · ${macros.join(" / ")}` : "";
      return `<div>• <b>${mealLabel}</b>: ${e.name} (${Math.round(e.kcal)} kcal${macroText})</div>`;
    })
    .join("");
  return `<div style="margin-top:4px;padding-top:4px;border-top:1px solid rgba(56,189,248,0.28);font-size:11px;color:var(--meal-pin-text,#7dd3fc)"><div>🍽 <b>Meal ${pin.timeLabel}</b> · ${pin.totalKcal} kcal</div>${items}</div>`;
}
