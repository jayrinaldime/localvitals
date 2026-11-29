import { describe, expect, it } from "vitest";
import type { DailyNoteResponse, SleepSessionData } from "../api/types";
import {
  buildLoggedSleepBands,
  buildSleep5mTimeline,
  buildSleepSwimlaneRuns,
} from "./sleepTimeline";

describe("sleepTimeline helpers", () => {
  it("projects overnight watch sleep segments onto 00:00..23:55 5-min slots", () => {
    // 2026-11-29 00:00 JST (UTC+9, tz_offset_min=540) = 2026-11-28 15:00 UTC
    const dayStartUtc = Date.UTC(2026, 10, 29, 0, 0, 0) / 1000 - 540 * 60;
    const sessions: SleepSessionData[] = [
      {
        session_id: 1,
        local_date: "2026-11-29",
        is_nap: false,
        start_ts_utc: dayStartUtc - 1800, // 23:30 previous night
        end_ts_utc: dayStartUtc + 3600 * 2, // 02:00 today
        tz_offset_min: 540,
        total_min: 150,
        deep_min: 60,
        light_min: 90,
        rem_min: 0,
        awake_min: 0,
        efficiency_pct: 100,
        segments: [
          {
            seq_index: 0,
            stage: "light",
            start_ts_utc: dayStartUtc - 1800, // 23:30 -> 00:30
            duration_min: 60,
          },
          {
            seq_index: 1,
            stage: "deep",
            start_ts_utc: dayStartUtc + 1800, // 00:30 -> 01:30
            duration_min: 60,
          },
          {
            seq_index: 2,
            stage: "rem",
            start_ts_utc: dayStartUtc + 5400, // 01:30 -> 02:00
            duration_min: 30,
          },
        ],
      },
    ];

    const timeline = buildSleep5mTimeline("2026-11-29", sessions);
    expect(timeline).toHaveLength(288);
    // 00:00..00:25 (slots 0..5) should be light
    expect(timeline[0]?.stage).toBe("light");
    expect(timeline[5]?.stage).toBe("light");
    // 00:30..01:25 (slots 6..17) should be deep
    expect(timeline[6]?.stage).toBe("deep");
    expect(timeline[17]?.stage).toBe("deep");
    // 01:30..01:55 (slots 18..23) should be rem
    expect(timeline[18]?.stage).toBe("rem");
    expect(timeline[23]?.stage).toBe("rem");
    // 02:00 (slot 24) should be null
    expect(timeline[24]).toBeNull();

    const runs = buildSleepSwimlaneRuns(timeline);
    expect(runs).toEqual([
      { startSlot: 0, endSlot: 5, yIndex: 1, stage: "light", color: "#60a5fa" },
      { startSlot: 6, endSlot: 17, yIndex: 0, stage: "deep", color: "#3b82f6" },
      { startSlot: 18, endSlot: 23, yIndex: 2, stage: "rem", color: "#a855f7" },
    ]);
  });

  it("maps logged overnight actual sleep and naps to slot bands", () => {
    const note: DailyNoteResponse = {
      local_date: "2026-11-29",
      exists: true,
      actual_sleep_start: "23:30",
      actual_sleep_end: "07:15",
      actual_sleep_duration_min: 465,
      actual_sleep_quality: 4,
      nap_windows: [{ start: "14:00", end: "14:30", note: "power nap" }],
      tags: [],
      notes: "",
      watch_sleep_total_min: null,
      watch_sleep_start: null,
      watch_sleep_end: null,
      created_utc: 1,
      updated_utc: 1,
    };

    const bands = buildLoggedSleepBands(note);
    expect(bands).toHaveLength(2);
    expect(bands[0]?.startSlot).toBe(0); // overnight clamped to 00:00
    expect(bands[0]?.endSlot).toBe(87); // 07:15
    expect(bands[0]?.isNap).toBe(false);
    expect(bands[1]?.startSlot).toBe(168); // 14:00
    expect(bands[1]?.endSlot).toBe(174); // 14:30
    expect(bands[1]?.isNap).toBe(true);
  });
});
