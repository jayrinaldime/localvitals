import { AlertTriangle, Bluetooth, HeartPulse } from "lucide-react";
import { useEffect } from "react";
import { Link } from "react-router-dom";
import { useMeta, usePrefetchRange, useRangeDashboard, useTodayDashboard } from "../api/client";
import { IntradayStack } from "../components/charts/IntradayStack";
import { RangeViews } from "../components/charts/RangeViews";
import { KpiStrip } from "../components/kpi/KpiStrip";
import { DailyNoteCard } from "../components/notes/DailyNoteCard";
import { usePreferences } from "../state/preferences";
import { useTimeframeState } from "../state/timeframe";

export function OverviewPage() {
  const { data: meta } = useMeta();
  const { prefs } = usePreferences();
  const defaultDate = meta?.latest_date ?? undefined;
  const { range, anchorDate, drillToDay } = useTimeframeState(defaultDate);
  const prefetchRange = usePrefetchRange();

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

  if (range === "1d") {
    const data = todayQuery.data;
    if (todayQuery.isLoading && !data) {
      return <div className="text-sm text-slate-400 py-10">Loading intraday telemetry…</div>;
    }
    if (!data) {
      return <div className="text-sm text-rose-400 py-10">Unable to load watch data.</div>;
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
                  {data.alerts.map((a) => (
                    <div
                      key={`${a.alert_type}-${a.triggered_ts_utc}`}
                      className="text-xs text-slate-300 bg-amber-500/10 border border-amber-500/20 rounded-lg px-2.5 py-1.5"
                    >
                      {a.message}
                    </div>
                  ))}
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
      <div className="text-sm text-slate-400 py-10">Aggregating {range.toUpperCase()} view…</div>
    );
  }
  if (!rData) {
    return <div className="text-sm text-rose-400 py-10">Unable to load range data.</div>;
  }

  return (
    <div className="space-y-5">
      <KpiStrip kpis={rData.kpis} />
      <RangeViews data={rData} stepGoal={prefs.stepGoal} onDrillDay={drillToDay} />
    </div>
  );
}
