import { AlertTriangle, Bluetooth, Loader2, Radio, RefreshCw, X } from "lucide-react";
import { useState } from "react";
import { useAssignDevice, useBleProbe, useBleScan } from "../../api/client";
import type { BleProbeResponse, BleScanDevice } from "../../api/types";

export function AddWatchModal({
  userId,
  onClose,
  onAssigned,
}: {
  userId: number;
  onClose: () => void;
  onAssigned: (deviceMac: string) => void;
}) {
  const bleScan = useBleScan();
  const bleProbe = useBleProbe();
  const assignDevice = useAssignDevice();

  const [manualMac, setManualMac] = useState("");
  const [label, setLabel] = useState("");
  const [selectedDevice, setSelectedDevice] = useState<{
    device_mac: string;
    name?: string | null;
    os_address?: string | null;
  } | null>(null);
  const [probeResult, setProbeResult] = useState<BleProbeResponse | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const handleSelectAndProbe = async (dev: {
    device_mac: string;
    name?: string | null;
    os_address?: string | null;
  }) => {
    setErrorMsg(null);
    setSelectedDevice(dev);
    try {
      const res = await bleProbe.mutateAsync({
        device_mac: dev.device_mac,
        device_name: dev.name,
        os_address: dev.os_address,
      });
      if (res.has_prior_data) {
        setProbeResult(res);
      } else {
        await finalizeAssign(dev, false);
      }
    } catch {
      // If probe fails (e.g. unreachable), assign directly
      await finalizeAssign(dev, false);
    }
  };

  const finalizeAssign = async (
    dev: { device_mac: string; name?: string | null; os_address?: string | null },
    resetBeforeAssign: boolean,
  ) => {
    setErrorMsg(null);
    try {
      const saved = await assignDevice.mutateAsync({
        userId,
        body: {
          device_mac: dev.device_mac,
          device_name: dev.name,
          os_address: dev.os_address,
          label: label.trim() || undefined,
          reset_before_assign: resetBeforeAssign,
        },
      });
      onAssigned(saved.device_mac);
    } catch (err) {
      setErrorMsg((err as Error).message);
    }
  };

  const scannedDevices: BleScanDevice[] = bleScan.data?.devices ?? [];

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4">
      <div className="viz-card w-full max-w-lg p-5 shadow-2xl space-y-4 max-h-[90vh] overflow-y-auto">
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-semibold flex items-center gap-2">
            <Bluetooth className="w-4 h-4 text-sky-400" />
            Add / Pair Watch
          </h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close add watch dialog"
            className="text-slate-400 hover:text-slate-100 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {probeResult && selectedDevice ? (
          <div className="space-y-4">
            <div className="rounded-xl p-4 bg-amber-500/10 border border-amber-500/30 space-y-2">
              <div className="flex items-center gap-2 text-amber-300 font-semibold text-sm">
                <AlertTriangle className="w-4 h-4 shrink-0" />
                Watch has prior historical data!
              </div>
              <p className="text-xs text-slate-300 leading-relaxed">
                <strong>{selectedDevice.name ?? selectedDevice.device_mac}</strong> contains{" "}
                <strong>{probeResult.days_detected} days</strong> of stored readings
                {probeResult.earliest_date ? ` (since ${probeResult.earliest_date})` : ""}. It may
                have been worn previously by another user.
              </p>
            </div>
            {errorMsg && <p className="text-xs text-rose-400">{errorMsg}</p>}
            <div className="flex flex-col sm:flex-row justify-end gap-2">
              <button
                type="button"
                disabled={assignDevice.isPending}
                onClick={() => void finalizeAssign(selectedDevice, false)}
                className="px-3 py-2 rounded-lg text-xs viz-pill text-slate-200 hover:text-white cursor-pointer disabled:opacity-50"
              >
                Keep &amp; Import Existing Data
              </button>
              <button
                type="button"
                disabled={assignDevice.isPending}
                onClick={() => void finalizeAssign(selectedDevice, true)}
                className="px-3.5 py-2 rounded-lg text-xs font-semibold bg-amber-500/20 text-amber-200 hover:bg-amber-500/30 border border-amber-500/40 cursor-pointer disabled:opacity-50"
              >
                {assignDevice.isPending ? "Resetting…" : "Reset Watch (0xFF) & Start Fresh"}
              </button>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <label className="block text-xs">
              <span className="text-slate-400">Optional Watch Nickname</span>
              <input
                type="text"
                maxLength={64}
                value={label}
                onChange={(e) => setLabel(e.target.value)}
                placeholder="e.g. Daily Watch, Sleep Band"
                className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
              />
            </label>

            {/* BLE Scan Section */}
            <div className="space-y-2">
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium text-slate-300">Nearby Bluetooth Devices</span>
                <button
                  type="button"
                  disabled={bleScan.isPending}
                  onClick={() => {
                    setErrorMsg(null);
                    bleScan.mutate();
                  }}
                  className="flex items-center gap-1.5 px-2.5 py-1 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/30 cursor-pointer disabled:opacity-50"
                >
                  <RefreshCw className={`w-3.5 h-3.5 ${bleScan.isPending ? "animate-spin" : ""}`} />
                  {bleScan.isPending ? "Scanning…" : "Scan BLE"}
                </button>
              </div>

              {bleProbe.isPending && (
                <div className="flex items-center gap-2 text-xs text-sky-300 viz-pill rounded-lg p-3">
                  <Loader2 className="w-4 h-4 animate-spin" />
                  Probing watch history over BLE…
                </div>
              )}

              {scannedDevices.length > 0 && (
                <div className="space-y-1.5 max-h-52 overflow-y-auto">
                  {scannedDevices.map((d) => {
                    const ownedByOther =
                      d.assigned_to_user_id !== null && d.assigned_to_user_id !== userId;
                    const ownedByMe = d.assigned_to_user_id === userId;
                    return (
                      <div
                        key={d.device_mac}
                        className="flex items-center justify-between gap-2 viz-pill rounded-lg px-3 py-2 text-xs"
                      >
                        <div className="min-w-0">
                          <div className="flex items-center gap-1.5">
                            <Radio className="w-3.5 h-3.5 text-sky-400 shrink-0" />
                            <span className="font-semibold truncate">
                              {d.name ?? "Unknown Device"}
                            </span>
                            {d.rssi !== null && (
                              <span className="text-[10px] font-mono text-slate-400">
                                {d.rssi} dBm
                              </span>
                            )}
                          </div>
                          <div className="font-mono text-[11px] text-slate-400">{d.device_mac}</div>
                        </div>

                        {ownedByOther ? (
                          <span className="text-[11px] text-amber-300 shrink-0">
                            Owned by {d.assigned_to_display_name}
                          </span>
                        ) : ownedByMe ? (
                          <span className="text-[11px] text-emerald-400 shrink-0">Assigned</span>
                        ) : (
                          <button
                            type="button"
                            disabled={bleProbe.isPending || assignDevice.isPending}
                            onClick={() => void handleSelectAndProbe(d)}
                            className="px-2.5 py-1 rounded-md text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 cursor-pointer shrink-0 disabled:opacity-50"
                          >
                            Pair
                          </button>
                        )}
                      </div>
                    );
                  })}
                </div>
              )}
            </div>

            {/* Manual MAC Entry */}
            <div className="pt-3 border-t border-white/10 space-y-2">
              <span className="text-xs font-medium text-slate-300 block">
                Or Enter MAC Address Manually
              </span>
              <div className="flex gap-2">
                <input
                  type="text"
                  value={manualMac}
                  onChange={(e) => setManualMac(e.target.value)}
                  placeholder="AA:BB:CC:DD:EE:FF"
                  className="flex-1 rounded-lg px-2.5 py-1.5 text-xs viz-pill font-mono"
                />
                <button
                  type="button"
                  disabled={!manualMac.trim() || bleProbe.isPending || assignDevice.isPending}
                  onClick={() =>
                    void handleSelectAndProbe({
                      device_mac: manualMac.trim(),
                    })
                  }
                  className="px-3 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/30 cursor-pointer disabled:opacity-50"
                >
                  Add Watch
                </button>
              </div>
            </div>

            {errorMsg && (
              <div className="rounded-lg p-2.5 text-xs bg-rose-500/10 border border-rose-500/25 text-rose-300">
                {errorMsg}
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
