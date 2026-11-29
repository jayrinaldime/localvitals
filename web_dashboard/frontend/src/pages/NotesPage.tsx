import { ArrowUpRight, Calendar, Moon, NotebookPen, Search } from "lucide-react";
import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { useMeta, useNotesList } from "../api/client";
import { DailyNoteCard } from "../components/notes/DailyNoteCard";
import { formatDuration, formatFullDate } from "../utils/format";

export function NotesPage() {
  const { data: meta } = useMeta();
  const defaultDate = meta?.latest_date ?? new Date().toISOString().slice(0, 10);
  const [selectedDate, setSelectedDate] = useState<string>(defaultDate);
  const [search, setSearch] = useState("");

  useEffect(() => {
    if (meta?.latest_date) {
      setSelectedDate((prev) => prev || meta.latest_date || defaultDate);
    }
  }, [defaultDate, meta?.latest_date]);

  const { data: listData, isLoading } = useNotesList(search);
  const items = listData?.items ?? [];
  const sleepLabeledCount = items.filter((n) => n.actual_sleep_start && n.actual_sleep_end).length;

  return (
    <div className="space-y-5">
      {/* Header Bar */}
      <div className="viz-card p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div className="space-y-1">
          <div className="flex items-center gap-2">
            <NotebookPen className="w-5 h-5 text-sky-400" />
            <h1 className="text-base font-semibold tracking-tight">
              Daily Notes &amp; Sleep Ground Truth
            </h1>
          </div>
          <p className="text-xs text-slate-400 max-w-2xl">
            Log what you did each day and clarify your actual sleep/wake times. Saved notes live in{" "}
            <code className="px-1.5 py-0.5 rounded bg-white/5 text-slate-300">daily_notes</code>{" "}
            alongside HR, SpO2, HRV, and Stress so future sleep inference can calibrate against your
            labels.
          </p>
        </div>

        <div className="flex items-center gap-3 text-xs tabular-nums shrink-0">
          <div className="viz-pill rounded-xl px-3 py-2 text-center">
            <div className="text-slate-400 text-[11px]">Logged Days</div>
            <div className="text-sm font-semibold text-slate-100">{listData?.total ?? 0}</div>
          </div>
          <div className="viz-pill rounded-xl px-3 py-2 text-center">
            <div className="text-slate-400 text-[11px]">Sleep Labeled</div>
            <div className="text-sm font-semibold text-indigo-300">{sleepLabeledCount}</div>
          </div>
        </div>
      </div>

      <div className="grid grid-cols-1 xl:grid-cols-12 gap-5 items-start">
        {/* Left: Active Day Editor */}
        <div className="xl:col-span-5 space-y-3">
          <div className="viz-card px-4 py-3 flex items-center justify-between gap-2">
            <label className="flex items-center gap-2 text-xs text-slate-300">
              <Calendar className="w-4 h-4 text-sky-400" />
              <span>Edit date</span>
              <input
                type="date"
                value={selectedDate}
                onChange={(e) => {
                  if (e.target.value) setSelectedDate(e.target.value);
                }}
                className="rounded-lg px-2.5 py-1 text-xs viz-pill tabular-nums text-slate-100"
              />
            </label>

            <Link
              to={`/?range=1d&date=${selectedDate}`}
              className="text-xs font-medium text-sky-400 hover:text-sky-300 flex items-center gap-1"
            >
              View day charts
              <ArrowUpRight className="w-3.5 h-3.5" />
            </Link>
          </div>

          <DailyNoteCard localDate={selectedDate} />
        </div>

        {/* Right: History List */}
        <div className="xl:col-span-7 space-y-3">
          <div className="relative">
            <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              type="search"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search notes, tags (e.g. workout, watch_off), or YYYY-MM-DD…"
              aria-label="Search daily notes"
              className="w-full rounded-xl pl-9 pr-3 py-2 text-xs viz-card focus:outline-none focus:border-sky-400/60"
            />
          </div>

          {isLoading && items.length === 0 ? (
            <div className="viz-card p-6 text-xs text-slate-400">Loading saved notes…</div>
          ) : items.length === 0 ? (
            <div className="viz-card p-8 text-center space-y-2">
              <p className="text-sm font-medium text-slate-300">No notes saved yet</p>
              <p className="text-xs text-slate-400">
                Use the editor on the left (or on the Today overview) to record your actual sleep
                times and daily context.
              </p>
            </div>
          ) : (
            <div className="space-y-2.5">
              {items.map((item) => {
                const isSelected = item.local_date === selectedDate;
                return (
                  <div
                    key={item.local_date}
                    className={`viz-card p-4 transition-colors ${
                      isSelected ? "border-sky-400/50 bg-sky-500/[0.04]" : "hover:border-white/15"
                    }`}
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2 mb-2">
                      <button
                        type="button"
                        onClick={() => setSelectedDate(item.local_date)}
                        className="text-left flex items-center gap-2 cursor-pointer group"
                      >
                        <span className="text-sm font-semibold text-slate-100 group-hover:text-sky-300 tabular-nums">
                          {formatFullDate(item.local_date)}
                        </span>
                        <span className="text-[11px] text-slate-500 tabular-nums">
                          {item.local_date}
                        </span>
                      </button>

                      <div className="flex items-center gap-2">
                        {item.actual_sleep_quality != null && (
                          <span className="text-[11px] px-2 py-0.5 rounded-full bg-indigo-500/15 text-indigo-300 border border-indigo-500/25 tabular-nums">
                            Quality {item.actual_sleep_quality}/5
                          </span>
                        )}
                        <Link
                          to={`/?range=1d&date=${item.local_date}`}
                          className="text-[11px] text-sky-400 hover:underline flex items-center gap-0.5"
                        >
                          Charts <ArrowUpRight className="w-3 h-3" />
                        </Link>
                      </div>
                    </div>

                    {/* Sleep Comparison Row */}
                    {(item.actual_sleep_start ||
                      item.actual_sleep_end ||
                      item.watch_sleep_total_min != null) && (
                      <div className="flex flex-wrap items-center gap-2 text-[11px] tabular-nums mb-2">
                        {item.actual_sleep_start && item.actual_sleep_end && (
                          <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-md bg-sky-500/15 text-sky-300 border border-sky-500/25">
                            <Moon className="w-3 h-3" />
                            Actual: {item.actual_sleep_start} → {item.actual_sleep_end}
                            {item.actual_sleep_duration_min != null
                              ? ` (${formatDuration(item.actual_sleep_duration_min)})`
                              : ""}
                          </span>
                        )}
                        {item.watch_sleep_total_min != null ? (
                          <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-md viz-pill text-slate-300">
                            Watch: {item.watch_sleep_start} → {item.watch_sleep_end} (
                            {formatDuration(item.watch_sleep_total_min)})
                          </span>
                        ) : (
                          <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-md viz-pill text-slate-400">
                            Watch: none
                          </span>
                        )}
                        {item.nap_windows.length > 0 && (
                          <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-md bg-teal-500/15 text-teal-300 border border-teal-500/25">
                            {item.nap_windows.length} nap
                            {item.nap_windows.length > 1 ? "s" : ""}
                          </span>
                        )}
                      </div>
                    )}

                    {/* Notes Text */}
                    {item.notes && (
                      <p className="text-xs text-slate-300 leading-relaxed whitespace-pre-wrap">
                        {item.notes}
                      </p>
                    )}

                    {/* Tags */}
                    {item.tags.length > 0 && (
                      <div className="flex flex-wrap gap-1.5 mt-2.5">
                        {item.tags.map((t) => (
                          <span
                            key={t}
                            className="px-2 py-0.5 rounded-full text-[11px] viz-pill text-slate-300"
                          >
                            #{t}
                          </span>
                        ))}
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
