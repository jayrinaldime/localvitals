import type { EChartsCoreOption } from "echarts";
import { Battery, Cpu, RefreshCw, Terminal } from "lucide-react";
import { useMemo, useState } from "react";
import { useDeviceStatus, useSyncStatus, useTriggerSync } from "../api/client";
import { EChartBox } from "../components/charts/EChartBox";
import { formatRelativeTime } from "../utils/format";

export function DevicePage() {
  const { data, isLoading } = useDeviceStatus(30);
  const syncStatus = useSyncStatus();
  const triggerSync = useTriggerSync();
  const [lookback, setLookback] = useState<string>("auto");

  const isSyncing = syncStatus.data?.state === "running" || triggerSync.isPending;

  const batteryOption = useMemo<EChartsCoreOption>(() => {
    const pts = data?.battery_history ?? [];
    return {
      animation: false,
      grid: { left: 42, right: 16, top: 18, bottom: 28 },
      tooltip: {
        trigger: "axis",
        backgroundColor: "#182032",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      xAxis: {
        type: "category",
        data: pts.map((b) => new Date(b.recorded_ts_utc * 1000).toLocaleDateString()),
        axisLabel: { color: "#94a3b8", fontSize: 11 },
      },
      yAxis: {
        type: "value",
        min: 0,
        max: 100,
        splitLine: { lineStyle: { color: "rgba(148,163,184,0.08)" } },
        axisLabel: { color: "#94a3b8", fontSize: 11, formatter: "{value}%" },
      },
      series: [
        {
          name: "Battery %",
          type: "line",
          data: pts.map((b) => b.level_pct),
          smooth: 0.2,
          lineStyle: { color: "#34d399", width: 2 },
          areaStyle: { color: "rgba(52, 211, 153, 0.14)" },
        },
      ],
    };
  }, [data?.battery_history]);

  if (isLoading) {
    return <div className="text-sm text-slate-400 py-10">Loading device telemetry…</div>;
  }

  return (
    <div className="space-y-5">
      <div className="flex items-center justify-between flex-wrap gap-3">
        <div>
          <h1 className="text-lg font-semibold tracking-tight">Device &amp; Sync Audit</h1>
          <p className="text-xs text-slate-400">
            Watch identity, sensor configs, battery history, live BLE sync trigger, and SQLite audit
          </p>
        </div>

        <div className="flex items-center gap-2">
          <select
            aria-label="Sync lookback window"
            value={lookback}
            onChange={(e) => setLookback(e.target.value)}
            className="viz-pill rounded-lg px-2.5 py-1.5 text-xs text-slate-200"
          >
            <option value="auto">Auto incremental</option>
            <option value="3">Last 3 days</option>
            <option value="7">Last 7 days</option>
            <option value="14">Last 14 days</option>
          </select>
          <button
            type="button"
            disabled={isSyncing}
            onClick={() => triggerSync.mutate(lookback === "auto" ? undefined : Number(lookback))}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/30 cursor-pointer disabled:opacity-60"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${isSyncing ? "animate-spin" : ""}`} />
            {isSyncing ? "Syncing Watch…" : "Sync Now"}
          </button>
        </div>
      </div>

      {syncStatus.data && syncStatus.data.output_lines.length > 0 && (
        <div className="viz-card p-4 space-y-2">
          <div className="flex items-center justify-between text-xs">
            <span className="flex items-center gap-1.5 font-semibold text-slate-300">
              <Terminal className="w-3.5 h-3.5 text-sky-400" />
              Live Sync Output (Job #{syncStatus.data.job_id} — {syncStatus.data.state})
            </span>
            {syncStatus.data.exit_code !== null && (
              <span className="font-mono text-slate-400">exit {syncStatus.data.exit_code}</span>
            )}
          </div>
          <pre className="text-[11px] font-mono text-slate-300 bg-black/40 rounded-lg p-3 max-h-48 overflow-y-auto whitespace-pre-wrap">
            {syncStatus.data.output_lines.join("\n")}
          </pre>
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div className="viz-card p-5 space-y-3">
          <div className="flex items-center gap-2">
            <Cpu className="w-4 h-4 text-sky-400" />
            <h2 className="text-sm font-semibold">Watch Identity &amp; Sensor Configs</h2>
          </div>

          {data?.device ? (
            <dl className="grid grid-cols-2 gap-2.5 text-xs">
              <div className="viz-pill rounded-lg p-2.5">
                <dt className="text-slate-400">Device Name</dt>
                <dd className="font-semibold mt-0.5">{data.device.name ?? "Unknown"}</dd>
              </div>
              <div className="viz-pill rounded-lg p-2.5">
                <dt className="text-slate-400">MAC Address</dt>
                <dd className="font-mono font-semibold mt-0.5">{data.device.device_mac}</dd>
              </div>
              <div className="viz-pill rounded-lg p-2.5">
                <dt className="text-slate-400">Firmware</dt>
                <dd className="font-mono mt-0.5">{data.device.firmware_rev ?? "—"}</dd>
              </div>
              <div className="viz-pill rounded-lg p-2.5">
                <dt className="text-slate-400">Hardware</dt>
                <dd className="font-mono mt-0.5">{data.device.hardware_rev ?? "—"}</dd>
              </div>
            </dl>
          ) : (
            <p className="text-xs text-slate-400">No watch registered yet. Run watchctl sync.</p>
          )}

          {data && data.configs.length > 0 && (
            <div className="pt-2 space-y-1.5">
              <div className="text-xs font-semibold text-slate-400">Active Sensor Intervals</div>
              {data.configs.map((c) => (
                <div
                  key={c.config_key}
                  className="flex items-center justify-between text-xs viz-pill rounded-lg px-3 py-2"
                >
                  <span className="font-mono text-slate-300">{c.config_key}</span>
                  <span className="font-mono text-slate-400 truncate max-w-[60%]">
                    {c.config_json}
                  </span>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="viz-card p-5">
          <div className="flex items-center gap-2 mb-2">
            <Battery className="w-4 h-4 text-emerald-400" />
            <h2 className="text-sm font-semibold">Battery History (30D)</h2>
          </div>
          {data && data.battery_history.length > 0 ? (
            <EChartBox option={batteryOption} height={210} />
          ) : (
            <p className="text-xs text-slate-400 py-8">No battery readings recorded yet.</p>
          )}
        </div>
      </div>

      {/* Sync Runs Audit Log */}
      <div className="viz-card p-5 overflow-x-auto">
        <div className="flex items-center gap-2 mb-3">
          <RefreshCw className="w-4 h-4 text-sky-400" />
          <h2 className="text-sm font-semibold">Recent Sync Runs</h2>
        </div>
        <table className="w-full text-xs text-left tabular-nums">
          <thead className="text-slate-400 border-b border-white/10">
            <tr>
              <th className="py-2 pr-4">Run</th>
              <th className="py-2 pr-4">Status</th>
              <th className="py-2 pr-4">Finished</th>
              <th className="py-2 pr-4">Lookback</th>
              <th className="py-2">Domains (inserted / updated / unchanged)</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-white/5">
            {(data?.sync_runs ?? []).map((r) => (
              <tr key={r.run_id}>
                <td className="py-2.5 pr-4 font-mono">#{r.run_id}</td>
                <td className="py-2.5 pr-4">
                  <span
                    className={`px-2 py-0.5 rounded text-[11px] font-semibold ${
                      r.status === "completed"
                        ? "bg-emerald-500/15 text-emerald-400"
                        : "bg-amber-500/15 text-amber-300"
                    }`}
                  >
                    {r.status}
                  </span>
                </td>
                <td className="py-2.5 pr-4 text-slate-400">
                  {formatRelativeTime(r.finished_utc ?? r.started_utc)}
                </td>
                <td className="py-2.5 pr-4">{r.lookback_days}d</td>
                <td className="py-2.5 text-slate-300">
                  <div className="flex flex-wrap gap-1.5">
                    {r.domains.map((d) => (
                      <span key={d.domain} className="viz-pill rounded px-2 py-0.5 text-[11px]">
                        {d.domain}: +{d.inserted} / ~{d.updated} / ={d.unchanged}
                      </span>
                    ))}
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
