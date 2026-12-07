import { ExternalLink, Pencil, Plus, Search, Sparkles, Trash2, X } from "lucide-react";
import { useMemo, useState } from "react";
import type { WeightBasis, WorkoutExerciseDto } from "../../api/types";
import {
  useCreateWorkoutExercise,
  useDeleteWorkoutExercise,
  useSeedStarterExercises,
  useUpdateWorkoutExercise,
} from "../../api/workouts";
import { formatMuscleLabel, isValidHttpsUrl } from "../../utils/workoutCharts";

const MUSCLE_GROUPS = ["chest", "back", "shoulders", "arms", "legs", "core", "cardio", "full_body"];

const EQUIPMENT_TYPES = [
  "machine",
  "cable",
  "dumbbell",
  "barbell",
  "bodyweight",
  "cardio_machine",
  "other",
];

interface ExerciseCatalogSectionProps {
  exercises: WorkoutExerciseDto[];
}

export function ExerciseCatalogSection({ exercises }: ExerciseCatalogSectionProps) {
  const seedStarter = useSeedStarterExercises();
  const createExercise = useCreateWorkoutExercise();
  const updateExercise = useUpdateWorkoutExercise();
  const deleteExercise = useDeleteWorkoutExercise();

  const [search, setSearch] = useState("");
  const [muscleFilter, setMuscleFilter] = useState<string>("all");
  const [editingId, setEditingId] = useState<number | null>(null);
  const [showForm, setShowForm] = useState(false);

  const [name, setName] = useState("");
  const [muscleGroup, setMuscleGroup] = useState("chest");
  const [targetMuscle, setTargetMuscle] = useState("");
  const [equipmentType, setEquipmentType] = useState("machine");
  const [weightBasis, setWeightBasis] = useState<WeightBasis>("total");
  const [machineNotes, setMachineNotes] = useState("");
  const [formCues, setFormCues] = useState("");
  const [demoVideoUrl, setDemoVideoUrl] = useState("");
  const [formError, setFormError] = useState<string | null>(null);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return exercises.filter((ex) => {
      if (ex.is_archived) return false;
      if (muscleFilter !== "all" && ex.muscle_group !== muscleFilter) return false;
      if (!q) return true;
      return (
        ex.name.toLowerCase().includes(q) ||
        ex.muscle_group.toLowerCase().includes(q) ||
        (ex.target_muscle ?? "").toLowerCase().includes(q)
      );
    });
  }, [exercises, muscleFilter, search]);

  const resetForm = () => {
    setEditingId(null);
    setName("");
    setMuscleGroup("chest");
    setTargetMuscle("");
    setEquipmentType("machine");
    setWeightBasis("total");
    setMachineNotes("");
    setFormCues("");
    setDemoVideoUrl("");
    setFormError(null);
    setShowForm(false);
  };

  const openEdit = (ex: WorkoutExerciseDto) => {
    setEditingId(ex.exercise_id);
    setName(ex.name);
    setMuscleGroup(ex.muscle_group);
    setTargetMuscle(ex.target_muscle ?? "");
    setEquipmentType(ex.equipment_type);
    setWeightBasis((ex.weight_basis as WeightBasis) || "total");
    setMachineNotes(ex.machine_notes);
    setFormCues(ex.form_cues);
    setDemoVideoUrl(ex.demo_video_url ?? "");
    setFormError(null);
    setShowForm(true);
  };

  const handleSave = () => {
    if (!name.trim()) {
      setFormError("Exercise name is required.");
      return;
    }
    if (!isValidHttpsUrl(demoVideoUrl)) {
      setFormError("Demo video URL must start with https://");
      return;
    }
    setFormError(null);
    const payload = {
      name: name.trim(),
      muscle_group: muscleGroup,
      target_muscle: targetMuscle.trim() || null,
      equipment_type: equipmentType,
      weight_basis: weightBasis,
      machine_notes: machineNotes.trim(),
      form_cues: formCues.trim(),
      demo_video_url: demoVideoUrl.trim() || null,
    };
    if (editingId !== null) {
      updateExercise.mutate(
        { exerciseId: editingId, payload },
        {
          onSuccess: resetForm,
          onError: (err) => setFormError(err.message),
        },
      );
    } else {
      createExercise.mutate(payload, {
        onSuccess: resetForm,
        onError: (err) => setFormError(err.message),
      });
    }
  };

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          <div className="relative">
            <Search className="w-3.5 h-3.5 absolute left-2.5 top-1/2 -translate-y-1/2 opacity-50" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search exercises…"
              className="text-xs pl-8 pr-3 py-1.5 rounded-lg border bg-transparent"
              style={{ borderColor: "var(--border-subtle)" }}
            />
          </div>
          <select
            aria-label="Filter exercises by muscle group"
            value={muscleFilter}
            onChange={(e) => setMuscleFilter(e.target.value)}
            className="text-xs px-2.5 py-1.5 rounded-lg border bg-transparent"
            style={{ borderColor: "var(--border-subtle)" }}
          >
            <option value="all">All Muscles</option>
            {MUSCLE_GROUPS.map((m) => (
              <option key={m} value={m}>
                {formatMuscleLabel(m)}
              </option>
            ))}
          </select>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => seedStarter.mutate()}
            disabled={seedStarter.isPending}
            className="text-xs px-3 py-1.5 rounded-lg border flex items-center gap-1.5 hover:opacity-80"
            style={{ borderColor: "var(--border-subtle)" }}
          >
            <Sparkles className="w-3.5 h-3.5 text-amber-400" />
            <span>Seed Starter (~27)</span>
          </button>
          <button
            type="button"
            onClick={() => {
              resetForm();
              setShowForm(true);
            }}
            className="text-xs px-3 py-1.5 rounded-lg bg-sky-500 text-slate-950 font-medium flex items-center gap-1.5 hover:bg-sky-400"
          >
            <Plus className="w-3.5 h-3.5" />
            <span>Add Exercise</span>
          </button>
        </div>
      </div>

      {showForm && (
        <div className="card p-4 flex flex-col gap-3 border-sky-500/40">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold">
              {editingId !== null ? "Edit Exercise" : "New Exercise / Machine"}
            </h3>
            <button type="button" onClick={resetForm} className="p-1 opacity-70 hover:opacity-100">
              <X className="w-4 h-4" />
            </button>
          </div>
          {formError && <p className="text-xs text-rose-400">{formError}</p>}
          <div className="grid grid-cols-1 md:grid-cols-3 gap-3 text-xs">
            <label className="flex flex-col gap-1">
              <span>Name *</span>
              <input
                type="text"
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="e.g. Chest Press Machine"
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span>Muscle Group</span>
              <select
                value={muscleGroup}
                onChange={(e) => setMuscleGroup(e.target.value)}
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                {MUSCLE_GROUPS.map((m) => (
                  <option key={m} value={m}>
                    {formatMuscleLabel(m)}
                  </option>
                ))}
              </select>
            </label>
            <label className="flex flex-col gap-1">
              <span>Target Sub-Muscle</span>
              <input
                type="text"
                value={targetMuscle}
                onChange={(e) => setTargetMuscle(e.target.value)}
                placeholder="e.g. upper_chest, biceps"
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span>Equipment</span>
              <select
                value={equipmentType}
                onChange={(e) => setEquipmentType(e.target.value)}
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                {EQUIPMENT_TYPES.map((eq) => (
                  <option key={eq} value={eq}>
                    {formatMuscleLabel(eq)}
                  </option>
                ))}
              </select>
            </label>
            <label className="flex flex-col gap-1">
              <span>Weight Basis</span>
              <select
                value={weightBasis}
                onChange={(e) => setWeightBasis(e.target.value as WeightBasis)}
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              >
                <option value="total">Total Load</option>
                <option value="per_hand">Per Hand (×2 Volume)</option>
                <option value="bodyweight">Bodyweight</option>
              </select>
            </label>
            <label className="flex flex-col gap-1">
              <span>YouTube Demo URL (https://)</span>
              <input
                type="url"
                value={demoVideoUrl}
                onChange={(e) => setDemoVideoUrl(e.target.value)}
                placeholder="https://youtube.com/watch?v=..."
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              />
            </label>
          </div>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3 text-xs">
            <label className="flex flex-col gap-1">
              <span>Machine Setup Notes</span>
              <textarea
                rows={2}
                value={machineNotes}
                onChange={(e) => setMachineNotes(e.target.value)}
                placeholder="Seat pin, handle position..."
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span>Form Cues</span>
              <textarea
                rows={2}
                value={formCues}
                onChange={(e) => setFormCues(e.target.value)}
                placeholder="Tuck elbows 45°, control eccentric..."
                className="px-2.5 py-1.5 rounded border bg-transparent"
                style={{ borderColor: "var(--border-subtle)" }}
              />
            </label>
          </div>
          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={resetForm}
              className="text-xs px-3 py-1.5 rounded-lg border"
              style={{ borderColor: "var(--border-subtle)" }}
            >
              Cancel
            </button>
            <button
              type="button"
              onClick={handleSave}
              disabled={createExercise.isPending || updateExercise.isPending}
              className="text-xs px-3 py-1.5 rounded-lg bg-sky-500 text-slate-950 font-medium"
            >
              Save Exercise
            </button>
          </div>
        </div>
      )}

      <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-3">
        {filtered.map((ex) => (
          <div key={ex.exercise_id} className="card p-3.5 flex flex-col justify-between gap-2">
            <div>
              <div className="flex items-start justify-between gap-2">
                <h3 className="text-sm font-medium">{ex.name}</h3>
                <div className="flex items-center gap-1 shrink-0">
                  <button
                    type="button"
                    onClick={() => openEdit(ex)}
                    className="p-1 rounded hover:opacity-80"
                    title="Edit exercise"
                  >
                    <Pencil className="w-3.5 h-3.5" />
                  </button>
                  <button
                    type="button"
                    onClick={() => deleteExercise.mutate(ex.exercise_id)}
                    className="p-1 rounded text-rose-400 hover:opacity-80"
                    title="Archive/Delete exercise"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                  </button>
                </div>
              </div>
              <div className="flex flex-wrap gap-1.5 mt-1 text-[11px]">
                <span className="px-2 py-0.5 rounded-full bg-sky-500/15 text-sky-300 border border-sky-500/30">
                  {formatMuscleLabel(ex.muscle_group)}
                </span>
                {ex.target_muscle && (
                  <span className="px-2 py-0.5 rounded-full bg-slate-500/15 border border-slate-500/30">
                    {formatMuscleLabel(ex.target_muscle)}
                  </span>
                )}
                <span className="px-2 py-0.5 rounded-full bg-slate-500/15 border border-slate-500/30">
                  {formatMuscleLabel(ex.equipment_type)} · {ex.weight_basis}
                </span>
              </div>
              {ex.form_cues && (
                <p className="text-xs mt-2 line-clamp-2" style={{ color: "var(--text-secondary)" }}>
                  {ex.form_cues}
                </p>
              )}
            </div>
            {ex.demo_video_url && (
              <a
                href={ex.demo_video_url}
                target="_blank"
                rel="noopener noreferrer"
                className="text-xs text-sky-400 hover:underline inline-flex items-center gap-1 mt-1"
              >
                <ExternalLink className="w-3 h-3" />
                <span>Watch Form Demo</span>
              </a>
            )}
          </div>
        ))}
      </div>
    </div>
  );
}
