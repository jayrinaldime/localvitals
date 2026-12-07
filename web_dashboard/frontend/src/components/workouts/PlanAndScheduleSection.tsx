import { Calendar, CheckCircle2, Pencil, Plus, Save, Sparkles, Trash2, X } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import type {
  WorkoutExerciseDto,
  WorkoutGoal,
  WorkoutPlanDto,
  WorkoutPlanItemUpsertRequest,
  WorkoutScheduleEntryRequest,
  WorkoutSessionSummaryDto,
  WorkoutType,
} from "../../api/types";
import {
  useCreateWorkoutPlan,
  useDeleteWorkoutPlan,
  useUpdateWorkoutPlan,
  useUpdateWorkoutSchedule,
  useWorkoutPlans,
  useWorkoutSchedule,
} from "../../api/workouts";
import { computeWeeklyAdherence } from "../../utils/workoutCharts";

const WEEKDAYS = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const GOALS: WorkoutGoal[] = [
  "hypertrophy",
  "strength",
  "fat_loss",
  "endurance",
  "general_fitness",
];
const TYPES: WorkoutType[] = ["strength", "cardio", "mixed"];

interface PlanAndScheduleSectionProps {
  exercises: WorkoutExerciseDto[];
  sessions: WorkoutSessionSummaryDto[];
  units: "metric" | "imperial";
}

export function PlanAndScheduleSection({
  exercises,
  sessions,
  units,
}: PlanAndScheduleSectionProps) {
  const { data: plans = [] } = useWorkoutPlans();
  const { data: schedule = [] } = useWorkoutSchedule();
  const createPlan = useCreateWorkoutPlan();
  const updatePlan = useUpdateWorkoutPlan();
  const deletePlan = useDeleteWorkoutPlan();
  const updateSchedule = useUpdateWorkoutSchedule();

  // Plan builder draft state (protected from background auto-refresh)
  const [editingPlanId, setEditingPlanId] = useState<number | null>(null);
  const [showPlanForm, setShowPlanForm] = useState(false);
  const [planName, setPlanName] = useState("");
  const [planType, setPlanType] = useState<WorkoutType>("strength");
  const [planGoal, setPlanGoal] = useState<WorkoutGoal>("hypertrophy");
  const [planGoalDesc, setPlanGoalDesc] = useState("");
  const [planItems, setPlanItems] = useState<WorkoutPlanItemUpsertRequest[]>([]);
  const [planError, setPlanError] = useState<string | null>(null);

  // Schedule draft state (protected from background auto-refresh via isScheduleDirty)
  const [weeklySlots, setWeeklySlots] = useState<Record<number, number | null>>({});
  const [dateOverrides, setDateOverrides] = useState<
    Array<{ local_date: string; plan_id: number | null }>
  >([]);
  const [newOverrideDate, setNewOverrideDate] = useState("");
  const [newOverridePlanId, setNewOverridePlanId] = useState<string>("");
  const [isScheduleDirty, setIsScheduleDirty] = useState(false);

  useEffect(() => {
    if (isScheduleDirty) return;
    const nextWeekly: Record<number, number | null> = {};
    const nextOverrides: Array<{ local_date: string; plan_id: number | null }> = [];
    for (const s of schedule) {
      if (s.schedule_type === "weekly" && s.day_of_week !== null && s.is_active) {
        nextWeekly[s.day_of_week] = s.plan_id;
      } else if (s.schedule_type === "date_override" && s.local_date && s.is_active) {
        nextOverrides.push({ local_date: s.local_date, plan_id: s.plan_id });
      }
    }
    setWeeklySlots(nextWeekly);
    setDateOverrides(nextOverrides);
  }, [schedule, isScheduleDirty]);

  const todayIso = useMemo(() => new Date().toISOString().slice(0, 10), []);
  const adherence = useMemo(
    () => computeWeeklyAdherence(schedule, sessions, todayIso),
    [schedule, sessions, todayIso],
  );

  const exerciseById = useMemo(() => {
    const m = new Map<number, WorkoutExerciseDto>();
    for (const ex of exercises) m.set(ex.exercise_id, ex);
    return m;
  }, [exercises]);

  const activeExercises = useMemo(() => exercises.filter((e) => !e.is_archived), [exercises]);

  const resetPlanForm = () => {
    setEditingPlanId(null);
    setPlanName("");
    setPlanType("strength");
    setPlanGoal("hypertrophy");
    setPlanGoalDesc("");
    setPlanItems([]);
    setPlanError(null);
    setShowPlanForm(false);
  };

  const openEditPlan = (plan: WorkoutPlanDto) => {
    setEditingPlanId(plan.plan_id);
    setPlanName(plan.name);
    setPlanType((plan.workout_type as WorkoutType) || "strength");
    setPlanGoal((plan.goal as WorkoutGoal) || "general_fitness");
    setPlanGoalDesc(plan.goal_description);
    setPlanItems(
      plan.items.map((it) => ({
        client_uuid: it.client_uuid,
        exercise_id: it.exercise_id,
        exercise_order: it.exercise_order,
        purpose: it.purpose,
        target_sets: it.target_sets,
        target_reps_min: it.target_reps_min,
        target_reps_max: it.target_reps_max,
        target_weight_kg: it.target_weight_kg,
        rest_sec: it.rest_sec,
        target_duration_sec: it.target_duration_sec,
        target_hr_zone: it.target_hr_zone,
      })),
    );
    setPlanError(null);
    setShowPlanForm(true);
  };

  const handleAddPlanItem = () => {
    const first = activeExercises[0];
    if (!first) return;
    setPlanItems((prev) => [
      ...prev,
      {
        exercise_id: first.exercise_id,
        exercise_order: prev.length,
        purpose: "",
        target_sets: first.muscle_group === "cardio" ? null : 3,
        target_reps_min: first.muscle_group === "cardio" ? null : 8,
        target_reps_max: first.muscle_group === "cardio" ? null : 12,
        target_weight_kg: null,
        rest_sec: first.muscle_group === "cardio" ? null : 90,
        target_duration_sec: first.muscle_group === "cardio" ? 1800 : null,
        target_hr_zone: first.muscle_group === "cardio" ? 2 : null,
      },
    ]);
  };

  const handleSavePlan = () => {
    if (!planName.trim()) {
      setPlanError("Plan name is required.");
      return;
    }
    setPlanError(null);
    const payload = {
      name: planName.trim(),
      workout_type: planType,
      goal: planGoal,
      goal_description: planGoalDesc.trim(),
      items: planItems.map((it, idx) => ({ ...it, exercise_order: idx })),
    };
    if (editingPlanId !== null) {
      updatePlan.mutate(
        { planId: editingPlanId, payload },
        { onSuccess: resetPlanForm, onError: (e) => setPlanError(e.message) },
      );
    } else {
      createPlan.mutate(payload, {
        onSuccess: resetPlanForm,
        onError: (e) => setPlanError(e.message),
      });
    }
  };

  const handleSaveSchedule = () => {
    const entries: WorkoutScheduleEntryRequest[] = [];
    for (let dow = 0; dow < 7; dow++) {
      const pid = weeklySlots[dow] ?? null;
      if (pid !== null) {
        entries.push({
          schedule_type: "weekly",
          day_of_week: dow,
          plan_id: pid,
          slot_order: 0,
          is_active: true,
        });
      }
    }
    for (const ov of dateOverrides) {
      entries.push({
        schedule_type: "date_override",
        local_date: ov.local_date,
        plan_id: ov.plan_id,
        slot_order: 0,
        is_active: true,
      });
    }
    updateSchedule.mutate(entries, {
      onSuccess: () => setIsScheduleDirty(false),
    });
  };

  return (
    <div className="flex flex-col gap-5">
      {/* Weekly Split Calendar & Adherence */}
      <div className="card p-4 flex flex-col gap-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <Calendar className="w-4 h-4 text-sky-400" />
            <div>
              <h2 className="text-sm font-semibold">Weekly Split Schedule</h2>
              <p className="text-xs" style={{ color: "var(--text-secondary)" }}>
                {adherence.adherencePct !== null
                  ? `This week: ${adherence.completedScheduledDays}/${adherence.scheduledDays} scheduled days (${adherence.adherencePct}% adherence)`
                  : `${adherence.totalSessionsThisWeek} sessions logged this week`}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            {isScheduleDirty && (
              <span className="text-xs text-amber-300">Unsaved schedule changes</span>
            )}
            <button
              type="button"
              onClick={handleSaveSchedule}
              disabled={!isScheduleDirty || updateSchedule.isPending}
              className="text-xs px-3 py-1.5 rounded-lg bg-sky-500 text-slate-950 font-medium flex items-center gap-1.5 disabled:opacity-40"
            >
              <Save className="w-3.5 h-3.5" />
              <span>Save Schedule</span>
            </button>
          </div>
        </div>

        <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-7 gap-2.5">
          {WEEKDAYS.map((day, dow) => (
            <div
              key={day}
              className="p-2.5 rounded-lg border flex flex-col gap-1.5"
              style={{ borderColor: "var(--border-subtle)" }}
            >
              <span className="text-xs font-semibold">{day}</span>
              <select
                aria-label={`${day} workout plan`}
                value={weeklySlots[dow] ?? ""}
                onChange={(e) => {
                  const val = e.target.value ? Number(e.target.value) : null;
                  setWeeklySlots((prev) => ({ ...prev, [dow]: val }));
                  setIsScheduleDirty(true);
                }}
                className="text-xs px-2 py-1 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                <option value="">Rest Day</option>
                {plans.map((p) => (
                  <option key={p.plan_id} value={p.plan_id}>
                    {p.name}
                  </option>
                ))}
              </select>
            </div>
          ))}
        </div>

        {/* Date Overrides */}
        <div
          className="flex flex-wrap items-center gap-2 pt-2 border-t text-xs"
          style={{ borderColor: "var(--border-subtle)" }}
        >
          <span style={{ color: "var(--text-secondary)" }}>Date Overrides:</span>
          {dateOverrides.map((ov) => (
            <span
              key={ov.local_date}
              className="inline-flex items-center gap-1.5 px-2 py-1 rounded-full border"
              style={{ borderColor: "var(--border-subtle)" }}
            >
              <span>
                {ov.local_date}:{" "}
                {ov.plan_id === null
                  ? "Rest"
                  : (plans.find((p) => p.plan_id === ov.plan_id)?.name ?? `Plan #${ov.plan_id}`)}
              </span>
              <button
                type="button"
                onClick={() => {
                  setDateOverrides((prev) => prev.filter((x) => x.local_date !== ov.local_date));
                  setIsScheduleDirty(true);
                }}
                className="opacity-70 hover:opacity-100"
              >
                <X className="w-3 h-3" />
              </button>
            </span>
          ))}
          <input
            type="date"
            value={newOverrideDate}
            onChange={(e) => setNewOverrideDate(e.target.value)}
            className="px-2 py-1 rounded border bg-transparent"
            style={{ borderColor: "var(--border-subtle)" }}
          />
          <select
            value={newOverridePlanId}
            onChange={(e) => setNewOverridePlanId(e.target.value)}
            className="px-2 py-1 rounded border bg-transparent"
            style={{ borderColor: "var(--border-subtle)" }}
          >
            <option value="">Rest Day</option>
            {plans.map((p) => (
              <option key={p.plan_id} value={String(p.plan_id)}>
                {p.name}
              </option>
            ))}
          </select>
          <button
            type="button"
            onClick={() => {
              if (!newOverrideDate) return;
              const pid = newOverridePlanId ? Number(newOverridePlanId) : null;
              setDateOverrides((prev) => [
                ...prev.filter((x) => x.local_date !== newOverrideDate),
                { local_date: newOverrideDate, plan_id: pid },
              ]);
              setNewOverrideDate("");
              setIsScheduleDirty(true);
            }}
            className="px-2.5 py-1 rounded border hover:opacity-80"
            style={{ borderColor: "var(--border-subtle)" }}
          >
            + Override
          </button>
        </div>
      </div>

      {/* Workout Plans */}
      <div className="flex items-center justify-between">
        <h2 className="text-sm font-semibold">Workout Plans ({plans.length})</h2>
        <button
          type="button"
          onClick={() => {
            resetPlanForm();
            setShowPlanForm(true);
          }}
          className="text-xs px-3 py-1.5 rounded-lg bg-sky-500 text-slate-950 font-medium flex items-center gap-1.5"
        >
          <Plus className="w-3.5 h-3.5" />
          <span>New Plan</span>
        </button>
      </div>

      {showPlanForm && (
        <div className="card p-4 flex flex-col gap-3 border-sky-500/40">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold">
              {editingPlanId !== null ? "Edit Workout Plan" : "Create Workout Plan"}
            </h3>
            <button
              type="button"
              onClick={resetPlanForm}
              className="p-1 opacity-70 hover:opacity-100"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
          {planError && <p className="text-xs text-rose-400">{planError}</p>}
          <div className="grid grid-cols-1 md:grid-cols-3 gap-3 text-xs">
            <label className="flex flex-col gap-1">
              <span>Plan Name *</span>
              <input
                type="text"
                value={planName}
                onChange={(e) => setPlanName(e.target.value)}
                placeholder="e.g. Push Day A"
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span>Type</span>
              <select
                value={planType}
                onChange={(e) => setPlanType(e.target.value as WorkoutType)}
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                {TYPES.map((t) => (
                  <option key={t} value={t}>
                    {t}
                  </option>
                ))}
              </select>
            </label>
            <label className="flex flex-col gap-1">
              <span>Goal</span>
              <select
                value={planGoal}
                onChange={(e) => setPlanGoal(e.target.value as WorkoutGoal)}
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                {GOALS.map((g) => (
                  <option key={g} value={g}>
                    {g.replace("_", " ")}
                  </option>
                ))}
              </select>
            </label>
          </div>
          <label className="flex flex-col gap-1 text-xs">
            <span>Goal / Why Description</span>
            <textarea
              rows={2}
              value={planGoalDesc}
              onChange={(e) => setPlanGoalDesc(e.target.value)}
              placeholder="Explain why this plan is structured this way..."
              className="px-2.5 py-1.5 rounded border bg-transparent"
              style={{ borderColor: "var(--border-subtle)" }}
            />
          </label>

          <div className="flex flex-col gap-2">
            <div className="flex items-center justify-between text-xs">
              <span className="font-medium">Plan Exercises ({planItems.length})</span>
              <button
                type="button"
                onClick={handleAddPlanItem}
                className="px-2.5 py-1 rounded border hover:opacity-80"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                + Add Exercise
              </button>
            </div>
            {planItems.map((it, idx) => (
              <div
                key={`${it.exercise_id}-${idx}`}
                className="p-2.5 rounded-lg border grid grid-cols-2 md:grid-cols-7 gap-2 items-center text-xs"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                <select
                  value={it.exercise_id}
                  onChange={(e) => {
                    const eid = Number(e.target.value);
                    setPlanItems((prev) =>
                      prev.map((row, i) => (i === idx ? { ...row, exercise_id: eid } : row)),
                    );
                  }}
                  className="col-span-2 px-2 py-1 rounded border bg-transparent"
                  style={{ borderColor: "var(--border-subtle)" }}
                >
                  {activeExercises.map((ex) => (
                    <option key={ex.exercise_id} value={ex.exercise_id}>
                      {ex.name}
                    </option>
                  ))}
                </select>
                <input
                  type="number"
                  min={1}
                  value={it.target_sets ?? ""}
                  placeholder="Sets"
                  onChange={(e) =>
                    setPlanItems((prev) =>
                      prev.map((row, i) =>
                        i === idx
                          ? { ...row, target_sets: e.target.value ? Number(e.target.value) : null }
                          : row,
                      ),
                    )
                  }
                  className="px-2 py-1 rounded border bg-transparent"
                  style={{ borderColor: "var(--border-subtle)" }}
                />
                <input
                  type="number"
                  min={1}
                  value={it.target_reps_min ?? ""}
                  placeholder="Min reps"
                  onChange={(e) =>
                    setPlanItems((prev) =>
                      prev.map((row, i) =>
                        i === idx
                          ? {
                              ...row,
                              target_reps_min: e.target.value ? Number(e.target.value) : null,
                            }
                          : row,
                      ),
                    )
                  }
                  className="px-2 py-1 rounded border bg-transparent"
                  style={{ borderColor: "var(--border-subtle)" }}
                />
                <input
                  type="number"
                  min={1}
                  value={it.target_reps_max ?? ""}
                  placeholder="Max reps"
                  onChange={(e) =>
                    setPlanItems((prev) =>
                      prev.map((row, i) =>
                        i === idx
                          ? {
                              ...row,
                              target_reps_max: e.target.value ? Number(e.target.value) : null,
                            }
                          : row,
                      ),
                    )
                  }
                  className="px-2 py-1 rounded border bg-transparent"
                  style={{ borderColor: "var(--border-subtle)" }}
                />
                <input
                  type="text"
                  value={it.purpose ?? ""}
                  placeholder="Purpose"
                  onChange={(e) =>
                    setPlanItems((prev) =>
                      prev.map((row, i) => (i === idx ? { ...row, purpose: e.target.value } : row)),
                    )
                  }
                  className="px-2 py-1 rounded border bg-transparent"
                  style={{ borderColor: "var(--border-subtle)" }}
                />
                <button
                  type="button"
                  onClick={() => setPlanItems((prev) => prev.filter((_, i) => i !== idx))}
                  className="p-1 text-rose-400 justify-self-end"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                </button>
              </div>
            ))}
          </div>

          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={resetPlanForm}
              className="text-xs px-3 py-1.5 rounded-lg border"
              style={{ borderColor: "var(--border-subtle)" }}
            >
              Cancel
            </button>
            <button
              type="button"
              onClick={handleSavePlan}
              disabled={createPlan.isPending || updatePlan.isPending}
              className="text-xs px-3 py-1.5 rounded-lg bg-sky-500 text-slate-950 font-medium"
            >
              Save Plan
            </button>
          </div>
        </div>
      )}

      <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
        {plans.map((p) => (
          <div key={p.plan_id} className="card p-4 flex flex-col gap-2">
            <div className="flex items-start justify-between gap-2">
              <div>
                <div className="flex items-center gap-2">
                  <h3 className="text-sm font-semibold">{p.name}</h3>
                  {p.source === "ai_generated" && (
                    <span className="inline-flex items-center gap-1 text-[10px] px-1.5 py-0.5 rounded-full bg-violet-500/15 text-violet-300 border border-violet-500/30">
                      <Sparkles className="w-2.5 h-2.5" />
                      AI
                    </span>
                  )}
                </div>
                <p className="text-xs capitalize" style={{ color: "var(--text-secondary)" }}>
                  {p.workout_type} · {p.goal.replace("_", " ")} · {p.items.length} exercises
                </p>
              </div>
              <div className="flex items-center gap-1">
                <button
                  type="button"
                  onClick={() => openEditPlan(p)}
                  className="p-1 hover:opacity-80"
                >
                  <Pencil className="w-3.5 h-3.5" />
                </button>
                <button
                  type="button"
                  onClick={() => deletePlan.mutate(p.plan_id)}
                  className="p-1 text-rose-400 hover:opacity-80"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                </button>
              </div>
            </div>
            {p.goal_description && (
              <p className="text-xs" style={{ color: "var(--text-secondary)" }}>
                {p.goal_description}
              </p>
            )}
            <div className="flex flex-col gap-1 mt-1">
              {p.items.map((it) => {
                const ex = exerciseById.get(it.exercise_id);
                const weightText =
                  it.target_weight_kg !== null
                    ? ` @ ${units === "imperial" ? `${(it.target_weight_kg * 2.20462).toFixed(0)}lb` : `${it.target_weight_kg}kg`}`
                    : "";
                return (
                  <div
                    key={it.plan_item_id}
                    className="text-xs flex items-center justify-between gap-2 py-0.5 border-b last:border-b-0"
                    style={{ borderColor: "var(--border-subtle)" }}
                  >
                    <span className="flex items-center gap-1.5">
                      <CheckCircle2 className="w-3 h-3 text-sky-400 shrink-0" />
                      <span>{ex?.name ?? `Exercise #${it.exercise_id}`}</span>
                    </span>
                    <span className="tnum" style={{ color: "var(--text-secondary)" }}>
                      {it.target_sets
                        ? `${it.target_sets}×${it.target_reps_min ?? "?"}-${it.target_reps_max ?? "?"}${weightText}`
                        : it.target_duration_sec
                          ? `${Math.round(it.target_duration_sec / 60)}m${it.target_hr_zone ? ` Z${it.target_hr_zone}` : ""}`
                          : "—"}
                    </span>
                  </div>
                );
              })}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
