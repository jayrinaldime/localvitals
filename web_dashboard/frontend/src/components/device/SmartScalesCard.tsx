import { useState } from "react";
import {
  usePairScale,
  useScales,
  useScanScales,
  useSyncScaleNow,
  useUpdateScaleSettings,
  useUpdateScaleSlots,
} from "../../api/client";
import type { ScaleDeviceItem } from "../../api/types";
import { useProfile } from "../../state/profile";

function formatUtcTimestamp(ts: number | null | undefined): string {
  if (!ts) return "Never";
  return new Date(ts * 1000).toLocaleString(undefined, {
    month: "short",
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  });
}

function utcToDateInput(ts: number | null | undefined): string {
  if (!ts) return "";
  return new Date(ts * 1000).toISOString().slice(0, 10);
}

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
    <section className="viz-card p-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-base font-semibold text-[var(--text-primary)]">Smart Scales (BLE)</h2>
          <p className="text-xs text-[var(--text-secondary)]">
            Sequential shared-adapter sync with battery-saving cooldowns and Slots 1–4 profile
            mapping.
          </p>
        </div>
        <button
          type="button"
          onClick={() => setWizardOpen((v) => !v)}
          className="rounded-lg bg-sky-500/15 border border-sky-400/30 px-3 py-1.5 text-xs font-medium text-sky-400 hover:bg-sky-500/25"
        >
          {wizardOpen ? "Close Wizard" : "+ Add Smart Scale"}
        </button>
      </div>

      {statusMsg && (
        <p className="mt-3 viz-pill rounded-lg px-3 py-2 text-xs text-[var(--text-primary)]">
          {statusMsg}
        </p>
      )}

      {wizardOpen && (
        <div className="mt-4 space-y-3 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-elevated)] p-4">
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              disabled={scanMut.isPending}
              onClick={() => scanMut.mutate()}
              className="viz-pill rounded-md px-3 py-1.5 text-xs font-medium text-[var(--text-primary)] hover:border-[var(--border-focus)] disabled:opacity-50"
            >
              {scanMut.isPending ? "Scanning..." : "1. Scan BLE Scales"}
            </button>
            <span className="text-xs text-[var(--text-secondary)]">
              Put the scale in pairing mode (-P- blinking) before clicking Pair.
            </span>
          </div>

          {scanMut.data?.items && scanMut.data.items.length > 0 && (
            <div className="space-y-1.5">
              {scanMut.data.items.map((item) => (
                <div
                  key={item.mac}
                  className="flex items-center justify-between rounded-md border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3 py-2 text-xs"
                >
                  <div>
                    <span className="font-medium text-[var(--text-primary)]">{item.name}</span>{" "}
                    <span className="font-mono text-[var(--text-secondary)]">({item.mac})</span>{" "}
                    <span className="text-[var(--text-muted)]">{item.rssi} dBm</span>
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
              className="viz-pill rounded-md px-2.5 py-1.5 text-xs text-[var(--text-primary)]"
            />
            <input
              type="text"
              placeholder="Scale Name"
              value={manualName}
              onChange={(e) => setManualName(e.target.value)}
              className="viz-pill rounded-md px-2.5 py-1.5 text-xs text-[var(--text-primary)]"
            />
            <button
              type="button"
              disabled={!manualMac.trim() || pairMut.isPending}
              onClick={() => void handlePair(manualMac.trim())}
              className="rounded-md bg-sky-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-sky-500 disabled:opacity-50"
            >
              {pairMut.isPending ? "Pairing..." : "2. Pair"}
            </button>
          </div>
        </div>
      )}

      {isLoading ? (
        <p className="mt-4 text-xs text-[var(--text-secondary)]">Loading paired smart scales...</p>
      ) : scales.length === 0 ? (
        <p className="mt-4 text-xs text-[var(--text-secondary)]">
          No smart scales paired yet. Click{" "}
          <strong className="text-[var(--text-primary)]">+ Add Smart Scale</strong> above to pair an
          Omron KRD-703T / HBF-702T.
        </p>
      ) : (
        <div className="mt-4 space-y-4">
          {scales.map((scale) => (
            <ScaleRow
              key={scale.device_mac}
              scale={scale}
              users={users}
              syncing={syncMut.isPending}
              onSync={() => {
                setStatusMsg(null);
                syncMut.mutate(scale.device_mac, {
                  onSuccess: (res) =>
                    setStatusMsg(
                      `Synced ${scale.name}: ${res.stats.inserted ?? 0} inserted, ${res.stats.skipped_duplicate ?? 0} duplicate.`,
                    ),
                  onError: (err) => {
                    const msg = err.message;
                    setStatusMsg(
                      msg.toLowerCase().includes("was not found")
                        ? "Smart scale could not be found nearby. Step on the scale to wake it and ensure it is within Bluetooth range of the home server."
                        : msg,
                    );
                  },
                });
              }}
              onRepair={() => void handlePair(scale.device_mac, scale.name)}
              onUpdateSettings={(body) =>
                settingsMut.mutate(
                  { mac: scale.device_mac, ...body },
                  { onSuccess: () => setStatusMsg(`Updated sync policy for ${scale.name}.`) },
                )
              }
              onUpdateSlots={(slots) =>
                slotsMut.mutate(
                  { mac: scale.device_mac, slots },
                  { onSuccess: () => setStatusMsg(`Updated slot mappings for ${scale.name}.`) },
                )
              }
            />
          ))}
        </div>
      )}
    </section>
  );
}

function ScaleRow({
  scale,
  users,
  syncing,
  onSync,
  onRepair,
  onUpdateSettings,
  onUpdateSlots,
}: {
  scale: ScaleDeviceItem;
  users: { user_id: number; display_name: string; slug: string }[];
  syncing: boolean;
  onSync: () => void;
  onRepair: () => void;
  onUpdateSettings: (body: {
    sync_interval_minutes?: number;
    post_data_cooldown_minutes?: number;
    max_daily_attempts?: number;
  }) => void;
  onUpdateSlots: (
    slots: { slot_index: number; user_id: number | null; ignore_before_date?: string | null }[],
  ) => void;
}) {
  const [intervalMin, setIntervalMin] = useState(scale.settings.sync_interval_minutes);
  const [cooldownMin, setCooldownMin] = useState(scale.settings.post_data_cooldown_minutes);
  const [maxAttempts, setMaxAttempts] = useState(scale.settings.max_daily_attempts);

  const nowSec = Math.floor(Date.now() / 1000);
  const cooldownUntil = scale.cooldown_until_utc ?? scale.settings.cooldown_until_utc;
  const isCooldown = Boolean(cooldownUntil && cooldownUntil > nowSec);
  const lastSync = scale.last_sync_utc ?? scale.settings.last_attempt_utc ?? scale.last_seen_utc;
  const attemptsToday = scale.attempts_today ?? scale.settings.attempts_today_count;

  return (
    <div className="space-y-3 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-elevated)] p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2.5">
          <span className="text-sm font-semibold text-[var(--text-primary)]">{scale.name}</span>
          <span className="font-mono text-xs text-[var(--text-secondary)]">{scale.device_mac}</span>
          <span className="rounded-full bg-emerald-500/15 border border-emerald-500/30 px-2 py-0.5 text-xs text-emerald-400">
            Battery: {scale.battery_pct != null ? `${scale.battery_pct}%` : "--"}
          </span>
          <span
            className={`rounded-full border px-2 py-0.5 text-[11px] font-medium ${
              isCooldown
                ? "bg-amber-500/15 border-amber-500/30 text-amber-400"
                : "bg-emerald-500/15 border-emerald-500/30 text-emerald-400"
            }`}
          >
            {isCooldown ? `Cooldown until ${formatUtcTimestamp(cooldownUntil)}` : "Ready"}
          </span>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={syncing}
            onClick={onSync}
            className="rounded-md bg-sky-600 px-3 py-1 text-xs font-medium text-white hover:bg-sky-500 disabled:opacity-50"
          >
            {syncing ? "Syncing..." : "Sync Scale Now"}
          </button>
          <button
            type="button"
            onClick={onRepair}
            className="viz-pill rounded-md px-2.5 py-1 text-xs text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
          >
            Re-pair
          </button>
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-4 text-xs text-[var(--text-secondary)] tabular-nums">
        <span>Last synced: {formatUtcTimestamp(lastSync)}</span>
        <span>
          Today: {attemptsToday} / {scale.settings.max_daily_attempts} attempts
        </span>
      </div>

      <div className="grid grid-cols-1 gap-3 sm:grid-cols-4">
        <label className="text-xs text-[var(--text-secondary)]">
          Check Interval (min)
          <input
            type="number"
            min={1}
            max={1440}
            value={intervalMin}
            onChange={(e) => setIntervalMin(Number(e.target.value))}
            className="mt-1 w-full rounded border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-2 py-1 text-xs text-[var(--text-primary)]"
          />
        </label>
        <label className="text-xs text-[var(--text-secondary)]">
          Post-Data Cooldown (min)
          <input
            type="number"
            min={0}
            max={1440}
            value={cooldownMin}
            onChange={(e) => setCooldownMin(Number(e.target.value))}
            className="mt-1 w-full rounded border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-2 py-1 text-xs text-[var(--text-primary)]"
          />
        </label>
        <label className="text-xs text-[var(--text-secondary)]">
          Max Daily Attempts
          <input
            type="number"
            min={1}
            max={100}
            value={maxAttempts}
            onChange={(e) => setMaxAttempts(Number(e.target.value))}
            className="mt-1 w-full rounded border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-2 py-1 text-xs text-[var(--text-primary)]"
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
            className="w-full rounded-md bg-[var(--bg-surface)] border border-[var(--border-subtle)] px-3 py-1.5 text-xs font-medium text-[var(--text-primary)] hover:border-[var(--border-focus)]"
          >
            Save Policy
          </button>
        </div>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full text-left text-xs">
          <thead>
            <tr className="border-b border-[var(--border-subtle)] text-[var(--text-secondary)]">
              <th className="py-1.5 pr-3">Slot</th>
              <th className="py-1.5 pr-3">Assigned Profile</th>
              <th className="py-1.5 pr-3">Ignore Records Before</th>
              <th className="py-1.5">Profile Sync Status</th>
            </tr>
          </thead>
          <tbody>
            {scale.slots.map((slot) => (
              <tr
                key={slot.slot_index}
                className="border-b border-[var(--border-subtle)] last:border-b-0"
              >
                <td className="py-1.5 pr-3 font-medium text-[var(--text-primary)]">
                  Slot {slot.slot_index}
                </td>
                <td className="py-1.5 pr-3">
                  <select
                    value={slot.user_id ?? ""}
                    onChange={(e) => {
                      const val = e.target.value ? Number(e.target.value) : null;
                      onUpdateSlots([
                        {
                          slot_index: slot.slot_index,
                          user_id: val,
                          ignore_before_date: utcToDateInput(slot.ignore_before_utc) || null,
                        },
                      ]);
                    }}
                    className="rounded border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-2 py-1 text-xs text-[var(--text-primary)]"
                  >
                    <option value="">Unmapped</option>
                    {users.map((u) => (
                      <option key={u.user_id} value={u.user_id}>
                        {u.display_name} ({u.slug})
                      </option>
                    ))}
                  </select>
                </td>
                <td className="py-1.5 pr-3">
                  <input
                    type="date"
                    value={utcToDateInput(slot.ignore_before_utc)}
                    onChange={(e) => {
                      onUpdateSlots([
                        {
                          slot_index: slot.slot_index,
                          user_id: slot.user_id,
                          ignore_before_date: e.target.value || null,
                        },
                      ]);
                    }}
                    className="rounded border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-2 py-1 text-xs text-[var(--text-primary)] tabular-nums"
                  />
                </td>
                <td className="py-1.5">
                  <span
                    className={`rounded-full border px-2 py-0.5 text-[11px] ${
                      slot.profile_sync_status === "synced"
                        ? "bg-emerald-500/15 border-emerald-500/30 text-emerald-400"
                        : slot.profile_sync_status === "pending_scale_push"
                          ? "bg-amber-500/15 border-amber-500/30 text-amber-400"
                          : "viz-pill text-[var(--text-muted)]"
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
