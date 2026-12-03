import { Check, Moon, NotebookPen, Plus, Save, Trash2, X } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import { useDailyNote, useDeleteDailyNote, useSaveDailyNote } from "../../api/client";
import type { NapWindow } from "../../api/types";
import { formatDuration, formatFullDate } from "../../utils/format";

const PRESET_TAGS: Array<{ id: string; label: string }> = [
  { id: "workout", label: "Workout" },
  { id: "watch_off", label: "Watch off" },
  { id: "late_caffeine", label: "Late caffeine" },
  { id: "alcohol", label: "Alcohol" },
  { id: "stressed", label: "Stressed" },
  { id: "travel", label: "Travel" },
  { id: "sick", label: "Sick" },
  { id: "rest_day", label: "Rest day" },
];

function computeDurationMin(start: string, end: string): number | null {
  if (!start || !end) return null;
  const [sh, sm] = start.split(":").map(Number);
  const [eh, em] = end.split(":").map(Number);
  if (
    sh === undefined ||
    sm === undefined ||
    eh === undefined ||
    em === undefined ||
    Number.isNaN(sh) ||
    Number.isNaN(sm) ||
    Number.isNaN(eh) ||
    Number.isNaN(em)
  ) {
    return null;
  }
  const delta = (eh * 60 + em - (sh * 60 + sm) + 1440) % 1440;
  return delta > 0 ? delta : null;
}

export function DailyNoteCard({
  localDate,
  compact = false,
}: {
  localDate: string;
  compact?: boolean;
}) {
  const { data: note, isLoading } = useDailyNote(localDate);
  const saveNote = useSaveDailyNote();
  const deleteNote = useDeleteDailyNote();

  const [sleepStart, setSleepStart] = useState("");
  const [sleepEnd, setSleepEnd] = useState("");
  const [sleepQuality, setSleepQuality] = useState<number | null>(null);
  const [naps, setNaps] = useState<NapWindow[]>([]);
  const [tags, setTags] = useState<string[]>([]);
  const [customTag, setCustomTag] = useState("");
  const [notesText, setNotesText] = useState("");
  const [justSaved, setJustSaved] = useState(false);

  const hydratedDateRef = useRef<string | null>(null);
  const isDirtyRef = useRef(false);

  const isDirty = useMemo(() => {
    if (!note) return false;
    return (
      sleepStart !== (note.actual_sleep_start ?? "") ||
      sleepEnd !== (note.actual_sleep_end ?? "") ||
      sleepQuality !== (note.actual_sleep_quality ?? null) ||
      notesText.trim() !== (note.notes ?? "").trim() ||
      JSON.stringify(tags) !== JSON.stringify(note.tags ?? []) ||
      JSON.stringify(naps) !== JSON.stringify(note.nap_windows ?? [])
    );
  }, [naps, note, notesText, sleepEnd, sleepQuality, sleepStart, tags]);
  isDirtyRef.current = isDirty;

  // Sync local form state when switching dates or when clean (never overwrite unsaved edits)
  useEffect(() => {
    if (!note) return;
    const isSameDate = hydratedDateRef.current === note.local_date;
    if (isSameDate && isDirtyRef.current) {
      return;
    }
    hydratedDateRef.current = note.local_date;
    setSleepStart(note.actual_sleep_start ?? "");
    setSleepEnd(note.actual_sleep_end ?? "");
    setSleepQuality(note.actual_sleep_quality ?? null);
    setNaps(note.nap_windows ?? []);
    setTags(note.tags ?? []);
    setNotesText(note.notes ?? "");
    if (!isSameDate) {
      setJustSaved(false);
    }
  }, [note]);

  const effStart = sleepStart || (sleepEnd ? (note?.watch_sleep_start ?? "") : "");
  const effEnd = sleepEnd || (sleepStart ? (note?.watch_sleep_end ?? "") : "");
  const durationMin = computeDurationMin(effStart, effEnd);
  const watchDiffMin =
    durationMin !== null && note?.watch_sleep_total_min != null
      ? durationMin - note.watch_sleep_total_min
      : null;

  const toggleTag = (tagId: string) => {
    setTags((prev) => (prev.includes(tagId) ? prev.filter((t) => t !== tagId) : [...prev, tagId]));
  };

  const addCustomTag = () => {
    const clean = customTag.trim().toLowerCase().replace(/\s+/g, "_");
    if (!clean) return;
    if (!tags.includes(clean)) {
      setTags((prev) => [...prev, clean]);
    }
    setCustomTag("");
  };

  const addNap = () => {
    setNaps((prev) => [...prev, { start: "14:00", end: "14:30", note: "" }]);
  };

  const updateNap = (idx: number, patch: Partial<NapWindow>) => {
    setNaps((prev) => prev.map((n, i) => (i === idx ? { ...n, ...patch } : n)));
  };

  const removeNap = (idx: number) => {
    setNaps((prev) => prev.filter((_, i) => i !== idx));
  };

  const handleSave = () => {
    const validNaps = naps
      .filter((n) => n.start && n.end)
      .map((n) => ({
        start: n.start,
        end: n.end,
        note: n.note?.trim() ? n.note.trim() : null,
      }));
    saveNote.mutate(
      {
        localDate,
        payload: {
          actual_sleep_start: sleepStart || null,
          actual_sleep_end: sleepEnd || null,
          actual_sleep_quality: sleepQuality,
          nap_windows: validNaps,
          tags,
          notes: notesText,
        },
      },
      {
        onSuccess: () => {
          hydratedDateRef.current = null;
          setJustSaved(true);
          window.setTimeout(() => setJustSaved(false), 2000);
        },
      },
    );
  };

  const handleDelete = () => {
    deleteNote.mutate(localDate, {
      onSuccess: () => {
        hydratedDateRef.current = null;
      },
    });
  };

  const customTags = tags.filter((t) => !PRESET_TAGS.some((p) => p.id === t));

  return (
    <div
      className="viz-card p-5 space-y-4"
      onKeyDown={(e) => {
        if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "s") {
          e.preventDefault();
          if (!saveNote.isPending) handleSave();
        }
      }}
    >
      {/* Header */}
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <NotebookPen className="w-4 h-4 text-sky-400" />
          <h2 className="text-sm font-semibold">Daily Notes &amp; Sleep Log</h2>
        </div>
        <div className="flex items-center gap-1.5">
          {isDirty && (
            <span className="text-[11px] px-2 py-0.5 rounded-full bg-amber-500/15 text-amber-300 border border-amber-500/25">
              Unsaved
            </span>
          )}
          {!isDirty && justSaved && (
            <span className="text-[11px] px-2 py-0.5 rounded-full bg-emerald-500/15 text-emerald-300 border border-emerald-500/25 flex items-center gap-1">
              <Check className="w-3 h-3" /> Saved
            </span>
          )}
          <span className="text-[11px] text-slate-400 tabular-nums">
            {formatFullDate(localDate)}
          </span>
        </div>
      </div>

      {isLoading && !note ? (
        <div className="text-xs text-slate-400 py-4">Loading daily note…</div>
      ) : (
        <>
          {/* Actual Sleep Clarification */}
          <div className="space-y-2.5 p-3 rounded-xl bg-white/[0.02] border border-white/5">
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-medium text-slate-300 flex items-center gap-1.5">
                <Moon className="w-3.5 h-3.5 text-indigo-400" />
                Actual Sleep (Ground Truth)
              </span>
              {durationMin !== null && (
                <span className="text-xs font-semibold text-sky-300 tabular-nums">
                  {formatDuration(durationMin)}
                </span>
              )}
            </div>

            <div className="grid grid-cols-2 gap-2">
              <label className="block text-[11px] text-slate-400">
                <span>Fell asleep</span>
                <input
                  type="time"
                  value={sleepStart}
                  onChange={(e) => setSleepStart(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill tabular-nums text-slate-100"
                />
              </label>
              <label className="block text-[11px] text-slate-400">
                <span>Woke up</span>
                <input
                  type="time"
                  value={sleepEnd}
                  onChange={(e) => setSleepEnd(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill tabular-nums text-slate-100"
                />
              </label>
            </div>

            {/* Watch vs Actual comparison hint */}
            <div className="flex flex-wrap items-center justify-between gap-1 text-[11px] text-slate-400">
              {note?.watch_sleep_total_min != null ? (
                <span className="tabular-nums">
                  Watch: {note.watch_sleep_start} → {note.watch_sleep_end} (
                  {formatDuration(note.watch_sleep_total_min)})
                </span>
              ) : (
                <span>Watch recorded no sleep for this day</span>
              )}
              {watchDiffMin !== null && watchDiffMin !== 0 && (
                <span
                  className={`tabular-nums font-medium ${
                    Math.abs(watchDiffMin) >= 45 ? "text-amber-300" : "text-slate-300"
                  }`}
                >
                  {watchDiffMin > 0 ? "+" : "-"}
                  {formatDuration(Math.abs(watchDiffMin))} vs watch
                </span>
              )}
            </div>

            {/* Subjective sleep quality (1-5) */}
            <div className="flex items-center justify-between pt-1 border-t border-white/5">
              <span className="text-[11px] text-slate-400">Sleep quality</span>
              <div className="flex items-center gap-1">
                {[1, 2, 3, 4, 5].map((q) => {
                  const active = sleepQuality === q;
                  return (
                    <button
                      key={q}
                      type="button"
                      onClick={() => setSleepQuality(active ? null : q)}
                      className={`w-6 h-6 rounded-md text-[11px] font-semibold tabular-nums transition-colors cursor-pointer ${
                        active
                          ? "bg-indigo-500/25 text-indigo-300 border border-indigo-400/40"
                          : "viz-pill text-slate-400 hover:text-slate-200"
                      }`}
                    >
                      {q}
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Optional Naps */}
            <div className="space-y-1.5 pt-1 border-t border-white/5">
              <div className="flex items-center justify-between">
                <span className="text-[11px] text-slate-400">Daytime naps</span>
                <button
                  type="button"
                  onClick={addNap}
                  className="text-[11px] text-sky-400 hover:text-sky-300 flex items-center gap-0.5 cursor-pointer"
                >
                  <Plus className="w-3 h-3" /> Add nap
                </button>
              </div>
              {naps.map((nap, idx) => (
                <div
                  key={`${idx}-${nap.start}-${nap.end}`}
                  className="flex items-center gap-1.5 text-xs"
                >
                  <input
                    type="time"
                    aria-label={`Nap ${idx + 1} start`}
                    value={nap.start}
                    onChange={(e) => updateNap(idx, { start: e.target.value })}
                    className="w-24 rounded-md px-1.5 py-1 text-[11px] viz-pill tabular-nums"
                  />
                  <span className="text-slate-500">→</span>
                  <input
                    type="time"
                    aria-label={`Nap ${idx + 1} end`}
                    value={nap.end}
                    onChange={(e) => updateNap(idx, { end: e.target.value })}
                    className="w-24 rounded-md px-1.5 py-1 text-[11px] viz-pill tabular-nums"
                  />
                  <input
                    type="text"
                    aria-label={`Nap ${idx + 1} note`}
                    placeholder="note"
                    value={nap.note ?? ""}
                    onChange={(e) => updateNap(idx, { note: e.target.value })}
                    className="flex-1 min-w-0 rounded-md px-2 py-1 text-[11px] viz-pill"
                  />
                  <button
                    type="button"
                    onClick={() => removeNap(idx)}
                    aria-label={`Remove nap ${idx + 1}`}
                    className="p-1 text-slate-400 hover:text-rose-400 cursor-pointer"
                  >
                    <X className="w-3.5 h-3.5" />
                  </button>
                </div>
              ))}
            </div>
          </div>

          {/* Context Tags */}
          <div className="space-y-2">
            <div className="text-[11px] font-medium text-slate-400">Context Tags</div>
            <div className="flex flex-wrap gap-1.5">
              {PRESET_TAGS.map((t) => {
                const active = tags.includes(t.id);
                return (
                  <button
                    key={t.id}
                    type="button"
                    onClick={() => toggleTag(t.id)}
                    className={`px-2 py-0.5 rounded-full text-[11px] font-medium transition-colors cursor-pointer ${
                      active
                        ? "bg-sky-500/20 text-sky-300 border border-sky-500/35"
                        : "viz-pill text-slate-400 hover:text-slate-200"
                    }`}
                  >
                    {t.label}
                  </button>
                );
              })}
              {customTags.map((t) => (
                <button
                  key={t}
                  type="button"
                  onClick={() => toggleTag(t)}
                  className="px-2 py-0.5 rounded-full text-[11px] font-medium bg-teal-500/20 text-teal-300 border border-teal-500/35 flex items-center gap-1 cursor-pointer"
                >
                  #{t}
                  <X className="w-2.5 h-2.5" />
                </button>
              ))}
            </div>
            <div className="flex gap-1.5">
              <input
                type="text"
                value={customTag}
                onChange={(e) => setCustomTag(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === "Enter") {
                    e.preventDefault();
                    addCustomTag();
                  }
                }}
                placeholder="Add custom tag…"
                aria-label="Add custom tag"
                className="flex-1 rounded-lg px-2.5 py-1 text-xs viz-pill"
              />
              <button
                type="button"
                onClick={addCustomTag}
                className="px-2.5 py-1 rounded-lg text-xs viz-pill text-slate-300 hover:text-slate-100 cursor-pointer"
              >
                Add
              </button>
            </div>
          </div>

          {/* Free-form Notes */}
          <label className="block space-y-1.5">
            <span className="text-[11px] font-medium text-slate-400">
              Activity &amp; Sleep Notes
            </span>
            <textarea
              rows={compact ? 3 : 5}
              value={notesText}
              onChange={(e) => setNotesText(e.target.value)}
              placeholder="What did you do today? Clarify actual bedtime/wake time, awakenings, or context for HR & SpO2…"
              className="w-full rounded-xl px-3 py-2 text-xs leading-relaxed viz-pill resize-y focus:outline-none focus:border-sky-400/60"
            />
          </label>

          {saveNote.isError && (
            <p className="text-xs text-rose-400">
              {saveNote.error instanceof Error ? saveNote.error.message : "Could not save note."}
            </p>
          )}

          {/* Actions */}
          <div className="flex items-center justify-between gap-2 pt-1">
            {note?.exists ? (
              <button
                type="button"
                onClick={handleDelete}
                disabled={deleteNote.isPending}
                className="flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-xs text-slate-400 hover:text-rose-400 hover:bg-rose-500/10 transition-colors cursor-pointer"
              >
                <Trash2 className="w-3.5 h-3.5" />
                Delete
              </button>
            ) : (
              <span className="text-[11px] text-slate-500">⌘S / Ctrl+S to save</span>
            )}

            <button
              type="button"
              onClick={handleSave}
              disabled={saveNote.isPending}
              className="flex items-center gap-1.5 px-3.5 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/35 transition-colors cursor-pointer disabled:opacity-50"
            >
              <Save className="w-3.5 h-3.5" />
              {saveNote.isPending ? "Saving…" : "Save Note"}
            </button>
          </div>
        </>
      )}
    </div>
  );
}
