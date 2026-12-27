import { Clock, Flame, Heart, Trash2, X } from "lucide-react";
import { useMemo } from "react";
import type { WorkoutExerciseDto } from "../../api/types";
import { useDeleteWorkoutSession, useWorkoutSessionDetail } from "../../api/workouts";
import { buildSessionHrOption, formatDurationSec, formatWeightKg } from "../../utils/workoutCharts";
import { EChartBox } from "../charts/EChartBox";

interface SessionDetailDrawerProps {
  sessionId: number | null;
  exercises: WorkoutExerciseDto[];
  units: "metric" | "imperial";
  onClose: () => void;
}

export function SessionDetailDrawer({
  sessionId,
  exercises,
  units,
  onClose,
}: SessionDetailDrawerProps) {
  const { data: detail, isLoading } = useWorkoutSessionDetail(sessionId);
  const deleteSession = useDeleteWorkoutSession();

  const exerciseById = useMemo(() => {
    const map = new Map<number, WorkoutExerciseDto>();
    for (const ex of exercises) map.set(ex.exercise_id, ex);
    return map;
  }, [exercises]);

  const hrOption = useMemo(
    () => (detail && detail.hr_samples.length > 0 ? buildSessionHrOption(detail.hr_samples) : null),
    [detail],
  );

  if (sessionId === null) return null;

  return (
    <dialog
      open
      className="fixed inset-0 z-50 m-0 h-full w-full max-w-none max-h-none flex justify-end bg-black/50 backdrop-blur-xs border-0 p-0"
      aria-label="Workout session details"
    >
      <div
        className="w-full max-w-2xl h-full overflow-y-auto border-l p-5 flex flex-col gap-4"
        style={{
          backgroundColor: "var(--bg-canvas)",
          borderColor: "var(--border-subtle)",
        }}
      >
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 className="text-lg font-semibold" style={{ color: "var(--text-primary)" }}>
              {detail?.title || "Workout Session"}
            </h2>
            {detail && (
              <div className="flex flex-wrap items-center gap-1.5 mt-1">
                <p className="text-xs" style={{ color: "var(--text-secondary)" }}>
                  {detail.local_date} · {detail.workout_type.toUpperCase()} ·{" "}
                  {detail.workout_subtype}
                </p>
                {detail.source_device_mac && (
                  <span className="text-[10px] font-semibold px-1.5 py-0.5 rounded-full bg-sky-500/15 text-sky-300 border border-sky-500/30">
                    Auto-detected
                  </span>
                )}
              </div>
            )}
          </div>
          <div className="flex items-center gap-2">
            {detail && (
              <button
                type="button"
                onClick={() => {
                  deleteSession.mutate(detail.session_id, { onSuccess: onClose });
                }}
                disabled={deleteSession.isPending}
                className="p-1.5 rounded-lg border text-rose-400 hover:bg-rose-500/10"
                style={{ borderColor: "var(--border-subtle)" }}
                title="Delete session"
              >
                <Trash2 className="w-4 h-4" />
              </button>
            )}
            <button
              type="button"
              onClick={onClose}
              className="p-1.5 rounded-lg border hover:opacity-80"
              style={{ borderColor: "var(--border-subtle)" }}
              aria-label="Close session detail"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>

        {isLoading && (
          <p className="text-sm" style={{ color: "var(--text-secondary)" }}>
            Loading session details…
          </p>
        )}

        {detail && (
          <>
            <div className="grid grid-cols-3 gap-3">
              <div className="card p-3">
                <div
                  className="flex items-center gap-1.5 text-xs"
                  style={{ color: "var(--text-secondary)" }}
                >
                  <Clock className="w-3.5 h-3.5 text-sky-400" />
                  <span>Duration</span>
                </div>
                <p className="text-base font-semibold mt-1 tnum">
                  {formatDurationSec(detail.active_duration_sec)}
                </p>
              </div>
              <div className="card p-3">
                <div
                  className="flex items-center gap-1.5 text-xs"
                  style={{ color: "var(--text-secondary)" }}
                >
                  <Flame className="w-3.5 h-3.5 text-amber-400" />
                  <span>Calories ({detail.calories_source})</span>
                </div>
                <p className="text-base font-semibold mt-1 tnum">
                  {detail.calories_burned !== null
                    ? `${Math.round(detail.calories_burned)} kcal`
                    : "—"}
                </p>
              </div>
              <div className="card p-3">
                <div
                  className="flex items-center gap-1.5 text-xs"
                  style={{ color: "var(--text-secondary)" }}
                >
                  <Heart className="w-3.5 h-3.5 text-rose-400" />
                  <span>Avg / Max HR</span>
                </div>
                <p className="text-base font-semibold mt-1 tnum">
                  {detail.avg_hr_bpm ? `${detail.avg_hr_bpm}` : "—"} /{" "}
                  {detail.max_hr_bpm ? `${detail.max_hr_bpm} bpm` : "—"}
                </p>
              </div>
            </div>

            {hrOption && (
              <div className="card p-3">
                <h3
                  className="text-xs font-medium uppercase tracking-wider mb-2"
                  style={{ color: "var(--text-secondary)" }}
                >
                  Session Heart Rate Trace ({detail.hr_samples.length} samples)
                </h3>
                <EChartBox option={hrOption} height={190} />
              </div>
            )}

            <div className="flex flex-col gap-3">
              <h3
                className="text-xs font-medium uppercase tracking-wider"
                style={{ color: "var(--text-secondary)" }}
              >
                Exercises & Sets ({detail.items.length})
              </h3>
              {detail.items.length === 0 ? (
                <p className="text-sm" style={{ color: "var(--text-secondary)" }}>
                  No exercise items recorded in this session.
                </p>
              ) : (
                detail.items
                  .slice()
                  .sort(
                    (a, b) =>
                      (a.execution_order ?? a.planned_order) -
                      (b.execution_order ?? b.planned_order),
                  )
                  .map((item, idx) => {
                    const ex = exerciseById.get(item.exercise_id);
                    return (
                      <div key={item.session_item_id} className="card p-3 flex flex-col gap-2">
                        <div className="flex items-center justify-between gap-2">
                          <div>
                            <span
                              className="text-xs mr-2 tnum"
                              style={{ color: "var(--text-secondary)" }}
                            >
                              #{idx + 1}
                            </span>
                            <span className="font-medium text-sm">
                              {ex?.name ?? `Exercise #${item.exercise_id}`}
                            </span>
                          </div>
                          <span
                            className={`text-[11px] px-2 py-0.5 rounded-full border ${
                              item.status === "completed"
                                ? "bg-emerald-500/15 text-emerald-300 border-emerald-500/30"
                                : "bg-slate-500/15 text-slate-300 border-slate-500/30"
                            }`}
                          >
                            {item.status}
                          </span>
                        </div>

                        {item.item_type === "cardio" && (
                          <div
                            className="text-xs flex flex-wrap gap-3 tnum"
                            style={{ color: "var(--text-secondary)" }}
                          >
                            {item.duration_sec !== null && (
                              <span>Duration: {formatDurationSec(item.duration_sec)}</span>
                            )}
                            {item.distance_m !== null && <span>Distance: {item.distance_m} m</span>}
                            {item.avg_speed_kmh !== null && (
                              <span>Speed: {item.avg_speed_kmh.toFixed(1)} km/h</span>
                            )}
                            {item.avg_incline_pct !== null && (
                              <span>Incline: {item.avg_incline_pct.toFixed(1)}%</span>
                            )}
                          </div>
                        )}

                        {item.sets.length > 0 && (
                          <div className="overflow-x-auto">
                            <table className="w-full text-xs">
                              <thead>
                                <tr
                                  className="text-left border-b"
                                  style={{
                                    borderColor: "var(--border-subtle)",
                                    color: "var(--text-secondary)",
                                  }}
                                >
                                  <th className="py-1 pr-2">Set</th>
                                  <th className="py-1 pr-2">Type</th>
                                  <th className="py-1 pr-2">Weight</th>
                                  <th className="py-1 pr-2">Reps / Hold</th>
                                  <th className="py-1 text-right">Volume</th>
                                </tr>
                              </thead>
                              <tbody>
                                {item.sets.map((st) => {
                                  const mult = ex?.weight_basis === "per_hand" ? 2 : 1;
                                  const volKg =
                                    st.reps && st.weight_kg > 0 ? st.weight_kg * st.reps * mult : 0;
                                  return (
                                    <tr
                                      key={st.set_id}
                                      className="border-b last:border-b-0 tnum"
                                      style={{ borderColor: "var(--border-subtle)" }}
                                    >
                                      <td className="py-1 pr-2">{st.set_number}</td>
                                      <td className="py-1 pr-2 capitalize">{st.set_type}</td>
                                      <td className="py-1 pr-2">
                                        {formatWeightKg(st.weight_kg, units)}
                                      </td>
                                      <td className="py-1 pr-2">
                                        {st.reps !== null
                                          ? `${st.reps} reps`
                                          : st.duration_sec !== null
                                            ? `${st.duration_sec}s`
                                            : "—"}
                                      </td>
                                      <td className="py-1 text-right">
                                        {volKg > 0 ? formatWeightKg(volKg, units) : "—"}
                                      </td>
                                    </tr>
                                  );
                                })}
                              </tbody>
                            </table>
                          </div>
                        )}
                      </div>
                    );
                  })
              )}
            </div>
          </>
        )}
      </div>
    </dialog>
  );
}
