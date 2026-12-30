import {
  Activity,
  AlertTriangle,
  Bluetooth,
  ChevronLeft,
  ChevronRight,
  HeartPulse,
} from "lucide-react";
import { useEffect, useMemo } from "react";
import { Link } from "react-router-dom";
import { useMeta, usePrefetchRange, useRangeDashboard, useTodayDashboard } from "../api/client";
import type { TimeframePreset } from "../api/types";
import { IntradayStack } from "../components/charts/IntradayStack";
import { RangeViews } from "../components/charts/RangeViews";
import { KpiStrip } from "../components/kpi/KpiStrip";
import { DailyNoteCard } from "../components/notes/DailyNoteCard";
import { usePreferences } from "../state/preferences";
import { useTimeframeState } from "../state/timeframe";
import { formatFullDate } from "../utils/format";

const OVERVIEW_PRESETS: Array<{ id: TimeframePreset; label: string; keyHint: string }> = [
  { id: "1d", label: "Today", keyHint: "1" },
  { id: "7d", label: "7D", keyHint: "2" },
  { id: "30d", label: "30D", keyHint: "3" },
  { id: "90d", label: "90D", keyHint: "4" },
  { id: "1y", label: "1Y", keyHint: "5" },
];

export function OverviewPage() {
  const { data: meta } = useMeta();
  const { prefs } = usePreferences();
  const todayIso = useMemo(() => new Date().toISOString().slice(0, 10), []);
  const defaultDate = meta?.latest_date ?? todayIso;
  const maxDate = meta?.latest_date && meta.latest_date > todayIso ? meta.latest_date : todayIso;
  const { range, anchorDate, setRange, setAnchorDate, drillToDay, stepWindow } =
    useTimeframeState(defaultDate);
  const prefetchRange = usePrefetchRange();
  const effectiveDate = anchorDate ?? defaultDate;
  const isAtLatest = !anchorDate || anchorDate === defaultDate;

  // Keyboard shortcuts: 1-5 timeframes, [ / ] step window, t jump to latest
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      if (target && ["INPUT", "SELECT", "TEXTAREA"].includes(target.tagName)) return;
      if (e.metaKey || e.ctrlKey || e.altKey) return;

      if (e.key === "1") setRange("1d");
      else if (e.key === "2") setRange("7d");
      else if (e.key === "3") setRange("30d");
      else if (e.key === "4") setRange("90d");
      else if (e.key === "5") setRange("1y");
      else if (e.key === "[") stepWindow(-1);
      else if (e.key === "]") {
        if (effectiveDate < maxDate) stepWindow(1);
      } else if (e.key.toLowerCase() === "t") setAnchorDate(undefined);
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [effectiveDate, maxDate, setAnchorDate, setRange, stepWindow]);

  const todayQuery = useTodayDashboard(anchorDate, prefs.stepGoal);
  const rangeQuery = useRangeDashboard(
    range === "1d" ? "7d" : range,
    anchorDate,
    prefs.includeIncomplete,
    prefs.stepGoal,
    range !== "1d",
  );

  // Idle background prefetch of 7D and 30D so switching tabs feels 0ms instant
  useEffect(() => {
    if (range === "1d" && todayQuery.data) {
      prefetchRange("7d", anchorDate, prefs.includeIncomplete, prefs.stepGoal);
      prefetchRange("30d", anchorDate, prefs.includeIncomplete, prefs.stepGoal);
    }
  }, [anchorDate, prefs.includeIncomplete, prefs.stepGoal, prefetchRange, range, todayQuery.data]);

  const header = (
    <div className="flex flex-wrap items-center justify-between gap-3">
      <div>
        <h1 className="text-lg font-semibold tracking-tight flex items-center gap-2">
          <Activity className="w-4 h-4 text-sky-400" />
          <span>Health Overview</span>
        </h1>
        <p className="text-xs text-slate-400">
          {meta?.active_user?.display_name ?? "Active Profile"} · {formatFullDate(effectiveDate)}
        </p>
      </div>

      <div className="flex flex-wrap items-center gap-2">
        <div
          className="flex items-center p-0.5 rounded-lg viz-pill"
          role="tablist"
          aria-label="Overview timeframe"
        >
          {OVERVIEW_PRESETS.map((p) => {
            const active = range === p.id;
            return (
              <button
                key={p.id}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => setRange(p.id)}
                onMouseEnter={() => {
                  if (p.id !== "1d") {
                    prefetchRange(p.id, anchorDate, prefs.includeIncomplete, prefs.stepGoal);
                  }
                }}
                title={`${p.label} (shortcut: ${p.keyHint})`}
                className={`px-2.5 py-1 rounded-md text-xs font-semibold cursor-pointer transition-colors ${
                  active ? "bg-sky-500 text-slate-950" : "text-slate-400 hover:text-slate-200"
                }`}
              >
                {p.label}
              </button>
            );
          })}
        </div>

        <div className="flex items-center gap-1 viz-pill rounded-lg px-1 py-0.5 text-xs">
          <button
            type="button"
            onClick={() => stepWindow(-1)}
            aria-label="Previous period"
            className="p-1 rounded hover:bg-white/5 text-slate-300 cursor-pointer"
          >
            <ChevronLeft className="w-3.5 h-3.5" />
          </button>
          <input
            type="date"
            value={effectiveDate}
            max={maxDate}
            onChange={(e) => {
              if (e.target.value) setAnchorDate(e.target.value);
            }}
            aria-label="Select date"
            className="bg-transparent text-xs text-slate-200 px-1 tabular-nums focus:outline-none"
          />
          <button
            type="button"
            onClick={() => stepWindow(1)}
            disabled={effectiveDate >= maxDate}
            aria-label="Next period"
            className="p-1 rounded hover:bg-white/5 text-slate-300 disabled:opacity-40 cursor-pointer"
          >
            <ChevronRight className="w-3.5 h-3.5" />
          </button>
        </div>

        {!isAtLatest && (
          <button
            type="button"
            onClick={() => setAnchorDate(undefined)}
            className="text-xs font-medium px-2.5 py-1.5 rounded-lg bg-sky-500/15 text-sky-300 hover:bg-sky-500/25 cursor-pointer"
          >
            Today
          </button>
        )}
      </div>
    </div>
  );

  if (range === "1d") {
    const data = todayQuery.data;
    if (todayQuery.isLoading && !data) {
      return (
        <div className="space-y-5">
          {header}
          <div className="text-sm text-slate-400 py-10">Loading intraday telemetry…</div>
        </div>
      );
    }
    if (!data) {
      return (
        <div className="space-y-5">
          {header}
          <div className="text-sm text-rose-400 py-10">Unable to load watch data.</div>
        </div>
      );
    }

    const noWatchBanner =
      meta && meta.devices.length === 0 ? (
        <div className="viz-card p-4 border-sky-500/25 flex items-center justify-between flex-wrap gap-3">
          <div className="flex items-center gap-2.5 text-xs">
            <Bluetooth className="w-4 h-4 text-sky-400 shrink-0" />
            <span className="text-slate-300">
              No watch paired to <strong>{meta.active_user?.display_name ?? "this profile"}</strong>{" "}
              yet. Pair a watch to start syncing biometrics — your Daily Notes and historical data
              remain available.
            </span>
          </div>
          <Link
            to="/device"
            className="px-3 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/30"
          >
            Pair a Watch →
          </Link>
        </div>
      ) : null;

    return (
      <div className="space-y-5">
        {header}
        {noWatchBanner}
        <KpiStrip kpis={data.kpis} />

        <div className="grid grid-cols-1 xl:grid-cols-12 gap-4 items-start">
          <div className="xl:col-span-8">
            <IntradayStack data={data} />
          </div>

          <div className="xl:col-span-4 space-y-4">
            {/* Today's Context & HR Zones */}
            <div className="viz-card p-5 space-y-3">
              <div className="flex items-center gap-2">
                <HeartPulse className="w-4 h-4 text-rose-400" />
                <h2 className="text-sm font-semibold">Heart Rate Zones &amp; Context</h2>
              </div>

              <div className="space-y-2 text-xs tabular-nums">
                {[
                  ["Rest (<50%)", data.hr_zones.rest_pct, "#64748b"],
                  ["Light (50–60%)", data.hr_zones.light_pct, "#38bdf8"],
                  ["Moderate (60–70%)", data.hr_zones.moderate_pct, "#34d399"],
                  ["Vigorous (70–85%)", data.hr_zones.vigorous_pct, "#fbbf24"],
                  ["Peak (≥85%)", data.hr_zones.peak_pct, "#fb7185"],
                ].map(([label, pct, color]) => (
                  <div key={String(label)} className="space-y-1">
                    <div className="flex justify-between text-slate-300">
                      <span>{label}</span>
                      <span>{pct}%</span>
                    </div>
                    <div className="h-1.5 rounded-full bg-white/5 overflow-hidden">
                      <div
                        className="h-full rounded-full"
                        style={{ width: `${pct}%`, backgroundColor: String(color) }}
                      />
                    </div>
                  </div>
                ))}
              </div>

              {data.alerts.length > 0 && (
                <div className="pt-2 border-t border-white/5 space-y-1.5">
                  <div className="text-xs font-semibold text-amber-300 flex items-center gap-1.5">
                    <AlertTriangle className="w-3.5 h-3.5" /> Alerts
                  </div>
                  {data.alerts.map((a) => {
                    const isWearFit = a.alert_type === "wear_fit";
                    const dt = new Date(a.triggered_ts_utc * 1000);
                    const timeStr = `${String(dt.getHours()).padStart(2, "0")}:${String(dt.getMinutes()).padStart(2, "0")}`;
                    return (
                      <div
                        key={`${a.alert_type}-${a.triggered_ts_utc}`}
                        className={
                          isWearFit
                            ? "text-xs text-slate-300 bg-sky-500/10 border border-sky-500/20 rounded-lg px-2.5 py-1.5"
                            : "text-xs text-slate-300 bg-amber-500/10 border border-amber-500/20 rounded-lg px-2.5 py-1.5"
                        }
                      >
                        {isWearFit ? (
                          <span className="font-semibold text-sky-300 mr-1.5">Strap fit</span>
                        ) : (
                          <span className="font-semibold text-amber-300 tabular-nums mr-1.5">
                            {timeStr}
                          </span>
                        )}
                        {a.message}
                      </div>
                    );
                  })}
                </div>
              )}
            </div>

            <DailyNoteCard localDate={data.date} compact />
          </div>
        </div>
      </div>
    );
  }

  const rData = rangeQuery.data;
  if (rangeQuery.isLoading && !rData) {
    return (
      <div className="space-y-5">
        {header}
        <div className="text-sm text-slate-400 py-10">Aggregating {range.toUpperCase()} view…</div>
      </div>
    );
  }
  if (!rData) {
    return (
      <div className="space-y-5">
        {header}
        <div className="text-sm text-rose-400 py-10">Unable to load range data.</div>
      </div>
    );
  }

  return (
    <div className="space-y-5">
      {header}
      <KpiStrip kpis={rData.kpis} />
      <RangeViews data={rData} stepGoal={prefs.stepGoal} onDrillDay={drillToDay} />
    </div>
  );
}
