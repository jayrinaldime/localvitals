import { AlarmClock, CheckCircle2, Clock, Plus, Trash2 } from "lucide-react";
import { useState } from "react";
import { useDeleteDeviceAlarm, useDeviceAlarms, useUpsertDeviceAlarm } from "../../api/client";
import type { DeviceAlarmItem } from "../../api/types";

const DAY_BITS = [
  { bit: 1 << 0, label: "Mo" },
  { bit: 1 << 1, label: "Tu" },
  { bit: 1 << 2, label: "We" },
  { bit: 1 << 3, label: "Th" },
  { bit: 1 << 4, label: "Fr" },
  { bit: 1 << 5, label: "Sa" },
  { bit: 1 << 6, label: "Su" },
];

function formatRepeat(mask: number): string {
  if (mask === 0) return "Once";
  if (mask === 127) return "Every day";
  if (mask === 31) return "Weekdays";
  if (mask === 96) return "Weekends";
  return DAY_BITS.filter((d) => (mask & d.bit) !== 0)
    .map((d) => d.label)
    .join(", ");
}

function AlarmStatusPill({ alarm }: { alarm: DeviceAlarmItem }) {
  if (alarm.status === "synced") {
    return (
      <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-semibold bg-emerald-500/15 text-emerald-400 border border-emerald-500/25">
        <CheckCircle2 className="w-2.5 h-2.5" />
        Synced
      </span>
    );
  }
  return (
    <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-semibold bg-amber-500/15 text-amber-300 border border-amber-500/25">
      <Clock className="w-2.5 h-2.5" />
      Pending
    </span>
  );
}

export function DeviceAlarmsCard({ deviceMac }: { deviceMac: string }) {
  const { data: alarms = [], isLoading } = useDeviceAlarms(deviceMac);
  const upsertAlarm = useUpsertDeviceAlarm(deviceMac);
  const deleteAlarm = useDeleteDeviceAlarm(deviceMac);

  const [timeStr, setTimeStr] = useState("07:00");
  const [title, setTitle] = useState("");
  const [repeatMask, setRepeatMask] = useState(31);
  const [snooze, setSnooze] = useState(true);

  const handleAdd = () => {
    const parts = timeStr.split(":");
    const hh = Number(parts[0]);
    const mm = Number(parts[1]);
    if (parts.length < 2 || Number.isNaN(hh) || Number.isNaN(mm)) return;
    upsertAlarm.mutate(
      {
        hour: Math.max(0, Math.min(23, hh)),
        minute: Math.max(0, Math.min(59, mm)),
        repeat_mask: repeatMask,
        enabled: true,
        snooze,
        title: title.trim(),
      },
      {
        onSuccess: () => setTitle(""),
      },
    );
  };

  const toggleDay = (bit: number) => {
    setRepeatMask((prev) => (prev & bit ? prev & ~bit : prev | bit));
  };

  const toggleEnabled = (alarm: DeviceAlarmItem) => {
    upsertAlarm.mutate({
      alarm_slot: alarm.alarm_slot,
      hour: alarm.hour,
      minute: alarm.minute,
      repeat_mask: alarm.repeat_mask,
      enabled: !alarm.enabled,
      snooze: alarm.snooze,
      title: alarm.title,
    });
  };

  return (
    <div className="viz-card p-5 space-y-4">
      <div className="flex items-start justify-between flex-wrap gap-2">
        <div className="space-y-0.5">
          <div className="flex items-center gap-2">
            <AlarmClock className="w-4 h-4 text-sky-400" />
            <h2 className="text-sm font-semibold">Vibration Alarms</h2>
          </div>
          <p className="text-xs text-slate-400">
            On-strap silent vibration alarms (Mod 15). Additions, toggles, and deletions reconcile
            automatically on the next BLE sync.
          </p>
        </div>
      </div>

      {/* Add Alarm Form */}
      <div className="viz-pill rounded-xl p-3.5 space-y-3">
        <div className="grid grid-cols-1 md:grid-cols-12 gap-2.5 items-end">
          <label className="text-[11px] text-slate-400 md:col-span-3">
            Time
            <input
              type="time"
              value={timeStr}
              onChange={(e) => setTimeStr(e.target.value)}
              className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill tabular-nums"
            />
          </label>
          <label className="text-[11px] text-slate-400 md:col-span-5">
            Label (optional)
            <input
              type="text"
              maxLength={64}
              placeholder="Wake up"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
            />
          </label>
          <label className="flex items-center gap-2 text-xs text-slate-300 md:col-span-2 pb-1.5 cursor-pointer">
            <input
              type="checkbox"
              checked={snooze}
              onChange={(e) => setSnooze(e.target.checked)}
              className="rounded border-white/20"
            />
            Snooze
          </label>
          <div className="md:col-span-2">
            <button
              type="button"
              disabled={upsertAlarm.isPending || alarms.length >= 10}
              onClick={handleAdd}
              className="w-full flex items-center justify-center gap-1 px-3 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/30 cursor-pointer disabled:opacity-50"
            >
              <Plus className="w-3.5 h-3.5" />
              Add Alarm
            </button>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-1.5">
          <span className="text-[11px] text-slate-400 mr-1">Repeat:</span>
          {DAY_BITS.map((d) => {
            const active = (repeatMask & d.bit) !== 0;
            return (
              <button
                key={d.label}
                type="button"
                onClick={() => toggleDay(d.bit)}
                className={`px-2 py-0.5 rounded text-[11px] font-medium cursor-pointer transition-colors ${
                  active
                    ? "bg-sky-500/25 text-sky-300 border border-sky-500/40"
                    : "bg-white/5 text-slate-400 border border-transparent hover:text-slate-200"
                }`}
              >
                {d.label}
              </button>
            );
          })}
          <span className="text-[11px] text-slate-400 ml-2">{formatRepeat(repeatMask)}</span>
        </div>
      </div>

      {upsertAlarm.isError && (
        <div className="rounded-lg p-2.5 text-xs bg-rose-500/10 border border-rose-500/25 text-rose-300">
          {(upsertAlarm.error as Error).message}
        </div>
      )}

      {isLoading ? (
        <p className="text-xs text-slate-400">Loading alarms…</p>
      ) : alarms.length === 0 ? (
        <p className="text-xs text-slate-400">No vibration alarms configured yet.</p>
      ) : (
        <div className="divide-y divide-white/5">
          {alarms.map((alarm) => (
            <div
              key={alarm.alarm_slot}
              className="py-2.5 flex items-center justify-between gap-3 flex-wrap"
            >
              <div className="flex items-center gap-3">
                <button
                  type="button"
                  role="switch"
                  aria-checked={alarm.enabled}
                  aria-label={`Toggle alarm ${String(alarm.hour).padStart(2, "0")}:${String(alarm.minute).padStart(2, "0")}`}
                  onClick={() => toggleEnabled(alarm)}
                  className={`relative inline-flex h-5 w-9 shrink-0 items-center rounded-full transition-colors cursor-pointer ${
                    alarm.enabled ? "bg-sky-500" : "bg-slate-600/80"
                  }`}
                >
                  <span
                    className={`inline-block h-3.5 w-3.5 transform rounded-full bg-white shadow transition-transform ${
                      alarm.enabled ? "translate-x-4.5" : "translate-x-0.5"
                    }`}
                  />
                </button>
                <div>
                  <div className="flex items-center gap-2">
                    <span className="text-sm font-semibold tabular-nums">
                      {String(alarm.hour).padStart(2, "0")}:{String(alarm.minute).padStart(2, "0")}
                    </span>
                    {alarm.title && <span className="text-xs text-slate-300">{alarm.title}</span>}
                    <AlarmStatusPill alarm={alarm} />
                  </div>
                  <p className="text-[11px] text-slate-400">
                    Slot #{alarm.alarm_slot} · {formatRepeat(alarm.repeat_mask)}
                    {alarm.snooze ? " · Snooze on" : ""}
                  </p>
                </div>
              </div>
              <button
                type="button"
                disabled={deleteAlarm.isPending}
                onClick={() => deleteAlarm.mutate(alarm.alarm_slot)}
                className="p-1.5 rounded-md viz-pill text-slate-400 hover:text-rose-300 hover:border-rose-500/40 cursor-pointer"
                aria-label={`Delete alarm slot ${alarm.alarm_slot}`}
              >
                <Trash2 className="w-3.5 h-3.5" />
              </button>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
