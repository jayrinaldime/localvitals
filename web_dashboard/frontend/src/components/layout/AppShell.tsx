import {
  Activity,
  Battery,
  BatteryCharging,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Cpu,
  Dumbbell,
  NotebookPen,
  RefreshCw,
  RotateCw,
  Scale,
  Settings,
  TrendingUp,
  Utensils,
  X,
  XCircle,
} from "lucide-react";
import { useEffect, useState } from "react";
import { Link, NavLink, useLocation } from "react-router-dom";
import { useMeta, usePrefetchRange, useSyncStatus, useTriggerSync } from "../../api/client";
import type { TimeframePreset } from "../../api/types";
import { useAutoRefresh } from "../../state/autoRefresh";
import { type AutoRefreshInterval, usePreferences } from "../../state/preferences";
import { useTimeframeState } from "../../state/timeframe";
import { formatFullDate, formatRelativeTime } from "../../utils/format";
import { ProfileSwitcher } from "../profile/ProfileSwitcher";

const PRESETS: Array<{ id: TimeframePreset; label: string; keyHint: string }> = [
  { id: "1d", label: "Today", keyHint: "1" },
  { id: "7d", label: "7D", keyHint: "2" },
  { id: "30d", label: "30D", keyHint: "3" },
  { id: "1y", label: "1Y", keyHint: "4" },
];

const AUTO_REFRESH_OPTIONS: Array<{ value: AutoRefreshInterval; label: string }> = [
  { value: 0, label: "Off" },
  { value: 15, label: "15m" },
  { value: 20, label: "20m" },
  { value: 30, label: "30m" },
];

export function AppShell({ children }: { children: React.ReactNode }) {
  const { data: meta } = useMeta();
  const { prefs, updatePrefs } = usePreferences();
  const autoRefresh = useAutoRefresh(prefs.autoRefreshMin, meta?.sync_version);
  const location = useLocation();
  const defaultDate = meta?.latest_date ?? new Date().toISOString().slice(0, 10);
  const { range, anchorDate, setRange, setAnchorDate, stepWindow } = useTimeframeState(defaultDate);
  const prefetchRange = usePrefetchRange();
  const [settingsOpen, setSettingsOpen] = useState(false);
  const syncStatus = useSyncStatus();
  const triggerSync = useTriggerSync();
  const [dismissedJobId, setDismissedJobId] = useState<number>(0);

  const isSyncing = syncStatus.data?.state === "running" || triggerSync.isPending;
  const activeJob = syncStatus.data;
  const showToast =
    activeJob &&
    activeJob.job_id > 0 &&
    activeJob.state !== "idle" &&
    (activeJob.state === "running" || activeJob.job_id !== dismissedJobId);

  const isOverview = location.pathname === "/";
  const isAtLatest = !anchorDate || anchorDate === defaultDate;

  // Keyboard shortcuts: 1-4 timeframes, [ / ] step window, t jump to latest
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      if (target && ["INPUT", "SELECT", "TEXTAREA"].includes(target.tagName)) return;
      if (e.metaKey || e.ctrlKey || e.altKey) return;

      if (e.key === "1") setRange("1d");
      else if (e.key === "2") setRange("7d");
      else if (e.key === "3") setRange("30d");
      else if (e.key === "4") setRange("1y");
      else if (e.key === "[") stepWindow(-1);
      else if (e.key === "]") stepWindow(1);
      else if (e.key.toLowerCase() === "t") setAnchorDate(undefined);
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [setAnchorDate, setRange, stepWindow]);

  const bat = meta?.latest_battery;
  const lastCheckedSec = autoRefresh.lastCheckedAtMs
    ? Math.floor(autoRefresh.lastCheckedAtMs / 1000)
    : null;
  const refreshTooltip = `Refresh dashboard data · Checked ${formatRelativeTime(lastCheckedSec)} · Auto: ${
    prefs.autoRefreshMin > 0 ? `${prefs.autoRefreshMin}m` : "Off"
  }`;

  return (
    <div className="min-h-screen flex flex-col">
      <header
        className="sticky top-0 z-30 backdrop-blur-md border-b"
        style={{
          backgroundColor: "color-mix(in srgb, var(--bg-canvas) 88%, transparent)",
          borderColor: "var(--border-subtle)",
        }}
      >
        <div className="max-w-[1440px] mx-auto px-4 sm:px-5 h-14 flex items-center justify-between gap-3">
          {/* Brand + Nav */}
          <div className="flex items-center gap-5">
            <Link to="/" className="flex items-center gap-2 font-semibold text-sm tracking-tight">
              <span className="w-2.5 h-2.5 rounded-full bg-sky-400 shadow-[0_0_8px_#38bdf8]" />
              <span>watch-viz</span>
            </Link>

            <nav aria-label="Primary navigation" className="flex items-center gap-1">
              {[
                { to: "/", label: "Overview", icon: Activity },
                { to: "/trends", label: "Trends", icon: TrendingUp },
                { to: "/diet", label: "Diet", icon: Utensils },
                { to: "/workouts", label: "Workouts", icon: Dumbbell },
                { to: "/body", label: "Body", icon: Scale },
                { to: "/notes", label: "Notes", icon: NotebookPen },
                { to: "/device", label: "Devices", icon: Cpu },
              ].map(({ to, label, icon: Icon }) => (
                <NavLink
                  key={to}
                  to={to}
                  end={to === "/"}
                  className={({ isActive }) =>
                    `px-2.5 py-1.5 rounded-lg text-xs font-medium flex items-center gap-1.5 transition-colors ${
                      isActive
                        ? "bg-sky-500/15 text-sky-400 border border-sky-500/25"
                        : "text-slate-400 hover:text-slate-200 border border-transparent"
                    }`
                  }
                >
                  <Icon className="w-3.5 h-3.5" />
                  <span className="hidden sm:inline">{label}</span>
                </NavLink>
              ))}
            </nav>
          </div>

          {/* Center Timeframe Controls (shown on Overview) */}
          {isOverview && (
            <div className="flex items-center gap-2 overflow-x-auto">
              <div
                className="flex items-center p-0.5 rounded-lg viz-pill"
                role="tablist"
                aria-label="Relative timeframe"
              >
                {PRESETS.map((p) => {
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
                      className={`px-2.5 py-1 text-xs font-semibold rounded-md transition-colors cursor-pointer ${
                        active
                          ? "bg-sky-500/20 text-sky-300"
                          : "text-slate-400 hover:text-slate-200"
                      }`}
                    >
                      {p.label}
                    </button>
                  );
                })}
              </div>

              <div className="hidden md:flex items-center gap-1 viz-pill rounded-lg px-1.5 py-1">
                <button
                  type="button"
                  onClick={() => stepWindow(-1)}
                  aria-label="Previous period"
                  className="p-0.5 rounded hover:bg-white/5 text-slate-400 hover:text-slate-200 cursor-pointer"
                >
                  <ChevronLeft className="w-3.5 h-3.5" />
                </button>
                <span className="text-xs font-medium px-1.5 tabular-nums whitespace-nowrap">
                  {anchorDate ? formatFullDate(anchorDate) : "Latest"}
                </span>
                <button
                  type="button"
                  onClick={() => stepWindow(1)}
                  aria-label="Next period"
                  className="p-0.5 rounded hover:bg-white/5 text-slate-400 hover:text-slate-200 cursor-pointer"
                >
                  <ChevronRight className="w-3.5 h-3.5" />
                </button>
              </div>

              {!isAtLatest && (
                <button
                  type="button"
                  onClick={() => setAnchorDate(undefined)}
                  className="text-xs font-medium px-2 py-1 rounded-lg bg-sky-500/15 text-sky-300 hover:bg-sky-500/25 cursor-pointer"
                >
                  Today
                </button>
              )}
            </div>
          )}

          {/* Right Sync Button, Status Pill, Refresh & Settings */}
          <div className="flex items-center gap-2 relative">
            <button
              type="button"
              onClick={() => triggerSync.mutate(undefined)}
              disabled={isSyncing}
              title="Sync health data from HK13_XXXX over BLE"
              className={`flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
                isSyncing
                  ? "bg-sky-500/20 text-sky-300 border border-sky-500/35"
                  : "bg-sky-500/15 text-sky-300 hover:bg-sky-500/25 border border-sky-500/25"
              }`}
            >
              <RefreshCw className={`w-3.5 h-3.5 ${isSyncing ? "animate-spin" : ""}`} />
              <span className="hidden sm:inline">{isSyncing ? "Syncing…" : "Sync"}</span>
            </button>

            <button
              type="button"
              onClick={() => void autoRefresh.checkNow()}
              disabled={autoRefresh.isChecking}
              aria-label="Refresh dashboard data"
              title={refreshTooltip}
              className="p-2 rounded-lg viz-pill text-slate-400 hover:text-slate-100 transition-colors cursor-pointer disabled:opacity-60"
            >
              <RotateCw className={`w-3.5 h-3.5 ${autoRefresh.isChecking ? "animate-spin" : ""}`} />
            </button>

            {meta?.devices && meta.devices.length > 0 ? (
              <Link
                to="/device"
                className="hidden sm:flex items-center gap-2 px-2.5 py-1 rounded-lg viz-pill text-xs text-slate-300 hover:border-sky-500/30 transition-colors"
                title="View devices & sync status"
              >
                <span
                  className={`w-2 h-2 rounded-full ${
                    meta?.last_sync_status === "completed" ? "bg-emerald-400" : "bg-amber-400"
                  }`}
                />
                <span className="tabular-nums text-slate-400">
                  {formatRelativeTime(meta?.last_sync_utc)}
                </span>
                {bat && (
                  <span className="flex items-center gap-1 font-semibold tabular-nums">
                    {bat.is_charging ? (
                      <BatteryCharging className="w-3.5 h-3.5 text-emerald-400" />
                    ) : (
                      <Battery className="w-3.5 h-3.5 text-slate-400" />
                    )}
                    {bat.level_pct}%
                  </span>
                )}
              </Link>
            ) : (
              <Link
                to="/device"
                className="hidden sm:flex items-center gap-1.5 px-2.5 py-1 rounded-lg viz-pill text-xs text-amber-300/90 hover:border-amber-500/40 transition-colors"
                title="Pair a watch on the Devices page"
              >
                <span className="w-2 h-2 rounded-full bg-slate-500" />
                <span>No watch</span>
              </Link>
            )}

            <button
              type="button"
              onClick={() => setSettingsOpen((v) => !v)}
              aria-label="Dashboard preferences"
              className="p-2 rounded-lg viz-pill text-slate-400 hover:text-slate-100 cursor-pointer"
            >
              <Settings className="w-4 h-4" />
            </button>

            <ProfileSwitcher />

            {settingsOpen && (
              <div className="absolute right-0 top-12 w-72 viz-card p-4 shadow-2xl z-50 space-y-3">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                    Preferences
                  </span>
                  <button
                    type="button"
                    onClick={() => setSettingsOpen(false)}
                    aria-label="Close preferences"
                    className="text-slate-400 hover:text-slate-100 cursor-pointer"
                  >
                    <X className="w-4 h-4" />
                  </button>
                </div>

                <label className="block text-xs">
                  <span className="text-slate-400">Daily Step Goal</span>
                  <input
                    type="number"
                    min={1000}
                    max={50000}
                    step={500}
                    value={prefs.stepGoal}
                    onChange={(e) =>
                      updatePrefs({ stepGoal: Math.max(1000, Number(e.target.value) || 8000) })
                    }
                    className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill tabular-nums"
                  />
                </label>

                <label className="block text-xs">
                  <span className="text-slate-400">Sleep Target (hours)</span>
                  <input
                    type="number"
                    min={4}
                    max={12}
                    step={0.5}
                    value={prefs.sleepTargetMin / 60}
                    onChange={(e) =>
                      updatePrefs({
                        sleepTargetMin: Math.round(
                          Math.max(4, Math.min(12, Number(e.target.value) || 7.5)) * 60,
                        ),
                      })
                    }
                    className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill tabular-nums"
                  />
                </label>

                <div className="flex items-center justify-between text-xs pt-1">
                  <span className="text-slate-400">Distance Units</span>
                  <div className="flex gap-1">
                    {(["metric", "imperial"] as const).map((u) => (
                      <button
                        key={u}
                        type="button"
                        onClick={() => updatePrefs({ units: u })}
                        className={`px-2 py-1 rounded text-[11px] font-medium cursor-pointer ${
                          prefs.units === u ? "bg-sky-500/20 text-sky-300" : "text-slate-400"
                        }`}
                      >
                        {u === "metric" ? "km" : "mi"}
                      </button>
                    ))}
                  </div>
                </div>

                <div className="flex items-center justify-between text-xs">
                  <span className="text-slate-400">Theme</span>
                  <div className="flex gap-1">
                    {(["dark", "light"] as const).map((t) => (
                      <button
                        key={t}
                        type="button"
                        onClick={() => updatePrefs({ theme: t })}
                        className={`px-2 py-1 rounded text-[11px] font-medium capitalize cursor-pointer ${
                          prefs.theme === t ? "bg-sky-500/20 text-sky-300" : "text-slate-400"
                        }`}
                      >
                        {t}
                      </button>
                    ))}
                  </div>
                </div>

                <label className="flex items-center justify-between text-xs pt-1 cursor-pointer">
                  <span className="text-slate-400">Include partial (&lt;50%) days</span>
                  <input
                    type="checkbox"
                    checked={prefs.includeIncomplete}
                    onChange={(e) => updatePrefs({ includeIncomplete: e.target.checked })}
                    className="accent-sky-400"
                  />
                </label>

                <div className="pt-2 border-t border-white/10 space-y-1.5">
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-slate-400">Auto-refresh</span>
                    <div className="flex gap-1">
                      {AUTO_REFRESH_OPTIONS.map((opt) => (
                        <button
                          key={opt.value}
                          type="button"
                          onClick={() => updatePrefs({ autoRefreshMin: opt.value })}
                          className={`px-2 py-1 rounded text-[11px] font-medium cursor-pointer ${
                            prefs.autoRefreshMin === opt.value
                              ? "bg-sky-500/20 text-sky-300"
                              : "text-slate-400 hover:text-slate-200"
                          }`}
                        >
                          {opt.label}
                        </button>
                      ))}
                    </div>
                  </div>
                  <div className="flex items-center justify-between text-[11px] text-slate-400">
                    <span className="tabular-nums">
                      Checked {formatRelativeTime(lastCheckedSec)}
                    </span>
                    <button
                      type="button"
                      disabled={autoRefresh.isChecking}
                      onClick={() => void autoRefresh.checkNow()}
                      className="text-sky-400 hover:text-sky-300 cursor-pointer disabled:opacity-50"
                    >
                      {autoRefresh.isChecking ? "Checking…" : "Check now"}
                    </button>
                  </div>
                </div>
              </div>
            )}
          </div>
        </div>
      </header>

      <main className="flex-1 max-w-[1440px] w-full mx-auto px-4 sm:px-5 py-5">{children}</main>

      {showToast && activeJob && (
        <output
          aria-live="polite"
          className="block fixed bottom-4 right-4 z-50 w-80 sm:w-96 viz-card p-3.5 shadow-2xl border-sky-500/30 space-y-1.5"
        >
          <div className="flex items-center justify-between gap-2 text-xs font-semibold">
            <span className="flex items-center gap-1.5">
              {activeJob.state === "running" && (
                <>
                  <RefreshCw className="w-3.5 h-3.5 text-sky-400 animate-spin" />
                  <span className="text-sky-300">Syncing watch over BLE…</span>
                </>
              )}
              {activeJob.state === "succeeded" && (
                <>
                  <CheckCircle2 className="w-3.5 h-3.5 text-emerald-400" />
                  <span className="text-emerald-300">Sync complete — charts updated</span>
                </>
              )}
              {activeJob.state === "failed" && (
                <>
                  <XCircle className="w-3.5 h-3.5 text-rose-400" />
                  <span className="text-rose-300">Sync failed</span>
                </>
              )}
            </span>
            {activeJob.state !== "running" && (
              <button
                type="button"
                onClick={() => setDismissedJobId(activeJob.job_id)}
                aria-label="Dismiss sync notification"
                className="text-slate-400 hover:text-slate-100 cursor-pointer"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            )}
          </div>
          <p className="text-[11px] font-mono text-slate-400 truncate">
            {activeJob.output_lines[activeJob.output_lines.length - 1] ??
              activeJob.error ??
              "Working…"}
          </p>
          <Link to="/device" className="inline-block text-[11px] text-sky-400 hover:underline">
            View full sync log →
          </Link>
        </output>
      )}
    </div>
  );
}
