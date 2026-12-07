import { Dumbbell, Flame, Heart } from "lucide-react";
import { useMemo, useState } from "react";
import { useMeta } from "../api/client";
import { useWorkoutExercises, useWorkoutSessions } from "../api/workouts";
import { ExerciseCatalogSection } from "../components/workouts/ExerciseCatalogSection";
import { PlanAndScheduleSection } from "../components/workouts/PlanAndScheduleSection";
import { SessionDetailDrawer } from "../components/workouts/SessionDetailDrawer";
import { WorkoutAnalyticsSection } from "../components/workouts/WorkoutAnalyticsSection";
import { formatDurationSec } from "../utils/workoutCharts";

type WorkoutTab = "history" | "plans" | "exercises";
type TypeFilter = "all" | "strength" | "cardio" | "mixed";

export function WorkoutsPage() {
  const { data: meta } = useMeta();
  const units = (meta?.active_user?.unit_system as "metric" | "imperial") || "metric";
  const { data: exercises = [] } = useWorkoutExercises(false);
  const { data: sessions = [], isLoading: isLoadingSessions } = useWorkoutSessions(
    undefined,
    undefined,
    100,
  );

  const [tab, setTab] = useState<WorkoutTab>("history");
  const [typeFilter, setTypeFilter] = useState<TypeFilter>("all");
  const [selectedSessionId, setSelectedSessionId] = useState<number | null>(null);

  const filteredSessions = useMemo(() => {
    if (typeFilter === "all") return sessions;
    return sessions.filter((s) => s.workout_type === typeFilter);
  }, [sessions, typeFilter]);

  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <Dumbbell className="w-5 h-5 text-sky-400" />
          <div>
            <h1 className="text-lg font-semibold tracking-tight">Workouts & Gym</h1>
            <p className="text-xs" style={{ color: "var(--text-secondary)" }}>
              Session history, PRs, 8-week muscle volume, and weekly split builder
            </p>
          </div>
        </div>

        <div
          className="inline-flex rounded-lg p-0.5 border text-xs"
          style={{ borderColor: "var(--border-subtle)" }}
        >
          {(
            [
              { id: "history", label: "History & PRs" },
              { id: "plans", label: "Plans & Schedule" },
              { id: "exercises", label: `Exercises (${exercises.length})` },
            ] as Array<{ id: WorkoutTab; label: string }>
          ).map((t) => (
            <button
              key={t.id}
              type="button"
              onClick={() => setTab(t.id)}
              className={`px-3 py-1.5 rounded-md font-medium transition-colors ${
                tab === t.id ? "bg-sky-500/20 text-sky-300" : "hover:opacity-80"
              }`}
            >
              {t.label}
            </button>
          ))}
        </div>
      </div>

      {tab === "history" && (
        <div className="flex flex-col gap-5">
          <WorkoutAnalyticsSection exercises={exercises} units={units} />

          <div className="card p-4 flex flex-col gap-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="text-sm font-semibold">Session History</h2>
              <div className="flex items-center gap-1 text-xs">
                {(["all", "strength", "cardio", "mixed"] as TypeFilter[]).map((tf) => (
                  <button
                    key={tf}
                    type="button"
                    onClick={() => setTypeFilter(tf)}
                    className={`px-2.5 py-1 rounded border capitalize ${
                      typeFilter === tf
                        ? "bg-sky-500/20 text-sky-300 border-sky-500/40"
                        : "border-transparent hover:opacity-80"
                    }`}
                  >
                    {tf}
                  </button>
                ))}
              </div>
            </div>

            {isLoadingSessions ? (
              <p className="text-xs" style={{ color: "var(--text-secondary)" }}>
                Loading workout sessions…
              </p>
            ) : filteredSessions.length === 0 ? (
              <p className="text-xs py-6 text-center" style={{ color: "var(--text-secondary)" }}>
                No workout sessions recorded yet. Log a workout on Android or via the API.
              </p>
            ) : (
              <div
                className="flex flex-col divide-y"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                {filteredSessions.map((s) => (
                  <button
                    key={s.session_id}
                    type="button"
                    onClick={() => setSelectedSessionId(s.session_id)}
                    className="py-3 px-2 flex flex-wrap items-center justify-between gap-3 text-left hover:bg-white/5 rounded-lg transition-colors"
                  >
                    <div>
                      <div className="flex items-center gap-2">
                        <span className="font-medium text-sm">{s.title || s.workout_subtype}</span>
                        <span className="text-[10px] uppercase px-2 py-0.5 rounded-full bg-sky-500/15 text-sky-300 border border-sky-500/30">
                          {s.workout_type}
                        </span>
                      </div>
                      <p className="text-xs mt-0.5 tnum" style={{ color: "var(--text-secondary)" }}>
                        {s.local_date} · {formatDurationSec(s.active_duration_sec)}
                        {s.item_count > 0
                          ? ` · ${s.completed_item_count}/${s.item_count} exercises`
                          : ""}
                      </p>
                    </div>

                    <div className="flex items-center gap-4 text-xs tnum">
                      {s.calories_burned !== null && (
                        <span className="flex items-center gap-1">
                          <Flame className="w-3.5 h-3.5 text-amber-400" />
                          <span>
                            {Math.round(s.calories_burned)} kcal ({s.calories_source})
                          </span>
                        </span>
                      )}
                      {(s.avg_hr_bpm !== null || s.max_hr_bpm !== null) && (
                        <span className="flex items-center gap-1">
                          <Heart className="w-3.5 h-3.5 text-rose-400" />
                          <span>
                            {s.avg_hr_bpm ?? "—"}/{s.max_hr_bpm ?? "—"} bpm
                          </span>
                        </span>
                      )}
                    </div>
                  </button>
                ))}
              </div>
            )}
          </div>
        </div>
      )}

      {tab === "plans" && (
        <PlanAndScheduleSection exercises={exercises} sessions={sessions} units={units} />
      )}

      {tab === "exercises" && <ExerciseCatalogSection exercises={exercises} />}

      <SessionDetailDrawer
        sessionId={selectedSessionId}
        exercises={exercises}
        units={units}
        onClose={() => setSelectedSessionId(null)}
      />
    </div>
  );
}
