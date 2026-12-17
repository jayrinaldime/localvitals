import { X } from "lucide-react";
import { useState } from "react";
import { createPortal } from "react-dom";
import type {
  BodyHeightLogEntry,
  BodyWeightLogEntry,
  HeightUnit,
  OmronRating,
  WeightUnit,
} from "../../api/types";

const KG_TO_LB = 2.2046226218;
const CM_TO_IN = 0.3937007874;

export function formatWeightVal(kg: number, unit: WeightUnit): string {
  const v = unit === "lb" ? kg * KG_TO_LB : kg;
  return `${v.toFixed(1)} ${unit}`;
}

export function formatWeightNum(kg: number, unit: WeightUnit): number {
  return unit === "lb" ? Number((kg * KG_TO_LB).toFixed(1)) : Number(kg.toFixed(1));
}

export function weightInputToKg(val: number, unit: WeightUnit): number {
  return unit === "lb" ? Number((val / KG_TO_LB).toFixed(3)) : Number(val.toFixed(3));
}

export function formatHeightVal(cm: number, unit: HeightUnit): string {
  if (unit === "ft_in") {
    const totalIn = cm * CM_TO_IN;
    const ft = Math.floor(totalIn / 12);
    const remIn = totalIn - ft * 12;
    return `${ft}'${remIn.toFixed(1)}"`;
  }
  return `${cm.toFixed(1)} cm`;
}

export function OmronRatingPill({
  rating,
  positiveHigh = false,
}: {
  rating?: OmronRating | null;
  positiveHigh?: boolean;
}) {
  if (!rating) return null;
  const label =
    rating === "low"
      ? "Low"
      : rating === "normal"
        ? "Normal"
        : rating === "high"
          ? "High"
          : "Very High";
  let cls = "bg-emerald-500/15 text-emerald-400 border-emerald-500/30";
  if (positiveHigh) {
    if (rating === "low") cls = "bg-amber-500/15 text-amber-400 border-amber-500/30";
    else if (rating === "normal") cls = "bg-sky-500/15 text-sky-400 border-sky-500/30";
    else cls = "bg-emerald-500/15 text-emerald-400 border-emerald-500/30";
  } else {
    if (rating === "low") cls = "bg-sky-500/15 text-sky-400 border-sky-500/30";
    else if (rating === "normal") cls = "bg-emerald-500/15 text-emerald-400 border-emerald-500/30";
    else if (rating === "high") cls = "bg-amber-500/15 text-amber-400 border-amber-500/30";
    else cls = "bg-rose-500/15 text-rose-400 border-rose-500/30";
  }
  return (
    <span
      className={`inline-flex items-center rounded-full border px-2 py-0.5 text-[10px] font-medium ${cls}`}
    >
      {label}
    </span>
  );
}

export function ManualWeightModal({
  editing,
  weightUnit,
  defaultDate,
  isSaving,
  onSave,
  onDelete,
  onClose,
}: {
  editing: BodyWeightLogEntry | null;
  weightUnit: WeightUnit;
  defaultDate: string;
  isSaving: boolean;
  onSave: (payload: {
    local_date: string;
    weight_kg: number;
    bmi: number | null;
    notes: string;
  }) => Promise<void>;
  onDelete?: () => Promise<void>;
  onClose: () => void;
}) {
  const [date, setDate] = useState(editing?.local_date ?? defaultDate);
  const [weightInput, setWeightInput] = useState(
    editing ? String(formatWeightNum(editing.weight_kg, weightUnit)) : "",
  );
  const [bmiInput, setBmiInput] = useState(editing?.bmi != null ? String(editing.bmi) : "");
  const [notes, setNotes] = useState(editing?.notes ?? "");
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    const parsed = Number.parseFloat(weightInput);
    if (!Number.isFinite(parsed) || parsed <= 0) {
      setError(`Enter a valid weight in ${weightUnit}.`);
      return;
    }
    const kg = weightInputToKg(parsed, weightUnit);
    if (kg <= 0 || kg > 500) {
      setError("Weight must be between 0 and 500 kg.");
      return;
    }
    const parsedBmi = bmiInput.trim() ? Number.parseFloat(bmiInput) : null;
    if (parsedBmi !== null && (!Number.isFinite(parsedBmi) || parsedBmi <= 0 || parsedBmi >= 100)) {
      setError("BMI must be between 0 and 100.");
      return;
    }
    try {
      await onSave({ local_date: date, weight_kg: kg, bmi: parsedBmi, notes: notes.trim() });
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to save weight log.");
    }
  };

  return createPortal(
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4">
      <div className="viz-card w-full max-w-md p-5 shadow-2xl space-y-4">
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-semibold text-[var(--text-primary)]">
            {editing ? "Edit Manual Weight" : "Log Manual Weight"}
          </h3>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1 text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
        <form onSubmit={(e) => void handleSubmit(e)} className="space-y-3 text-xs">
          <label className="block">
            <span className="text-[var(--text-secondary)]">Date</span>
            <input
              type="date"
              required
              value={date}
              onChange={(e) => setDate(e.target.value)}
              className="mt-1 w-full rounded-lg px-2.5 py-1.5 viz-pill text-[var(--text-primary)]"
            />
          </label>
          <div className="grid grid-cols-2 gap-3">
            <label className="block">
              <span className="text-[var(--text-secondary)]">Weight ({weightUnit}) *</span>
              <input
                type="number"
                step="0.1"
                required
                value={weightInput}
                onChange={(e) => setWeightInput(e.target.value)}
                className="mt-1 w-full rounded-lg px-2.5 py-1.5 viz-pill text-[var(--text-primary)] tabular-nums"
              />
            </label>
            <label className="block">
              <span className="text-[var(--text-secondary)]">BMI (optional)</span>
              <input
                type="number"
                step="0.1"
                value={bmiInput}
                onChange={(e) => setBmiInput(e.target.value)}
                placeholder="Auto"
                className="mt-1 w-full rounded-lg px-2.5 py-1.5 viz-pill text-[var(--text-primary)] tabular-nums"
              />
            </label>
          </div>
          <label className="block">
            <span className="text-[var(--text-secondary)]">Notes</span>
            <textarea
              rows={2}
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              className="mt-1 w-full rounded-lg px-2.5 py-1.5 viz-pill text-[var(--text-primary)]"
            />
          </label>
          {error && <p className="text-rose-400">{error}</p>}
          <div className="flex items-center justify-between gap-2 pt-2">
            {editing && onDelete ? (
              <button
                type="button"
                disabled={isSaving}
                onClick={() => void onDelete().then(onClose)}
                className="rounded-lg border border-rose-500/40 px-3 py-1.5 text-rose-400 hover:bg-rose-500/10"
              >
                Delete
              </button>
            ) : (
              <span />
            )}
            <div className="flex gap-2">
              <button
                type="button"
                onClick={onClose}
                className="viz-pill rounded-lg px-3 py-1.5 text-[var(--text-secondary)]"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={isSaving}
                className="rounded-lg bg-sky-600 px-4 py-1.5 font-medium text-white hover:bg-sky-500 disabled:opacity-50"
              >
                {isSaving ? "Saving..." : "Save"}
              </button>
            </div>
          </div>
        </form>
      </div>
    </div>,
    document.body,
  );
}

export function HeightLogModal({
  editing,
  heightUnit,
  defaultDate,
  isSaving,
  onSave,
  onDelete,
  onClose,
}: {
  editing: BodyHeightLogEntry | null;
  heightUnit: HeightUnit;
  defaultDate: string;
  isSaving: boolean;
  onSave: (payload: { local_date: string; height_cm: number; notes: string }) => Promise<void>;
  onDelete?: () => Promise<void>;
  onClose: () => void;
}) {
  const [date, setDate] = useState(editing?.local_date ?? defaultDate);
  const initTotalIn = editing ? editing.height_cm * CM_TO_IN : 0;
  const [cmInput, setCmInput] = useState(editing ? editing.height_cm.toFixed(1) : "");
  const [ftInput, setFtInput] = useState(editing ? String(Math.floor(initTotalIn / 12)) : "");
  const [inInput, setInInput] = useState(
    editing ? (initTotalIn - Math.floor(initTotalIn / 12) * 12).toFixed(1) : "",
  );
  const [notes, setNotes] = useState(editing?.notes ?? "");
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    let cm: number;
    if (heightUnit === "cm") {
      cm = Number.parseFloat(cmInput);
    } else {
      const ft = Number.parseInt(ftInput, 10);
      const inches = inInput.trim() ? Number.parseFloat(inInput) : 0;
      if (
        !Number.isFinite(ft) ||
        ft < 1 ||
        ft > 9 ||
        !Number.isFinite(inches) ||
        inches < 0 ||
        inches >= 12
      ) {
        setError("Enter valid feet (1–9) and inches (0–11.9).");
        return;
      }
      cm = Number(((ft * 12 + inches) / CM_TO_IN).toFixed(2));
    }
    if (!Number.isFinite(cm) || cm <= 0 || cm > 300) {
      setError("Height must be between 1 and 300 cm.");
      return;
    }
    try {
      await onSave({ local_date: date, height_cm: cm, notes: notes.trim() });
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to save height log.");
    }
  };

  return createPortal(
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4">
      <div className="viz-card w-full max-w-md p-5 shadow-2xl space-y-4">
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-semibold text-[var(--text-primary)]">
            {editing ? "Edit Height Log" : "Log Height"}
          </h3>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1 text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
        <form onSubmit={(e) => void handleSubmit(e)} className="space-y-3 text-xs">
          <label className="block">
            <span className="text-[var(--text-secondary)]">Date</span>
            <input
              type="date"
              required
              value={date}
              onChange={(e) => setDate(e.target.value)}
              className="mt-1 w-full rounded-lg px-2.5 py-1.5 viz-pill text-[var(--text-primary)]"
            />
          </label>
          {heightUnit === "cm" ? (
            <label className="block">
              <span className="text-[var(--text-secondary)]">Height (cm) *</span>
              <input
                type="number"
                step="0.1"
                required
                value={cmInput}
                onChange={(e) => setCmInput(e.target.value)}
                className="mt-1 w-full rounded-lg px-2.5 py-1.5 viz-pill text-[var(--text-primary)] tabular-nums"
              />
            </label>
          ) : (
            <div className="grid grid-cols-2 gap-3">
              <label className="block">
                <span className="text-[var(--text-secondary)]">Feet *</span>
                <input
                  type="number"
                  min={1}
                  max={9}
                  required
                  value={ftInput}
                  onChange={(e) => setFtInput(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 viz-pill text-[var(--text-primary)] tabular-nums"
                />
              </label>
              <label className="block">
                <span className="text-[var(--text-secondary)]">Inches</span>
                <input
                  type="number"
                  step="0.1"
                  min={0}
                  max={11.9}
                  value={inInput}
                  onChange={(e) => setInInput(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 viz-pill text-[var(--text-primary)] tabular-nums"
                />
              </label>
            </div>
          )}
          <label className="block">
            <span className="text-[var(--text-secondary)]">Notes</span>
            <textarea
              rows={2}
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              className="mt-1 w-full rounded-lg px-2.5 py-1.5 viz-pill text-[var(--text-primary)]"
            />
          </label>
          {error && <p className="text-rose-400">{error}</p>}
          <div className="flex items-center justify-between gap-2 pt-2">
            {editing && onDelete ? (
              <button
                type="button"
                disabled={isSaving}
                onClick={() => void onDelete().then(onClose)}
                className="rounded-lg border border-rose-500/40 px-3 py-1.5 text-rose-400 hover:bg-rose-500/10"
              >
                Delete
              </button>
            ) : (
              <span />
            )}
            <div className="flex gap-2">
              <button
                type="button"
                onClick={onClose}
                className="viz-pill rounded-lg px-3 py-1.5 text-[var(--text-secondary)]"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={isSaving}
                className="rounded-lg bg-sky-600 px-4 py-1.5 font-medium text-white hover:bg-sky-500 disabled:opacity-50"
              >
                {isSaving ? "Saving..." : "Save"}
              </button>
            </div>
          </div>
        </form>
      </div>
    </div>,
    document.body,
  );
}

export function ScaleWeighInModal({
  entry,
  weightUnit,
  isSaving,
  onSaveNotes,
  onDelete,
  onClose,
}: {
  entry: BodyWeightLogEntry;
  weightUnit: WeightUnit;
  isSaving: boolean;
  onSaveNotes: (notes: string) => Promise<void>;
  onDelete: () => Promise<void>;
  onClose: () => void;
}) {
  const [notes, setNotes] = useState(entry.notes ?? "");
  const c = entry.composition;
  const d = entry.derived;

  const pct = (v: number | null | undefined) => (v != null ? `${v.toFixed(1)}%` : "—");
  const mass = (kg: number | null | undefined) =>
    kg != null ? formatWeightVal(kg, weightUnit) : "—";

  return createPortal(
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4">
      <div className="viz-card w-full max-w-2xl p-5 shadow-2xl space-y-4 max-h-[90vh] overflow-y-auto">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <h3 className="text-sm font-semibold text-[var(--text-primary)]">
              Scale Weigh-In · {entry.local_date}
            </h3>
            {entry.scale_slot_index != null && (
              <span className="viz-pill rounded-full px-2 py-0.5 text-[11px] text-sky-400">
                Slot {entry.scale_slot_index}
              </span>
            )}
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1 text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <p className="text-[11px] text-[var(--text-muted)]">
          Scale measurements are read-only. You can edit notes or delete this record.
        </p>

        <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 text-xs">
          <DetailStat label="Weight" value={formatWeightVal(entry.weight_kg, weightUnit)} />
          <DetailStat
            label="BMI"
            value={entry.bmi != null ? entry.bmi.toFixed(1) : "—"}
            badge={<OmronRatingPill rating={c?.bmi_rating} />}
          />
          <DetailStat
            label="Body Fat"
            value={pct(entry.body_fat_pct)}
            badge={<OmronRatingPill rating={c?.body_fat_rating} />}
          />
          <DetailStat
            label="Skeletal Muscle"
            value={pct(c?.skeletal_muscle_pct)}
            badge={<OmronRatingPill rating={c?.skeletal_muscle_rating} positiveHigh />}
          />
          <DetailStat
            label="Visceral Fat"
            value={c?.visceral_fat_level != null ? c.visceral_fat_level.toFixed(1) : "—"}
            badge={<OmronRatingPill rating={c?.visceral_fat_rating} />}
          />
          <DetailStat label="BMR" value={c?.bmr_kcal != null ? `${c.bmr_kcal} kcal` : "—"} />
          <DetailStat
            label="Body Age"
            value={c?.body_age_years != null ? `${c.body_age_years} yr` : "—"}
          />
          <DetailStat
            label="Subcutaneous Fat"
            value={pct(c?.subcutaneous_fat_pct)}
            badge={<OmronRatingPill rating={c?.subcutaneous_fat_rating} />}
          />
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
          <div className="viz-pill rounded-xl p-3 space-y-1.5">
            <p className="font-semibold text-[var(--text-primary)]">
              Segmental Skeletal Muscle &amp; Body Fat
            </p>
            <SegRow
              label="Arms"
              m={pct(c?.skeletal_muscle_arms_pct)}
              mR={c?.skeletal_muscle_arms_rating}
              f={pct(c?.subcutaneous_fat_arms_pct)}
              fR={c?.subcutaneous_fat_arms_rating}
            />
            <SegRow
              label="Trunk"
              m={pct(c?.skeletal_muscle_trunk_pct)}
              mR={c?.skeletal_muscle_trunk_rating}
              f={pct(c?.subcutaneous_fat_trunk_pct)}
              fR={c?.subcutaneous_fat_trunk_rating}
            />
            <SegRow
              label="Legs"
              m={pct(c?.skeletal_muscle_legs_pct)}
              mR={c?.skeletal_muscle_legs_rating}
              f={pct(c?.subcutaneous_fat_legs_pct)}
              fR={c?.subcutaneous_fat_legs_rating}
            />
          </div>
          <div className="viz-pill rounded-xl p-3 space-y-1.5">
            <p className="font-semibold text-[var(--text-primary)]">Body Mass &amp; Ratios</p>
            <div className="flex justify-between">
              <span className="text-[var(--text-secondary)]">Fat Mass</span>
              <span className="tabular-nums font-medium">{mass(d?.fat_mass_kg)}</span>
            </div>
            <div className="flex justify-between">
              <span className="text-[var(--text-secondary)]">Lean Mass</span>
              <span className="tabular-nums font-medium">{mass(d?.lean_mass_kg)}</span>
            </div>
            <div className="flex justify-between">
              <span className="text-[var(--text-secondary)]">Skeletal Muscle Mass</span>
              <span className="tabular-nums font-medium">{mass(d?.skeletal_muscle_mass_kg)}</span>
            </div>
            <div className="flex justify-between">
              <span className="text-[var(--text-secondary)]">Subcutaneous / Internal Fat</span>
              <span className="tabular-nums font-medium">
                {mass(d?.subcutaneous_fat_mass_kg)} / {mass(d?.internal_fat_mass_kg)}
              </span>
            </div>
            <div className="flex justify-between">
              <span className="text-[var(--text-secondary)]">FFMI / FMI / M:F</span>
              <span className="tabular-nums font-medium">
                {d?.ffmi?.toFixed(1) ?? "—"} / {d?.fmi?.toFixed(1) ?? "—"} /{" "}
                {d?.muscle_to_fat_ratio?.toFixed(2) ?? "—"}
              </span>
            </div>
          </div>
        </div>

        <label className="block text-xs">
          <span className="text-[var(--text-secondary)]">Notes</span>
          <textarea
            rows={2}
            value={notes}
            onChange={(e) => setNotes(e.target.value)}
            className="mt-1 w-full rounded-lg px-2.5 py-1.5 viz-pill text-[var(--text-primary)]"
          />
        </label>

        <div className="flex items-center justify-between gap-2 pt-1 text-xs">
          <button
            type="button"
            disabled={isSaving}
            onClick={() => void onDelete().then(onClose)}
            className="rounded-lg border border-rose-500/40 px-3 py-1.5 text-rose-400 hover:bg-rose-500/10"
          >
            Delete
          </button>
          <div className="flex gap-2">
            <button
              type="button"
              onClick={onClose}
              className="viz-pill rounded-lg px-3 py-1.5 text-[var(--text-secondary)]"
            >
              Close
            </button>
            <button
              type="button"
              disabled={isSaving}
              onClick={() => void onSaveNotes(notes.trim()).then(onClose)}
              className="rounded-lg bg-sky-600 px-4 py-1.5 font-medium text-white hover:bg-sky-500 disabled:opacity-50"
            >
              {isSaving ? "Saving..." : "Save Notes"}
            </button>
          </div>
        </div>
      </div>
    </div>,
    document.body,
  );
}

function DetailStat({
  label,
  value,
  badge,
}: {
  label: string;
  value: string;
  badge?: React.ReactNode;
}) {
  return (
    <div className="viz-pill rounded-lg p-2.5 space-y-1">
      <div className="text-[11px] text-[var(--text-secondary)]">{label}</div>
      <div className="flex items-center gap-1.5 flex-wrap">
        <span className="font-semibold tabular-nums text-[var(--text-primary)]">{value}</span>
        {badge}
      </div>
    </div>
  );
}

function SegRow({
  label,
  m,
  mR,
  f,
  fR,
}: {
  label: string;
  m: string;
  mR?: OmronRating | null;
  f: string;
  fR?: OmronRating | null;
}) {
  return (
    <div className="flex items-center justify-between gap-2">
      <span className="text-[var(--text-secondary)]">{label}</span>
      <div className="flex items-center gap-1.5 tabular-nums">
        <span className="text-emerald-400">{m}</span>
        <OmronRatingPill rating={mR} positiveHigh />
        <span className="text-[var(--text-muted)]">/</span>
        <span className="text-amber-400">{f}</span>
        <OmronRatingPill rating={fR} />
      </div>
    </div>
  );
}
