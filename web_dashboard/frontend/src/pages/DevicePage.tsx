import type { EChartsCoreOption } from "echarts";
import {
  AlertTriangle,
  Battery,
  BatteryCharging,
  Cpu,
  KeyRound,
  Plus,
  RefreshCw,
  Terminal,
  Trash2,
} from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import {
  useDeviceStatus,
  useSyncStatus,
  useTriggerSync,
  useUpdateSyncInterval,
  useUserDevices,
} from "../api/client";
import type { AssignedDeviceSummary } from "../api/types";
import { EChartBox } from "../components/charts/EChartBox";
import { AddWatchModal } from "../components/device/AddWatchModal";
import { AuthKeyModal } from "../components/device/AuthKeyModal";
import { DeviceAlarmsCard } from "../components/device/DeviceAlarmsCard";
import { RemoveWatchModal } from "../components/device/RemoveWatchModal";
import { SmartScalesCard } from "../components/device/SmartScalesCard";
import { WatchConfigCard } from "../components/device/WatchConfigCard";
import { useProfile } from "../state/profile";
import { formatRelativeTime } from "../utils/format";
import { driverDisplayLabel, isHelioDriver } from "../utils/helioAuthKey";

export function DevicePage() {
  const { activeUser, activeUserId } = useProfile();
  const { data: userDevices = [], isLoading: loadingDevices } = useUserDevices(activeUserId);
  const [selectedMac, setSelectedMac] = useState<string | null>(null);
  const [showAddModal, setShowAddModal] = useState(false);
  const [removingDevice, setRemovingDevice] = useState<AssignedDeviceSummary | null>(null);
  const [authKeyDevice, setAuthKeyDevice] = useState<AssignedDeviceSummary | null>(null);

  // Keep selectedMac synced to the active profile's watches
  useEffect(() => {
    const first = userDevices[0];
    if (!first) {
      setSelectedMac(null);
      return;
    }
    if (!selectedMac || !userDevices.some((d) => d.device_mac === selectedMac)) {
      setSelectedMac(first.device_mac);
    }
  }, [selectedMac, userDevices]);

  const { data, isLoading } = useDeviceStatus(30, selectedMac);
  const syncStatus = useSyncStatus();
  const triggerSync = useTriggerSync();
  const updateSyncInterval = useUpdateSyncInterval();
  const [lookback, setLookback] = useState<string>("auto");
  const selectedDevice = useMemo(
    () => userDevices.find((d) => d.device_mac === selectedMac) ?? null,
    [selectedMac, userDevices],
  );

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

  if (loadingDevices || isLoading) {
    return <div className="text-sm text-slate-400 py-10">Loading devices &amp; telemetry…</div>;
  }

  return (
    <div className="space-y-5">
      <div className="flex items-center justify-between flex-wrap gap-3">
        <div>
          <h1 className="text-lg font-semibold tracking-tight">Devices &amp; Sync Audit</h1>
          <p className="text-xs text-slate-400">
            Watches assigned to{" "}
            <span className="text-slate-200 font-medium">
              {activeUser?.display_name ?? "profile"}
            </span>
            {" · "}merge strategy:{" "}
            <span className="font-mono text-sky-300">{activeUser?.merge_strategy ?? "max"}</span>
          </p>
        </div>

        <div className="flex items-center gap-2">
          {activeUserId !== null && (
            <button
              type="button"
              onClick={() => setShowAddModal(true)}
              className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold bg-emerald-500/15 text-emerald-300 hover:bg-emerald-500/25 border border-emerald-500/30 cursor-pointer"
            >
              <Plus className="w-3.5 h-3.5" />
              Add Watch
            </button>
          )}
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
            disabled={isSyncing || !selectedMac}
            onClick={() =>
              triggerSync.mutate({
                days: lookback === "auto" ? undefined : Number(lookback),
                deviceMac: selectedMac ?? undefined,
              })
            }
            className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/30 cursor-pointer disabled:opacity-60"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${isSyncing ? "animate-spin" : ""}`} />
            {isSyncing ? "Syncing Watch…" : "Sync Now"}
          </button>
        </div>
      </div>

      {/* My Watches Strip */}
      {userDevices.length > 0 ? (
        <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-3">
          {userDevices.map((dev, idx) => {
            const isSelected = dev.device_mac === selectedMac;
            const bat = dev.latest_battery;
            const isHelio = isHelioDriver(dev.driver_id);
            const hasKey = Boolean(dev.has_auth_key);
            return (
              <div
                key={dev.device_mac}
                className={`viz-card p-4 transition-colors space-y-3 ${
                  isSelected ? "border-sky-500/50 bg-sky-500/[0.04]" : ""
                }`}
              >
                <div className="flex items-start justify-between gap-2">
                  <button
                    type="button"
                    onClick={() => setSelectedMac(dev.device_mac)}
                    className="text-left min-w-0 flex-1 cursor-pointer"
                  >
                    <div className="flex items-center gap-2 flex-wrap">
                      <span
                        className={`w-2 h-2 rounded-full shrink-0 ${
                          isSelected ? "bg-sky-400" : "bg-slate-500"
                        }`}
                      />
                      <span className="text-sm font-semibold truncate">
                        {dev.label || dev.name || dev.device_mac}
                      </span>
                      <span
                        className={`px-1.5 py-0.5 rounded text-[10px] font-semibold border ${
                          isHelio
                            ? "bg-violet-500/15 text-violet-300 border-violet-500/30"
                            : "bg-slate-500/15 text-slate-300 border-slate-500/30"
                        }`}
                      >
                        {driverDisplayLabel(dev.driver_id)}
                      </span>
                    </div>
                    <div className="text-[11px] text-slate-400 mt-0.5 flex items-center gap-2">
                      <span className="font-mono">{dev.device_mac}</span>
                      <span>·</span>
                      <span>{idx === 0 ? "Primary" : `Priority ${dev.priority}`}</span>
                    </div>
                  </button>

                  {bat && (
                    <span className="flex items-center gap-1 text-xs font-semibold tabular-nums shrink-0">
                      {bat.is_charging ? (
                        <BatteryCharging className="w-3.5 h-3.5 text-emerald-400" />
                      ) : (
                        <Battery className="w-3.5 h-3.5 text-slate-400" />
                      )}
                      {bat.level_pct}%
                    </span>
                  )}
                </div>

                {isHelio && (
                  <div className="flex items-center justify-between gap-2 text-[11px]">
                    <span
                      className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full font-semibold border ${
                        hasKey
                          ? "bg-emerald-500/15 text-emerald-400 border-emerald-500/30"
                          : "bg-amber-500/15 text-amber-300 border-amber-500/30"
                      }`}
                    >
                      <KeyRound className="w-3 h-3" />
                      {hasKey ? "Auth Key Set" : "Auth Key Missing"}
                    </span>
                    <button
                      type="button"
                      onClick={() => setAuthKeyDevice(dev)}
                      className="text-[11px] font-semibold text-sky-300 hover:text-sky-200 cursor-pointer"
                    >
                      {hasKey ? "Update Key" : "Set Key"}
                    </button>
                  </div>
                )}

                <div className="flex items-center justify-between text-[11px] text-slate-400 pt-2 border-t border-white/5 gap-2 flex-wrap">
                  <span>Synced {formatRelativeTime(dev.last_sync_utc)}</span>
                  <div className="flex items-center gap-1.5">
                    <select
                      aria-label={`Sync interval for ${dev.device_mac}`}
                      value={dev.sync_interval_minutes ?? ""}
                      disabled={updateSyncInterval.isPending}
                      onChange={(e) => {
                        const raw = e.target.value;
                        updateSyncInterval.mutate({
                          deviceMac: dev.device_mac,
                          syncIntervalMinutes: raw ? Number(raw) : null,
                        });
                      }}
                      className="viz-pill rounded-md px-1.5 py-0.5 text-[10px] text-slate-300"
                    >
                      <option value="">Default</option>
                      <option value="15">15m</option>
                      <option value="30">30m</option>
                      <option value="60">60m</option>
                    </select>
                    <button
                      type="button"
                      disabled={isSyncing}
                      onClick={() => triggerSync.mutate({ deviceMac: dev.device_mac })}
                      className="px-2 py-1 rounded-md viz-pill text-sky-300 hover:border-sky-500/40 cursor-pointer disabled:opacity-50"
                    >
                      Sync
                    </button>
                    <button
                      type="button"
                      onClick={() => setRemovingDevice(dev)}
                      className="p-1 rounded-md viz-pill text-slate-400 hover:text-rose-300 hover:border-rose-500/40 cursor-pointer"
                      title="Remove watch (preserves server history)"
                      aria-label={`Remove ${dev.device_mac}`}
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                </div>
              </div>
            );
          })}
        </div>
      ) : (
        <div className="viz-card p-6 text-center space-y-3">
          <p className="text-sm font-medium text-slate-200">No watches assigned to this profile</p>
          <p className="text-xs text-slate-400">
            Pair a watch via Bluetooth to start syncing biometrics. All previously recorded server
            health history remains safely stored under your profile.
          </p>
          {activeUserId !== null && (
            <button
              type="button"
              onClick={() => setShowAddModal(true)}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/30 cursor-pointer"
            >
              <Plus className="w-3.5 h-3.5" />
              Add Your First Watch
            </button>
          )}
        </div>
      )}

      {selectedDevice &&
        isHelioDriver(selectedDevice.driver_id) &&
        !selectedDevice.has_auth_key && (
          <div className="rounded-xl p-3.5 bg-amber-500/10 border border-amber-500/30 flex items-center justify-between gap-3 flex-wrap">
            <div className="flex items-center gap-2 text-xs text-amber-300">
              <AlertTriangle className="w-4 h-4 shrink-0" />
              <span>
                <strong>
                  {selectedDevice.label || selectedDevice.name || selectedDevice.device_mac}
                </strong>{" "}
                is missing its 16-byte Amazfit authKey. Set it before running Sync Now or Find
                Watch.
              </span>
            </div>
            <button
              type="button"
              onClick={() => setAuthKeyDevice(selectedDevice)}
              className="px-3 py-1.5 rounded-lg text-xs font-semibold bg-amber-500/20 text-amber-200 hover:bg-amber-500/30 border border-amber-500/40 cursor-pointer shrink-0"
            >
              Set Auth Key
            </button>
          </div>
        )}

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

      {selectedMac && (
        <>
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
            <div className="viz-card p-5 space-y-3">
              <div className="flex items-center gap-2">
                <Cpu className="w-4 h-4 text-sky-400" />
                <h2 className="text-sm font-semibold">Watch Identity</h2>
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
                <p className="text-xs text-slate-400">
                  Watch assigned — run a sync to populate firmware &amp; hardware metadata.
                </p>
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

          <WatchConfigCard deviceMac={selectedMac} />

          {selectedDevice?.supports_alarms && <DeviceAlarmsCard deviceMac={selectedMac} />}

          <SmartScalesCard />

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
        </>
      )}

      {showAddModal && activeUserId !== null && (
        <AddWatchModal
          userId={activeUserId}
          onClose={() => setShowAddModal(false)}
          onAssigned={(mac) => {
            setShowAddModal(false);
            setSelectedMac(mac);
          }}
        />
      )}

      {removingDevice && activeUserId !== null && (
        <RemoveWatchModal
          userId={activeUserId}
          device={removingDevice}
          onClose={() => setRemovingDevice(null)}
        />
      )}

      {authKeyDevice && (
        <AuthKeyModal device={authKeyDevice} onClose={() => setAuthKeyDevice(null)} />
      )}
    </div>
  );
}
