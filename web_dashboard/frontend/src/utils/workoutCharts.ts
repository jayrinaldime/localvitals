import type { EChartsCoreOption } from "echarts";
import type {
  ExerciseSetHistoryPointDto,
  WeeklyVolumeDto,
  WorkoutOverlaySession,
  WorkoutScheduleDto,
  WorkoutSessionSummaryDto,
} from "../api/types";

const KG_TO_LB = 2.2046226218;

export const MUSCLE_GROUP_LABELS: Record<string, string> = {
  chest: "Chest",
  back: "Back",
  shoulders: "Shoulders",
  arms: "Arms",
  legs: "Legs",
  core: "Core",
  cardio: "Cardio",
  full_body: "Full Body",
};

export const MUSCLE_COLORS: Record<string, string> = {
  chest: "#38bdf8",
  back: "#34d399",
  shoulders: "#a78bfa",
  arms: "#fbbf24",
  legs: "#fb7185",
  core: "#2dd4bf",
  cardio: "#f97316",
  full_body: "#94a3b8",
};

const FALLBACK_PALETTE = [
  "#38bdf8",
  "#34d399",
  "#a78bfa",
  "#fbbf24",
  "#fb7185",
  "#2dd4bf",
  "#f97316",
  "#818cf8",
  "#ec4899",
  "#10b981",
];

export function formatWeightKg(
  kg: number | null | undefined,
  units: "metric" | "imperial",
): string {
  if (kg === null || kg === undefined) return "—";
  if (units === "imperial") return `${(kg * KG_TO_LB).toFixed(1)} lb`;
  return `${kg.toFixed(1)} kg`;
}

export function formatDurationSec(sec: number | null | undefined): string {
  if (!sec || sec <= 0) return "0m";
  const mins = Math.round(sec / 60);
  if (mins < 60) return `${mins}m`;
  const h = Math.floor(mins / 60);
  const m = mins % 60;
  return m > 0 ? `${h}h ${m}m` : `${h}h`;
}

export function isValidHttpsUrl(url: string): boolean {
  const trimmed = url.trim();
  if (!trimmed) return true;
  return trimmed.toLowerCase().startsWith("https://");
}

export function formatMuscleLabel(raw: string | null | undefined): string {
  if (!raw) return "General";
  if (MUSCLE_GROUP_LABELS[raw]) return MUSCLE_GROUP_LABELS[raw];
  return raw
    .split("_")
    .map((p) => (p.length > 0 ? p.charAt(0).toUpperCase() + p.slice(1) : ""))
    .join(" ");
}

export function buildSessionHrOption(
  samples: Array<{ measured_ts_utc: number; bpm: number; hr_zone: number | null }>,
): EChartsCoreOption {
  const times = samples.map((s) => {
    const d = new Date(s.measured_ts_utc * 1000);
    return `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}:${String(d.getSeconds()).padStart(2, "0")}`;
  });
  const values = samples.map((s) => s.bpm);
  return {
    tooltip: {
      trigger: "axis",
      formatter: (params: unknown) => {
        const arr = Array.isArray(params) ? params : [params];
        const first = arr[0] as { dataIndex?: number } | undefined;
        const idx = first?.dataIndex ?? 0;
        const smp = samples[idx];
        if (!smp) return "";
        const z = smp.hr_zone ? ` · Zone ${smp.hr_zone}` : "";
        return `<b>${times[idx]}</b><br/>${smp.bpm} bpm${z}`;
      },
    },
    grid: { left: 42, right: 16, top: 18, bottom: 28 },
    xAxis: {
      type: "category",
      data: times,
      axisLabel: { fontSize: 10 },
    },
    yAxis: {
      type: "value",
      min: (v: { min: number }) => Math.max(40, Math.floor((v.min - 10) / 10) * 10),
      axisLabel: { fontSize: 10 },
    },
    series: [
      {
        name: "Heart Rate",
        type: "line",
        data: values,
        smooth: true,
        showSymbol: false,
        lineStyle: { width: 2, color: "#fb7185" },
        areaStyle: {
          color: {
            type: "linear",
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: "rgba(251, 113, 133, 0.35)" },
              { offset: 1, color: "rgba(251, 113, 133, 0.02)" },
            ],
          },
        },
      },
    ],
  };
}

export function buildExerciseProgressionOption(
  recentSets: ExerciseSetHistoryPointDto[],
  units: "metric" | "imperial",
): EChartsCoreOption {
  const byDate = new Map<string, { maxWeight: number; best1rm: number }>();
  for (const s of recentSets) {
    if (s.set_type === "warmup") continue;
    const prev = byDate.get(s.local_date);
    if (!prev) {
      byDate.set(s.local_date, { maxWeight: s.weight_kg, best1rm: s.epley_1rm_kg });
    } else {
      prev.maxWeight = Math.max(prev.maxWeight, s.weight_kg);
      prev.best1rm = Math.max(prev.best1rm, s.epley_1rm_kg);
    }
  }
  const dates = Array.from(byDate.keys()).sort();
  const factor = units === "imperial" ? KG_TO_LB : 1;
  const unitLabel = units === "imperial" ? "lb" : "kg";
  const weightSeries = dates.map((d) =>
    Number(((byDate.get(d)?.maxWeight ?? 0) * factor).toFixed(1)),
  );
  const epleySeries = dates.map((d) => Number(((byDate.get(d)?.best1rm ?? 0) * factor).toFixed(1)));

  return {
    tooltip: { trigger: "axis" },
    legend: { top: 0, right: 8, textStyle: { fontSize: 11 } },
    grid: { left: 46, right: 16, top: 32, bottom: 26 },
    xAxis: { type: "category", data: dates, axisLabel: { fontSize: 10 } },
    yAxis: {
      type: "value",
      name: unitLabel,
      nameTextStyle: { fontSize: 10 },
      axisLabel: { fontSize: 10 },
    },
    series: [
      {
        name: `Max Weight (${unitLabel})`,
        type: "line",
        data: weightSeries,
        smooth: true,
        lineStyle: { width: 2, color: "#38bdf8" },
        itemStyle: { color: "#38bdf8" },
      },
      {
        name: `Est. 1RM (${unitLabel})`,
        type: "line",
        data: epleySeries,
        smooth: true,
        lineStyle: { width: 2, type: "dashed", color: "#34d399" },
        itemStyle: { color: "#34d399" },
      },
    ],
  };
}

export function buildWeeklyVolumeOption(
  volume: WeeklyVolumeDto | undefined,
  groupBy: "muscle_group" | "target_muscle",
  metric: "sets" | "volume",
  units: "metric" | "imperial",
): EChartsCoreOption {
  const weeks = volume?.weeks_breakdown ?? [];
  const xLabels = weeks.map((w) => w.week_start.slice(5));
  const keySet = new Set<string>();
  for (const w of weeks) {
    const list = groupBy === "muscle_group" ? w.by_muscle_group : w.by_target_muscle;
    for (const b of list) {
      const key = groupBy === "muscle_group" ? b.muscle_group : b.target_muscle || b.muscle_group;
      keySet.add(key);
    }
  }
  const keys = Array.from(keySet).sort();
  const factor = units === "imperial" ? KG_TO_LB : 1;
  const unitLabel = units === "imperial" ? "lb" : "kg";

  const series = keys.map((k, idx) => {
    const color = MUSCLE_COLORS[k] ?? FALLBACK_PALETTE[idx % FALLBACK_PALETTE.length];
    return {
      name: formatMuscleLabel(k),
      type: "bar" as const,
      stack: "total",
      itemStyle: { color, borderRadius: [2, 2, 0, 0] },
      data: weeks.map((w) => {
        const list = groupBy === "muscle_group" ? w.by_muscle_group : w.by_target_muscle;
        const found = list.find((b) =>
          groupBy === "muscle_group"
            ? b.muscle_group === k
            : (b.target_muscle || b.muscle_group) === k,
        );
        if (!found) return 0;
        return metric === "sets" ? found.working_sets : Math.round(found.total_volume_kg * factor);
      }),
    };
  });

  return {
    tooltip: { trigger: "axis", axisPointer: { type: "shadow" } },
    legend: { top: 0, type: "scroll", textStyle: { fontSize: 11 } },
    grid: { left: 48, right: 16, top: 34, bottom: 26 },
    xAxis: { type: "category", data: xLabels, axisLabel: { fontSize: 10 } },
    yAxis: {
      type: "value",
      name: metric === "sets" ? "Sets" : unitLabel,
      nameTextStyle: { fontSize: 10 },
      axisLabel: { fontSize: 10 },
    },
    series,
  };
}

export interface TimelineWorkoutBand {
  sessionId: number;
  title: string;
  workoutType: string;
  startSlot: number;
  endSlot: number;
  durationSec: number;
  caloriesBurned: number | null;
  caloriesSource: string;
  avgHrBpm: number | null;
  maxHrBpm: number | null;
}

export function tsUtcToLocalSlot(tsUtc: number, tzOffsetMin: number): number {
  const localMs = (tsUtc + tzOffsetMin * 60) * 1000;
  const d = new Date(localMs);
  const mins = d.getUTCHours() * 60 + d.getUTCMinutes();
  return Math.max(0, Math.min(287, Math.floor(mins / 5)));
}

export function buildTimelineWorkoutOverlays(workouts: WorkoutOverlaySession[]): {
  bands: TimelineWorkoutBand[];
  hrBySlot: Array<number | null>;
} {
  const hrSums = new Array<number>(288).fill(0);
  const hrCounts = new Array<number>(288).fill(0);
  const bands: TimelineWorkoutBand[] = [];

  for (const w of workouts) {
    const startSlot = tsUtcToLocalSlot(w.start_ts_utc, w.tz_offset_min);
    const endTs = w.end_ts_utc ?? w.start_ts_utc + Math.max(60, w.active_duration_sec);
    const endSlot = Math.max(startSlot, tsUtcToLocalSlot(endTs, w.tz_offset_min));
    bands.push({
      sessionId: w.session_id,
      title: w.title,
      workoutType: w.workout_type,
      startSlot,
      endSlot,
      durationSec: w.active_duration_sec,
      caloriesBurned: w.calories_burned,
      caloriesSource: w.calories_source,
      avgHrBpm: w.avg_hr_bpm,
      maxHrBpm: w.max_hr_bpm,
    });
    for (const smp of w.hr_samples) {
      const slot = tsUtcToLocalSlot(smp.ts_utc, w.tz_offset_min);
      hrSums[slot] = (hrSums[slot] ?? 0) + smp.bpm;
      hrCounts[slot] = (hrCounts[slot] ?? 0) + 1;
    }
  }

  const hrBySlot = hrSums.map((sum, i) => {
    const count = hrCounts[i] ?? 0;
    return count > 0 ? Math.round(sum / count) : null;
  });
  return { bands, hrBySlot };
}

export interface WeeklyAdherenceSummary {
  scheduledDays: number;
  completedScheduledDays: number;
  totalSessionsThisWeek: number;
  adherencePct: number | null;
}

export function computeWeeklyAdherence(
  schedule: WorkoutScheduleDto[],
  sessions: WorkoutSessionSummaryDto[],
  referenceIsoDate: string,
): WeeklyAdherenceSummary {
  const ref = new Date(`${referenceIsoDate}T00:00:00Z`);
  // JS getUTCDay(): 0=Sun..6=Sat -> convert to 0=Mon..6=Sun
  const jsDay = ref.getUTCDay();
  const mondayOffset = jsDay === 0 ? -6 : 1 - jsDay;
  const monday = new Date(ref);
  monday.setUTCDate(ref.getUTCDate() + mondayOffset);

  const weekDates: string[] = [];
  for (let i = 0; i < 7; i++) {
    const d = new Date(monday);
    d.setUTCDate(monday.getUTCDate() + i);
    weekDates.push(d.toISOString().slice(0, 10));
  }

  const weeklyByDow = new Map<number, number | null>();
  for (const s of schedule) {
    if (s.schedule_type === "weekly" && s.day_of_week !== null && s.is_active) {
      weeklyByDow.set(s.day_of_week, s.plan_id);
    }
  }
  const overridesByDate = new Map<string, number | null>();
  for (const s of schedule) {
    if (s.schedule_type === "date_override" && s.local_date && s.is_active) {
      overridesByDate.set(s.local_date, s.plan_id);
    }
  }

  const sessionDates = new Set(sessions.map((s) => s.local_date));
  let scheduledDays = 0;
  let completedScheduledDays = 0;
  let totalSessionsThisWeek = 0;

  for (let dow = 0; dow < 7; dow++) {
    const iso = weekDates[dow];
    if (!iso) continue;
    const planId = overridesByDate.has(iso) ? overridesByDate.get(iso) : weeklyByDow.get(dow);
    if (planId !== null && planId !== undefined) {
      scheduledDays += 1;
      if (sessionDates.has(iso)) {
        completedScheduledDays += 1;
      }
    }
  }

  const weekSet = new Set(weekDates);
  for (const s of sessions) {
    if (weekSet.has(s.local_date)) totalSessionsThisWeek += 1;
  }

  return {
    scheduledDays,
    completedScheduledDays,
    totalSessionsThisWeek,
    adherencePct:
      scheduledDays > 0 ? Math.round((completedScheduledDays / scheduledDays) * 100) : null,
  };
}
