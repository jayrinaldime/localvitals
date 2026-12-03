import { AlertTriangle, ShieldCheck, X } from "lucide-react";
import { useState } from "react";
import { useUnassignDevice } from "../../api/client";
import type { AssignedDeviceSummary } from "../../api/types";

export function RemoveWatchModal({
  userId,
  device,
  onClose,
}: {
  userId: number;
  device: AssignedDeviceSummary;
  onClose: () => void;
}) {
  const unassign = useUnassignDevice();
  const [needsForceConfirm, setNeedsForceConfirm] = useState(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const handleRemove = async (forceWithoutReset: boolean) => {
    setErrorMsg(null);
    try {
      const res = await unassign.mutateAsync({
        userId,
        deviceMac: device.device_mac,
        forceWithoutReset,
      });
      if (res.unassigned) {
        onClose();
      } else if (res.requires_force_confirm) {
        setNeedsForceConfirm(true);
        setStatusMessage(res.message);
      }
    } catch (err) {
      setErrorMsg((err as Error).message);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4">
      <div className="viz-card w-full max-w-md p-5 shadow-2xl space-y-4">
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-semibold">Remove Watch</h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close remove watch dialog"
            className="text-slate-400 hover:text-slate-100 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {needsForceConfirm ? (
          <div className="space-y-4">
            <div className="rounded-xl p-3.5 bg-amber-500/10 border border-amber-500/30 space-y-1.5">
              <div className="flex items-center gap-2 text-amber-300 font-semibold text-xs">
                <AlertTriangle className="w-4 h-4 shrink-0" />
                Watch Unreachable Over BLE
              </div>
              <p className="text-xs text-slate-300 leading-relaxed">
                {statusMessage ??
                  "The watch appears to be out of range or powered off. Remove it from the server without wiping the physical watch?"}
              </p>
            </div>
            {errorMsg && <p className="text-xs text-rose-400">{errorMsg}</p>}
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={onClose}
                className="px-3 py-1.5 rounded-lg text-xs viz-pill text-slate-300 hover:text-white cursor-pointer"
              >
                Cancel
              </button>
              <button
                type="button"
                disabled={unassign.isPending}
                onClick={() => void handleRemove(true)}
                className="px-3.5 py-1.5 rounded-lg text-xs font-semibold bg-rose-500/25 text-rose-200 hover:bg-rose-500/35 border border-rose-500/40 cursor-pointer disabled:opacity-50"
              >
                {unassign.isPending ? "Removing…" : "Remove Anyway"}
              </button>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <p className="text-xs text-slate-300 leading-relaxed">
              Remove <strong>{device.label || device.name || device.device_mac}</strong>{" "}
              <span className="font-mono text-slate-400">({device.device_mac})</span> from this
              profile?
            </p>
            <div className="rounded-xl p-3 bg-emerald-500/10 border border-emerald-500/25 flex items-start gap-2 text-xs text-emerald-200">
              <ShieldCheck className="w-4 h-4 text-emerald-400 shrink-0 mt-0.5" />
              <span>
                <strong>All server health history is KEPT.</strong> We will attempt a BLE factory
                reset (0xFF) to wipe data on the physical watch itself and clear pending sensor
                overrides.
              </span>
            </div>
            {errorMsg && <p className="text-xs text-rose-400">{errorMsg}</p>}
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={onClose}
                className="px-3 py-1.5 rounded-lg text-xs viz-pill text-slate-300 hover:text-white cursor-pointer"
              >
                Cancel
              </button>
              <button
                type="button"
                disabled={unassign.isPending}
                onClick={() => void handleRemove(false)}
                className="px-3.5 py-1.5 rounded-lg text-xs font-semibold bg-rose-500/20 text-rose-200 hover:bg-rose-500/30 border border-rose-500/35 cursor-pointer disabled:opacity-50"
              >
                {unassign.isPending ? "Resetting & Removing…" : "Reset & Remove Watch"}
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
