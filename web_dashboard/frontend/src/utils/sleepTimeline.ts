import type { DailyNoteResponse, SleepSessionData } from "../api/types";

export interface SleepStageMeta {
  key: "deep" | "light" | "rem" | "awake" | "nap";
  label: string;
  color: string;
  level: number;
}

export const SLEEP_STAGE_META: Record<string, SleepStageMeta> = {
  deep: { key: "deep", label: "Deep Sleep", color: "#3b82f6", level: 1 },
  light: { key: "light", label: "Light Sleep", color: "#60a5fa", level: 2 },
  nap: { key: "nap", label: "Nap", color: "#2dd4bf", level: 2 },
  rem: { key: "rem", label: "REM Sleep", color: "#a855f7", level: 3 },
  awake: { key: "awake", label: "Awake (in sleep)", color: "#f97316", level: 4 },
};

export interface SleepSlotInfo {
  stage: string;
  label: string;
  color: string;
  level: number;
  isNap: boolean;
  segStartLabel: string;
  segEndLabel: string;
  segDurationMin: number;
  sessionStartLabel: string;
  sessionEndLabel: string;
  sessionTotalMin: number;
}

export interface LoggedSleepBand {
  startSlot: number;
  endSlot: number;
  startLabel: string;
  endLabel: string;
  label: string;
  isNap: boolean;
}

export interface SleepSwimlaneRun {
  startSlot: number;
  endSlot: number;
  /** 0=Deep, 1=Light/Nap, 2=REM, 3=Awake */
  yIndex: number;
  stage: string;
  color: string;
}

/** Merge adjacent 5-min slots with the same stage into contiguous horizontal pills. */
export function buildSleepSwimlaneRuns(slots: Array<SleepSlotInfo | null>): SleepSwimlaneRun[] {
  const runs: SleepSwimlaneRun[] = [];
  let current: SleepSwimlaneRun | null = null;

  for (let i = 0; i < slots.length; i++) {
    const slot = slots[i];
    if (!slot) {
      if (current) {
        runs.push(current);
        current = null;
      }
      continue;
    }
    const yIndex = Math.max(0, Math.min(3, slot.level - 1));
    if (current && current.stage === slot.stage && current.endSlot === i - 1) {
      current.endSlot = i;
    } else {
      if (current) runs.push(current);
      current = {
        startSlot: i,
        endSlot: i,
        yIndex,
        stage: slot.stage,
        color: slot.color,
      };
    }
  }
  if (current) runs.push(current);
  return runs;
}

function fmtUtcClock(tsUtc: number, tzOffsetMin: number): string {
  const d = new Date((tsUtc + tzOffsetMin * 60) * 1000);
  return `${String(d.getUTCHours()).padStart(2, "0")}:${String(d.getUTCMinutes()).padStart(2, "0")}`;
}

function hhmmToSlot(hhmm: string): number | null {
  const [h, m] = hhmm.split(":").map(Number);
  if (h === undefined || m === undefined || Number.isNaN(h) || Number.isNaN(m)) return null;
  const totalMin = h * 60 + m;
  return Math.max(0, Math.min(287, Math.floor(totalMin / 5)));
}

/**
 * Project watch sleep sessions & segments onto the 288 5-minute buckets (00:00..23:55)
 * of `localDate` so Sleep aligns 1:1 with Heart Rate, Energy, Activity, Stress/HRV, and SpO2.
 */
export function buildSleep5mTimeline(
  localDate: string,
  sessions: SleepSessionData[],
): Array<SleepSlotInfo | null> {
  const slots: Array<SleepSlotInfo | null> = Array(288).fill(null);
  const [y, m, d] = localDate.split("-").map(Number);
  if (y === undefined || m === undefined || d === undefined) return slots;
  const midnightUtcBase = Date.UTC(y, m - 1, d) / 1000;

  for (const session of sessions) {
    const dayStartUtc = midnightUtcBase - session.tz_offset_min * 60;
    const sessionStartLabel = fmtUtcClock(session.start_ts_utc, session.tz_offset_min);
    const sessionEndLabel = fmtUtcClock(session.end_ts_utc, session.tz_offset_min);

    const segments =
      session.segments.length > 0
        ? session.segments
        : [
            {
              seq_index: 0,
              stage: session.is_nap ? "nap" : "light",
              start_ts_utc: session.start_ts_utc,
              duration_min: Math.max(
                1,
                session.total_min || Math.round((session.end_ts_utc - session.start_ts_utc) / 60),
              ),
            },
          ];

    for (const seg of segments) {
      const segStart = seg.start_ts_utc;
      const segEnd = segStart + seg.duration_min * 60;
      const stageKey = session.is_nap && seg.stage !== "awake" ? "nap" : seg.stage;
      const meta = SLEEP_STAGE_META[stageKey] ?? SLEEP_STAGE_META.light;
      if (!meta) continue;

      const startSlot = Math.max(0, Math.floor((segStart - dayStartUtc) / 300));
      const endSlot = Math.min(287, Math.floor((segEnd - 1 - dayStartUtc) / 300));
      if (endSlot < 0 || startSlot > 287 || startSlot > endSlot) continue;

      const info: SleepSlotInfo = {
        stage: meta.key,
        label: meta.label,
        color: meta.color,
        level: meta.level,
        isNap: session.is_nap,
        segStartLabel: fmtUtcClock(segStart, session.tz_offset_min),
        segEndLabel: fmtUtcClock(segEnd, session.tz_offset_min),
        segDurationMin: seg.duration_min,
        sessionStartLabel,
        sessionEndLabel,
        sessionTotalMin: session.total_min,
      };

      for (let i = startSlot; i <= endSlot; i++) {
        // Main sleep takes precedence over nap if overlapping; otherwise later segment wins
        if (!slots[i] || !session.is_nap) {
          slots[i] = info;
        }
      }
    }
  }

  return slots;
}

/**
 * Convert user-logged Actual Sleep & Naps from DailyNoteResponse into 5-min slot bands
 * for overlay on the 24-hour Sleep timeline.
 */
export function buildLoggedSleepBands(note: DailyNoteResponse | undefined): LoggedSleepBand[] {
  if (!note || !note.exists) return [];
  const bands: LoggedSleepBand[] = [];

  const effStart =
    note.actual_sleep_start ?? (note.actual_sleep_end ? note.watch_sleep_start : null);
  const effEnd = note.actual_sleep_end ?? (note.actual_sleep_start ? note.watch_sleep_end : null);

  if (effStart && effEnd) {
    const startSlot = hhmmToSlot(effStart);
    const endSlot = hhmmToSlot(effEnd);
    if (startSlot !== null && endSlot !== null && startSlot !== endSlot) {
      // If start > end (e.g. 23:30 -> 07:15), overnight sleep on this local_date spans 00:00 -> end
      const clampedStart = startSlot > endSlot ? 0 : startSlot;
      bands.push({
        startSlot: clampedStart,
        endSlot,
        startLabel: effStart,
        endLabel: effEnd,
        label: `Logged sleep (${effStart} → ${effEnd})`,
        isNap: false,
      });
    }
  }

  for (const nap of note.nap_windows ?? []) {
    const startSlot = hhmmToSlot(nap.start);
    const endSlot = hhmmToSlot(nap.end);
    if (startSlot !== null && endSlot !== null && endSlot > startSlot) {
      bands.push({
        startSlot,
        endSlot,
        startLabel: nap.start,
        endLabel: nap.end,
        label: nap.note
          ? `Logged nap: ${nap.note} (${nap.start} → ${nap.end})`
          : `Logged nap (${nap.start} → ${nap.end})`,
        isNap: true,
      });
    }
  }

  return bands;
}
