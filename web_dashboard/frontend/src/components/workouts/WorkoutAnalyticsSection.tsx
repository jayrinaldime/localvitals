import { Award, TrendingUp } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import type { WorkoutExerciseDto } from "../../api/types";
import { useExerciseHistory, useWeeklyWorkoutVolume } from "../../api/workouts";
import {
  buildExerciseProgressionOption,
  buildWeeklyVolumeOption,
  formatWeightKg,
} from "../../utils/workoutCharts";
import { EChartBox } from "../charts/EChartBox";

interface WorkoutAnalyticsSectionProps {
  exercises: WorkoutExerciseDto[];
  units: "metric" | "imperial";
}

export function WorkoutAnalyticsSection({ exercises, units }: WorkoutAnalyticsSectionProps) {
  const [groupBy, setGroupBy] = useState<"muscle_group" | "target_muscle">("muscle_group");
  const [metric, setMetric] = useState<"sets" | "volume">("sets");
  const { data: weeklyVol } = useWeeklyWorkoutVolume(8);

  const strengthExercises = useMemo(
    () => exercises.filter((e) => !e.is_archived && e.muscle_group !== "cardio"),
    [exercises],
  );
  const [selectedExId, setSelectedExId] = useState<number | null>(null);

  useEffect(() => {
    const first = strengthExercises[0];
    if (selectedExId === null && first) {
      setSelectedExId(first.exercise_id);
    }
  }, [selectedExId, strengthExercises]);

  const { data: exHistory } = useExerciseHistory(selectedExId, 60);

  const volumeOption = useMemo(
    () => buildWeeklyVolumeOption(weeklyVol, groupBy, metric, units),
    [weeklyVol, groupBy, metric, units],
  );

  const progressionOption = useMemo(
    () => (exHistory ? buildExerciseProgressionOption(exHistory.recent_sets, units) : null),
    [exHistory, units],
  );

  return (
    <div className="grid grid-cols-1 xl:grid-cols-2 gap-4">
      {/* Weekly Muscle & Sub-Muscle Volume */}
      <div className="card p-4 flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-sm font-semibold">8-Week Muscle Volume</h2>
            <p className="text-xs" style={{ color: "var(--text-secondary)" }}>
              {weeklyVol
                ? `${weeklyVol.total_working_sets} working sets · ${formatWeightKg(weeklyVol.total_volume_kg, units)} total tonnage`
                : "Loading weekly volume…"}
            </p>
          </div>
          <div className="flex items-center gap-1.5 text-xs">
            <button
              type="button"
              onClick={() => setGroupBy("muscle_group")}
              className={`px-2 py-1 rounded border ${
                groupBy === "muscle_group"
                  ? "bg-sky-500/20 text-sky-300 border-sky-500/40"
                  : "border-transparent hover:opacity-80"
              }`}
            >
              Muscle Group
            </button>
            <button
              type="button"
              onClick={() => setGroupBy("target_muscle")}
              className={`px-2 py-1 rounded border ${
                groupBy === "target_muscle"
                  ? "bg-sky-500/20 text-sky-300 border-sky-500/40"
                  : "border-transparent hover:opacity-80"
              }`}
            >
              Sub-Muscle
            </button>
            <span className="mx-1 opacity-30">|</span>
            <button
              type="button"
              onClick={() => setMetric("sets")}
              className={`px-2 py-1 rounded border ${
                metric === "sets"
                  ? "bg-emerald-500/20 text-emerald-300 border-emerald-500/40"
                  : "border-transparent hover:opacity-80"
              }`}
            >
              Sets
            </button>
            <button
              type="button"
              onClick={() => setMetric("volume")}
              className={`px-2 py-1 rounded border ${
                metric === "volume"
                  ? "bg-emerald-500/20 text-emerald-300 border-emerald-500/40"
                  : "border-transparent hover:opacity-80"
              }`}
            >
              Tonnage
            </button>
          </div>
        </div>
        {weeklyVol && weeklyVol.weeks_breakdown.length > 0 ? (
          <EChartBox option={volumeOption} height={260} />
        ) : (
          <div
            className="h-[260px] flex items-center justify-center text-xs"
            style={{ color: "var(--text-secondary)" }}
          >
            Complete working sets to see weekly muscle volume.
          </div>
        )}
      </div>

      {/* Per-Exercise PR & Progression */}
      <div className="card p-4 flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Award className="w-4 h-4 text-amber-400" />
            <h2 className="text-sm font-semibold">Exercise PRs & Progression</h2>
          </div>
          <select
            aria-label="Select exercise for PR progression"
            value={selectedExId ?? ""}
            onChange={(e) => setSelectedExId(e.target.value ? Number(e.target.value) : null)}
            className="text-xs rounded-lg border px-2.5 py-1.5 bg-transparent max-w-[220px]"
            style={{ borderColor: "var(--border-subtle)" }}
          >
            {strengthExercises.map((ex) => (
              <option key={ex.exercise_id} value={ex.exercise_id}>
                {ex.name}
              </option>
            ))}
          </select>
        </div>

        {exHistory ? (
          <>
            <div className="grid grid-cols-3 gap-2 text-xs">
              <div
                className="p-2.5 rounded-lg border"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                <div style={{ color: "var(--text-secondary)" }}>Max Weight</div>
                <div className="text-sm font-semibold mt-0.5 tnum">
                  {exHistory.prs.max_weight_kg > 0
                    ? formatWeightKg(exHistory.prs.max_weight_kg, units)
                    : "—"}
                </div>
              </div>
              <div
                className="p-2.5 rounded-lg border"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                <div style={{ color: "var(--text-secondary)" }}>Max Reps @ Top</div>
                <div className="text-sm font-semibold mt-0.5 tnum">
                  {exHistory.prs.max_reps_at_max_weight > 0
                    ? `${exHistory.prs.max_reps_at_max_weight} reps`
                    : "—"}
                </div>
              </div>
              <div
                className="p-2.5 rounded-lg border"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                <div style={{ color: "var(--text-secondary)" }}>Est. Epley 1RM</div>
                <div className="text-sm font-semibold mt-0.5 tnum">
                  {exHistory.prs.best_epley_1rm_kg > 0
                    ? formatWeightKg(exHistory.prs.best_epley_1rm_kg, units)
                    : "—"}
                </div>
              </div>
            </div>
            {exHistory.ready_to_progress && (
              <div className="flex items-center gap-1.5 text-xs text-emerald-300 bg-emerald-500/10 border border-emerald-500/30 rounded-lg px-2.5 py-1.5">
                <TrendingUp className="w-3.5 h-3.5" />
                <span>Ready to increase weight on next session!</span>
              </div>
            )}
            {progressionOption && exHistory.recent_sets.length > 0 ? (
              <EChartBox option={progressionOption} height={190} />
            ) : (
              <div
                className="h-[190px] flex items-center justify-center text-xs"
                style={{ color: "var(--text-secondary)" }}
              >
                No logged sets for this exercise yet.
              </div>
            )}
          </>
        ) : (
          <div
            className="h-[240px] flex items-center justify-center text-xs"
            style={{ color: "var(--text-secondary)" }}
          >
            Select an exercise to inspect PRs and progression.
          </div>
        )}
      </div>
    </div>
  );
}
