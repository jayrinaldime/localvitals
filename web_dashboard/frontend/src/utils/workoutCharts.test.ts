import { describe, expect, it } from "vitest";
import {
  buildExerciseProgressionOption,
  buildTimelineWorkoutOverlays,
  buildWeeklyVolumeOption,
  computeWeeklyAdherence,
  isValidHttpsUrl,
} from "./workoutCharts";

describe("workoutCharts", () => {
  it("validates https:// URLs for exercise demos", () => {
    expect(isValidHttpsUrl("")).toBe(true);
    expect(isValidHttpsUrl("https://youtube.com/watch?v=abc")).toBe(true);
    expect(isValidHttpsUrl("http://youtube.com/watch?v=abc")).toBe(false);
    expect(isValidHttpsUrl("javascript:alert(1)")).toBe(false);
  });

  it("builds exercise progression option converting kg to lb when imperial", () => {
    const option = buildExerciseProgressionOption(
      [
        {
          session_id: 1,
          local_date: "2026-12-01",
          set_number: 1,
          set_type: "working",
          weight_kg: 100,
          reps: 5,
          duration_sec: null,
          epley_1rm_kg: 116.7,
          volume_kg: 500,
        },
      ],
      "imperial",
    ) as { series: Array<{ data: number[] }> };

    expect(option.series[0]?.data[0]).toBeCloseTo(220.5, 1);
    expect(option.series[1]?.data[0]).toBeCloseTo(257.3, 1);
  });

  it("builds stacked weekly volume chart grouped by muscle_group", () => {
    const option = buildWeeklyVolumeOption(
      {
        start_date: "2026-11-30",
        end_date: "2026-12-07",
        total_working_sets: 6,
        total_volume_kg: 1200,
        by_muscle_group: [],
        by_target_muscle: [],
        weeks_breakdown: [
          {
            week_start: "2026-11-30",
            week_end: "2026-12-06",
            total_working_sets: 6,
            total_volume_kg: 1200,
            by_muscle_group: [
              {
                muscle_group: "chest",
                target_muscle: null,
                working_sets: 6,
                total_volume_kg: 1200,
              },
            ],
            by_target_muscle: [],
          },
        ],
      },
      "muscle_group",
      "sets",
      "metric",
    ) as { series: Array<{ name: string; data: number[] }> };

    expect(option.series).toHaveLength(1);
    expect(option.series[0]?.name).toBe("Chest");
    expect(option.series[0]?.data).toEqual([6]);
  });

  it("maps workout sessions and 5s HR samples onto 24h timeline slots", () => {
    const startTs = Math.floor(Date.UTC(2026, 11, 7, 10, 0, 0) / 1000);
    const { bands, hrBySlot } = buildTimelineWorkoutOverlays([
      {
        session_id: 42,
        title: "Morning Run",
        workout_type: "cardio",
        workout_subtype: "treadmill",
        start_ts_utc: startTs,
        end_ts_utc: startTs + 1800,
        tz_offset_min: 0,
        active_duration_sec: 1800,
        calories_burned: 280,
        calories_source: "watch",
        avg_hr_bpm: 152,
        max_hr_bpm: 168,
        hr_samples: [
          { ts_utc: startTs + 10, bpm: 148, hr_zone: 3 },
          { ts_utc: startTs + 15, bpm: 156, hr_zone: 4 },
        ],
      },
    ]);

    expect(bands).toHaveLength(1);
    expect(bands[0]?.startSlot).toBe(120); // 10:00 = 600m / 5
    expect(bands[0]?.endSlot).toBe(126); // 10:30 = 630m / 5
    expect(hrBySlot[120]).toBe(152);
  });

  it("computes weekly schedule adherence with date overrides", () => {
    const adherence = computeWeeklyAdherence(
      [
        {
          schedule_id: 1,
          user_id: 1,
          client_uuid: null,
          schedule_type: "weekly",
          day_of_week: 0,
          local_date: null,
          plan_id: 10,
          slot_order: 0,
          is_active: true,
          notes: "",
          updated_utc: 1,
        },
        {
          schedule_id: 2,
          user_id: 1,
          client_uuid: null,
          schedule_type: "weekly",
          day_of_week: 2,
          local_date: null,
          plan_id: 11,
          slot_order: 0,
          is_active: true,
          notes: "",
          updated_utc: 1,
        },
      ],
      [
        {
          session_id: 1,
          user_id: 1,
          client_uuid: null,
          plan_id: 10,
          source_device_mac: null,
          local_date: "2026-12-07", // Monday
          tz_offset_min: 0,
          workout_type: "strength",
          workout_subtype: "gym",
          title: "Push",
          start_ts_utc: 1,
          end_ts_utc: 2,
          active_duration_sec: 1800,
          calories_burned: 200,
          calories_source: "estimated",
          distance_m: null,
          avg_speed_kmh: null,
          avg_incline_pct: null,
          avg_hr_bpm: 130,
          max_hr_bpm: 150,
          min_hr_bpm: 95,
          notes: "",
          item_count: 3,
          completed_item_count: 3,
          created_utc: 1,
          updated_utc: 1,
        },
      ],
      "2026-12-07",
    );

    expect(adherence.scheduledDays).toBe(2);
    expect(adherence.completedScheduledDays).toBe(1);
    expect(adherence.adherencePct).toBe(50);
  });
});
