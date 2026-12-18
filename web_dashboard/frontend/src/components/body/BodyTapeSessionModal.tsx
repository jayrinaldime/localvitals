import { Trash2, X } from "lucide-react";
import { useEffect, useState } from "react";
import type { BodyMeasurementSessionEntry, TapeCustomPartEntry, TapeUnit } from "../../api/types";

const CM_PER_INCH = 2.54;

const STANDARD_PARTS: Array<{ key: string; label: string }> = [
  { key: "neck", label: "Neck" },
  { key: "shoulder", label: "Shoulder" },
  { key: "left_arm", label: "L Biceps" },
  { key: "right_arm", label: "R Biceps" },
  { key: "chest", label: "Chest" },
  { key: "waist", label: "Waist" },
  { key: "abdomen", label: "Abdomen" },
  { key: "hip", label: "Hip" },
  { key: "left_thigh", label: "L Thigh" },
  { key: "right_thigh", label: "R Thigh" },
  { key: "left_calf", label: "L Calf" },
  { key: "right_calf", label: "R Calf" },
];

interface BodyTapeSessionModalProps {
  open: boolean;
  editing: BodyMeasurementSessionEntry | null;
  tapeUnit: TapeUnit;
  customParts: TapeCustomPartEntry[];
  isSaving: boolean;
  onSave: (payload: {
    local_date: string;
    notes: string;
    parts: Record<string, number>;
  }) => Promise<void>;
  onDelete?: (sessionId: number) => Promise<void>;
  onClose: () => void;
}

function todayIso(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, "0");
  const d = String(now.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

export function BodyTapeSessionModal({
  open,
  editing,
  tapeUnit,
  customParts,
  isSaving,
  onSave,
  onDelete,
  onClose,
}: BodyTapeSessionModalProps) {
  const [localDate, setLocalDate] = useState(todayIso());
  const [notes, setNotes] = useState("");
  const [inputs, setInputs] = useState<Record<string, string>>({});
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  useEffect(() => {
    if (!open) return;
    setErrorMsg(null);
    if (editing) {
      setLocalDate(editing.local_date);
      setNotes(editing.notes ?? "");
      const mapped: Record<string, string> = {};
      for (const [k, cm] of Object.entries(editing.parts)) {
        const val = tapeUnit === "in" ? cm / CM_PER_INCH : cm;
        mapped[k] = val.toFixed(1);
      }
      setInputs(mapped);
    } else {
      setLocalDate(todayIso());
      setNotes("");
      setInputs({});
    }
  }, [open, editing, tapeUnit]);

  if (!open) return null;

  const allParts = [
    ...STANDARD_PARTS,
    ...customParts.map((cp) => ({ key: cp.slot_key, label: cp.label })),
  ];

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    const parts: Record<string, number> = {};
    for (const { key } of allParts) {
      const raw = inputs[key]?.trim();
      if (!raw) continue;
      const num = Number(raw);
      if (!Number.isFinite(num) || num <= 0) {
        setErrorMsg(`Invalid measurement for ${key}`);
        return;
      }
      const cm = tapeUnit === "in" ? num * CM_PER_INCH : num;
      parts[key] = Math.round(cm * 100) / 100;
    }
    if (Object.keys(parts).length === 0) {
      setErrorMsg("Enter at least one body part measurement.");
      return;
    }
    await onSave({ local_date: localDate, notes, parts });
    onClose();
  }

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-sm">
      <div className="viz-card max-h-[90vh] w-full max-w-2xl overflow-y-auto p-6">
        <div className="mb-4 flex items-center justify-between">
          <h3 className="text-base font-semibold text-[var(--text-primary)]">
            {editing ? `Edit Tape Session · ${editing.local_date}` : "Log Tape Session"} ({tapeUnit}
            )
          </h3>
          <button
            type="button"
            onClick={onClose}
            className="viz-pill p-1.5 text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <div>
              <label
                htmlFor="tape-session-date"
                className="mb-1 block text-xs font-medium text-[var(--text-secondary)]"
              >
                Date
              </label>
              <input
                id="tape-session-date"
                type="date"
                value={localDate}
                onChange={(e) => setLocalDate(e.target.value)}
                className="w-full rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-elevated)] px-3 py-2 text-sm text-[var(--text-primary)]"
                required
              />
            </div>
            <div>
              <label
                htmlFor="tape-session-notes"
                className="mb-1 block text-xs font-medium text-[var(--text-secondary)]"
              >
                Notes
              </label>
              <input
                id="tape-session-notes"
                type="text"
                value={notes}
                onChange={(e) => setNotes(e.target.value)}
                placeholder="Optional check-in notes"
                className="w-full rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-elevated)] px-3 py-2 text-sm text-[var(--text-primary)]"
              />
            </div>
          </div>

          <div className="grid grid-cols-2 gap-3">
            {allParts.map(({ key, label }) => (
              <div key={key} className="flex items-center justify-between gap-2">
                <label
                  htmlFor={`tape-part-${key}`}
                  className="text-xs font-medium text-[var(--text-secondary)]"
                >
                  {label}
                </label>
                <div className="flex items-center gap-1">
                  <input
                    id={`tape-part-${key}`}
                    type="number"
                    step="0.1"
                    min="1"
                    max="400"
                    value={inputs[key] ?? ""}
                    onChange={(e) =>
                      setInputs((prev) => ({
                        ...prev,
                        [key]: e.target.value,
                      }))
                    }
                    placeholder="—"
                    className="w-24 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-elevated)] px-2.5 py-1.5 text-right text-sm tabular-nums text-[var(--text-primary)]"
                  />
                  <span className="text-xs text-[var(--text-muted)]">{tapeUnit}</span>
                </div>
              </div>
            ))}
          </div>

          {errorMsg && <p className="text-xs text-rose-400">{errorMsg}</p>}

          <div className="flex items-center justify-between pt-2">
            {editing && onDelete ? (
              <button
                type="button"
                onClick={async () => {
                  await onDelete(editing.session_id);
                  onClose();
                }}
                className="inline-flex items-center gap-1.5 rounded-lg border border-rose-500/30 bg-rose-500/10 px-3 py-2 text-xs font-medium text-rose-400 hover:bg-rose-500/20"
              >
                <Trash2 className="h-3.5 w-3.5" /> Delete
              </button>
            ) : (
              <span />
            )}
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={onClose}
                className="viz-pill px-4 py-2 text-xs font-medium text-[var(--text-secondary)]"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={isSaving}
                className="rounded-lg bg-sky-500 px-4 py-2 text-xs font-semibold text-white hover:bg-sky-400 disabled:opacity-50"
              >
                {isSaving ? "Saving…" : "Save Session"}
              </button>
            </div>
          </div>
        </form>
      </div>
    </div>
  );
}
