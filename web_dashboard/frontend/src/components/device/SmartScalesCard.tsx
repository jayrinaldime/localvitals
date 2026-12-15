import { useState } from "react";
import {
  usePairScale,
  useScanScales,
  useScales,
  useSyncScaleNow,
  useUpdateScaleSettings,
  useUpdateScaleSlots,
} from "../../api/client";
import type { ScaleDeviceItem } from "../../api/types";
import { useProfile } from "../../state/profile";

export function SmartScalesCard() {
  const { data: scalesData, isLoading } = useScales();
  const { users } = useProfile();
  const scanMut = useScanScales();
  const pairMut = usePairScale();
  const syncMut = useSyncScaleNow();
  const settingsMut = useUpdateScaleSettings();
  const slotsMut = useUpdateScaleSlots();

  const [wizardOpen, setWizardOpen] = useState(false);
  const [manualMac, setManualMac] = useState("");
  const [manualName, setManualName] = useState("Omron KRD-703T");
  const [statusMsg, setStatusMsg] = useState<string | null>(null);

  const scales = scalesData?.scales ?? [];

  const handlePair = async (mac: string, name?: string) => {
    setStatusMsg(null);
    try {
      await pairMut.mutateAsync({ mac, name: name || manualName });
      setWizardOpen(false);
      setStatusMsg(`Paired smart scale ${mac}.`);
    } catch (err) {
      setStatusMsg(err instanceof Error ? err.message : "Pairing failed");
    }
  };

  return (
    <section className="rounded-xl border border-slate-800 bg-slate-900/60 p-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-base font-semibold text-slate-100">Smart Scales (BLE)</h2>
          <p className="text-xs text-slate-400">
            Sequential shared-adapter sync with battery-saving cooldowns and Slots 1–4 profile mapping.
          </p>
        </div>
        <button
          type="button"
          onClick={() => setWizardOpen((v) => !v)}
          className="rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-indigo-500"
        >
          {wizardOpen ? "Close Wizard" : "+ Add Smart Scale"}
        </button>
      </div>

      {statusMsg && (
        <p className="mt-3 rounded-lg border border-slate-700 bg-slate-800/70 px-3 py-2 text-xs text-slate-200">
          {statusMsg}
        </p>
      )}

      {wizardOpen && (
        <div className="mt-4 space-y-3 rounded-lg border border-slate-700 bg-slate-950/70 p-4">
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              disabled={scanMut.isPending}
              onClick={() => scanMut.mutate(10)}
              className="rounded-md bg-slate-700 px-3 py-1.5 text-xs font-medium text-slate-100 hover:bg-slate-600 disabled:opacity-50"
            >
              {scanMut.isPending ? "Scanning..." : "1. Scan BLE Scales"}
            </button>
            <span className="text-xs text-slate-400">
              Put the scale in pairing mode (-P- blinking) before clicking Pair.
            </span>
          </div>

          {scanMut.data?.items && scanMut.data.items.length > 0 && (
            <div className="space-y-1.5">
              {scanMut.data.items.map((item) => (
                <div
                  key={item.mac}
                  className="flex items-center justify-between rounded-md border border-slate-800 bg-slate-900 px-3 py-2 text-xs"
                >
                  <div>
                    <span className="font-medium text-slate-100">{item.name}</span>{" "}
                    <span className="font-mono text-slate-400">({item.mac})</span>{" "}
                    <span className="text-slate-500">{item.rssi} dBm</span>
                  </div>
                  <button
                    type="button"
                    disabled={pairMut.isPending}
                    onClick={() => void handlePair(item.mac, item.name)}
                    className="rounded bg-emerald-600 px-2.5 py-1 text-xs font-medium text-white hover:bg-emerald-500"
                  >
                    Pair
                  </button>
                </div>
              ))}
            </div>
          )}

          <div className="flex flex-wrap items-center gap-2 pt-1">
            <input
              type="text"
              placeholder="MAC (AA:BB:CC:DD:EE:FF)"
              value={manualMac}
              onChange={(e) => setManualMac(e.target.value)}
              className="rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1.5 text-xs text-slate-100"
            />
            <input
              type="text"
              placeholder="Scale Name"
              value={manualName}
              onChange={(e) => setManualName(e.target.value)}
              className="rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1.5 text-xs text-slate-100"
            />
            <button
              type="button"
              disabled={!manualMac.trim() || pairMut.isPending}
              onClick={() => void handlePair(manualMac.trim(), manualName.trim())}
              className="rounded-md bg-emerald-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-emerald-500 disabled:opacity-50"
            >
              Pair by MAC
            </button>
          </div>
        </div>
      )}

      {isLoading ? (
        <p className="mt-4 text-xs text-slate-400">Loading smart scales...</p>
      ) : scales.length === 0 ? (
        <p className="mt-4 text-xs text-slate-400">
          No BLE smart scales registered yet. Use &quot;+ Add Smart Scale&quot; to pair your Omron KRD-703T.
        </p>
      ) : (
        <div className="mt-4 space-y-4">
          {scales.map((scale) => (
            <ScaleItemPanel
              key={scale.device_mac}
              scale={scale}
              users={users}
              onSync={() => {
                setStatusMsg(null);
                syncMut.mutate(scale.device_mac, {
                  onSuccess: (res) =>
                    setStatusMsg(
                      `Synced ${scale.device_mac}: ${res.stats.inserted ?? 0} new record(s), battery ${res.battery_pct ?? "--"}%`,
                    ),
                  onError: (err) =>
                    setStatusMsg(err instanceof Error ? err.message : "Scale sync failed"),
                });
              }}
              syncing={syncMut.isPending}
              onRepair={() => void handlePair(scale.device_mac, scale.name)}
              onUpdateSettings={(patch) =>
                settingsMut.mutate({ mac: scale.device_mac, ...patch })
              }
              onUpdateSlots={(slots) =>
                slotsMut.mutate({ mac: scale.device_mac, slots })
              }
            />
          ))}
        </div>
      )}
    </section>
  );
}

function ScaleItemPanel({
  scale,
  users,
  onSync,
  syncing,
  onRepair,
  onUpdateSettings,
  onUpdateSlots,
}: {
  scale: ScaleDeviceItem;
  users: Array<{ user_id: number; display_name: string; slug: string }>;
  onSync: () => void;
  syncing: boolean;
  onRepair: () => void;
  onUpdateSettings: (patch: {
    sync_interval_minutes?: number;
    post_data_cooldown_minutes?: number;
    max_daily_attempts?: number;
  }) => void;
  onUpdateSlots: (
    slots: Array<{ slot_index: number; user_id: number | null; ignore_before_date?: string | null }>,
  ) => void;
}) {
  const [intervalMin, setIntervalMin] = useState(scale.settings.sync_interval_minutes);
  const [cooldownMin, setCooldownMin] = useState(scale.settings.post_data_cooldown_minutes);
  const [maxAttempts, setMaxAttempts] = useState(scale.settings.max_daily_attempts);

  return (
    <div className="space-y-3 rounded-lg border border-slate-800 bg-slate-950/60 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2.5">
          <span className="text-sm font-semibold text-slate-100">{scale.name}</span>
          <span className="font-mono text-xs text-slate-400">{scale.device_mac}</span>
          <span className="rounded-full bg-slate-800 px-2 py-0.5 text-xs text-emerald-300">
            Battery: {scale.battery_pct != null ? `${scale.battery_pct}%` : "--"}
          </span>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={syncing}
            onClick={onSync}
            className="rounded-md bg-indigo-600 px-3 py-1 text-xs font-medium text-white hover:bg-indigo-500 disabled:opacity-50"
          >
            {syncing ? "Syncing..." : "Sync Scale Now"}
          </button>
          <button
            type="button"
            onClick={onRepair}
            className="rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1 text-xs text-slate-300 hover:bg-slate-800"
          >
            Re-pair
          </button>
        </div>
      </div>

      <div className="grid grid-cols-1 gap-3 sm:grid-cols-4">
        <label className="text-xs text-slate-400">
          Check Interval (min)
          <input
            type="number"
            min={1}
            max={1440}
            value={intervalMin}
            onChange={(e) => setIntervalMin(Number(e.target.value))}
            className="mt-1 w-full rounded border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-slate-100"
          />
        </label>
        <label className="text-xs text-slate-400">
          Post-Data Cooldown (min)
          <input
            type="number"
            min={0}
            max={1440}
            value={cooldownMin}
            onChange={(e) => setCooldownMin(Number(e.target.value))}
            className="mt-1 w-full rounded border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-slate-100"
          />
        </label>
        <label className="text-xs text-slate-400">
          Max Daily Attempts
          <input
            type="number"
            min={1}
            max={100}
            value={maxAttempts}
            onChange={(e) => setMaxAttempts(Number(e.target.value))}
            className="mt-1 w-full rounded border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-slate-100"
          />
        </label>
        <div className="flex items-end">
          <button
            type="button"
            onClick={() =>
              onUpdateSettings({
                sync_interval_minutes: intervalMin,
                post_data_cooldown_minutes: cooldownMin,
                max_daily_attempts: maxAttempts,
              })
            }
            className="w-full rounded-md bg-slate-800 px-3 py-1.5 text-xs font-medium text-slate-100 hover:bg-slate-700"
          >
            Save Policy
          </button>
        </div>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full text-left text-xs">
          <thead>
            <tr className="border-b border-slate-800 text-slate-400">
              <th className="py-1.5 pr-3">Slot</th>
              <th className="py-1.5 pr-3">Assigned Profile</th>
              <th className="py-1.5">Profile Sync Status</th>
            </tr>
          </thead>
          <tbody>
            {scale.slots.map((slot) => (
              <tr key={slot.slot_index} className="border-b border-slate-900">
                <td className="py-1.5 pr-3 font-medium text-slate-200">Slot {slot.slot_index}</td>
                <td className="py-1.5 pr-3">
                  <select
                    value={slot.user_id ?? ""}
                    onChange={(e) => {
                      const val = e.target.value ? Number(e.target.value) : null;
                      onUpdateSlots([{ slot_index: slot.slot_index, user_id: val }]);
                    }}
                    className="rounded border border-slate-700 bg-slate-900 px-2 py-1 text-xs text-slate-100"
                  >
                    <option value="">Unmapped</option>
                    {users.map((u) => (
                      <option key={u.user_id} value={u.user_id}>
                        {u.display_name} ({u.slug})
                      </option>
                    ))}
                  </select>
                </td>
                <td className="py-1.5">
                  <span
                    className={`rounded-full px-2 py-0.5 text-[11px] ${
                      slot.profile_sync_status === "synced"
                        ? "bg-emerald-900/50 text-emerald-300"
                        : slot.profile_sync_status === "pending_scale_push"
                          ? "bg-amber-900/50 text-amber-300"
                          : "bg-slate-800 text-slate-400"
                    }`}
                  >
                    {slot.profile_sync_status === "pending_scale_push"
                      ? "Pending scale push"
                      : slot.profile_sync_status === "synced"
                        ? "Synced"
                        : "Unmapped"}
                  </span>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
