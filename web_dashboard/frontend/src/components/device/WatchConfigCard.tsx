import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  Clock,
  HeartPulse,
  RotateCcw,
  Save,
  Sliders,
  Sparkles,
  Wind,
} from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import { useClearWatchConfig, useUpdateWatchConfig, useWatchConfig } from "../../api/client";
import type {
  ConfigSchemaField,
  ConfigSyncState,
  DynamicConfigFieldEntry,
  HrIntervalOption,
  WatchConfigResponse,
} from "../../api/types";
import { formatRelativeTime } from "../../utils/format";

const HR_INTERVALS: HrIntervalOption[] = [5, 10, 15, 20, 30, 60];

interface DraftConfig {
  hrEnabled: boolean;
  hrInterval: HrIntervalOption;
  hrWarnEnabled: boolean;
  hrLow: number;
  hrHigh: number;
  spo2Enabled: boolean;
  stressEnabled: boolean;
  hrvEnabled: boolean;
}

function buildDraftFromResponse(cfg: WatchConfigResponse | undefined): DraftConfig {
  const hr = cfg?.hr_continuous.desired ?? cfg?.hr_continuous.actual;
  const spo2 = cfg?.spo2_timed.desired ?? cfg?.spo2_timed.actual;
  const stress = cfg?.stress_continuous.desired ?? cfg?.stress_continuous.actual;
  const hrv = cfg?.hrv_continuous.desired ?? cfg?.hrv_continuous.actual;

  return {
    hrEnabled: hr?.enabled ?? true,
    hrInterval: hr?.interval_min ?? 5,
    hrWarnEnabled: (hr?.warning_switch ?? 0) === 1,
    hrLow: hr?.low_hr_threshold ?? 0,
    hrHigh: hr?.high_hr_threshold ?? 0,
    spo2Enabled: spo2?.enabled ?? true,
    stressEnabled: stress?.enabled ?? true,
    hrvEnabled: hrv?.enabled ?? true,
  };
}

function StatusBadge({ status, compact = false }: { status: ConfigSyncState; compact?: boolean }) {
  if (status === "synced") {
    return (
      <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold bg-emerald-500/15 text-emerald-400 border border-emerald-500/25">
        <CheckCircle2 className="w-3 h-3" />
        Synced
      </span>
    );
  }
  if (status === "pending") {
    return (
      <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold bg-amber-500/15 text-amber-300 border border-amber-500/25">
        <Clock className="w-3 h-3" />
        {compact ? "Pending" : "Pending — will apply on next sync"}
      </span>
    );
  }
  if (status === "drift") {
    return (
      <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold bg-rose-500/15 text-rose-300 border border-rose-500/25">
        <AlertTriangle className="w-3 h-3" />
        {compact ? "Drift" : "Drift detected — will repair on next sync"}
      </span>
    );
  }
  return (
    <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-slate-500/15 text-slate-400 border border-white/10">
      {compact ? "Watch actual" : "Not managed yet"}
    </span>
  );
}

function ToggleSwitch({
  checked,
  onChange,
  label,
  disabled = false,
}: {
  checked: boolean;
  onChange: (next: boolean) => void;
  label: string;
  disabled?: boolean;
}) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={() => onChange(!checked)}
      className={`relative inline-flex h-5 w-9 shrink-0 items-center rounded-full transition-colors cursor-pointer disabled:opacity-50 ${
        checked ? "bg-sky-500" : "bg-slate-600/80"
      }`}
    >
      <span
        className={`inline-block h-3.5 w-3.5 transform rounded-full bg-white shadow transition-transform ${
          checked ? "translate-x-4.5" : "translate-x-0.5"
        }`}
      />
    </button>
  );
}

export function isDynamicSchemaDriver(config: WatchConfigResponse | undefined): boolean {
  return Boolean(
    config?.driver_id &&
      config.driver_id !== "qcwireless_hk13" &&
      config.config_schema?.fields &&
      config.config_schema.fields.length > 0,
  );
}

function buildDynamicDraft(
  config: WatchConfigResponse | undefined,
): Record<string, boolean | number | string> {
  const out: Record<string, boolean | number | string> = {};
  const schemaFields = config?.config_schema?.fields ?? [];
  const entries = config?.fields ?? {};
  for (const field of schemaFields) {
    const entry = entries[field.key];
    const current = entry?.desired ?? entry?.actual;
    if (current !== null && current !== undefined) {
      out[field.key] = current;
    } else if (field.type === "bool") {
      out[field.key] = false;
    } else if (field.type === "enum" && field.options && field.options.length > 0) {
      out[field.key] = field.options[0] ?? 0;
    }
  }
  return out;
}

function DynamicSchemaConfigCard({
  config,
  deviceMac,
}: {
  config: WatchConfigResponse;
  deviceMac?: string | null;
}) {
  const updateConfig = useUpdateWatchConfig(deviceMac);
  const clearConfig = useClearWatchConfig(deviceMac);

  const schemaFields: ConfigSchemaField[] = config.config_schema?.fields ?? [];
  const entries: Record<string, DynamicConfigFieldEntry> = config.fields ?? {};

  const baseline = useMemo(() => buildDynamicDraft(config), [config]);
  const [draft, setDraft] = useState<Record<string, boolean | number | string>>(baseline);
  const [savedBanner, setSavedBanner] = useState<string | null>(null);
  const hasHydratedRef = useRef(false);
  const isDirtyRef = useRef(false);

  const isDirty = useMemo(
    () => JSON.stringify(draft) !== JSON.stringify(baseline),
    [draft, baseline],
  );
  isDirtyRef.current = isDirty;

  useEffect(() => {
    if (hasHydratedRef.current && isDirtyRef.current) return;
    hasHydratedRef.current = true;
    setDraft(baseline);
  }, [baseline]);

  const hasDevice = Boolean(config.device_mac);
  const hasAnyDesired = Object.values(entries).some(
    (e) => e.desired !== null && e.desired !== undefined,
  );

  const handleSave = () => {
    if (!hasDevice) return;
    setSavedBanner(null);
    updateConfig.mutate(
      { fields: draft },
      {
        onSuccess: (res) => {
          hasHydratedRef.current = false;
          setDraft(buildDynamicDraft(res));
          setSavedBanner(
            res.overall_status === "synced"
              ? "Desired settings saved — already matched on strap."
              : "Desired settings saved — will be applied automatically on the next BLE sync.",
          );
        },
      },
    );
  };

  return (
    <div className="viz-card p-5 space-y-4">
      <div className="flex items-start justify-between flex-wrap gap-3">
        <div className="space-y-0.5">
          <div className="flex items-center gap-2">
            <Sliders className="w-4 h-4 text-sky-400" />
            <h2 className="text-sm font-semibold">Watch Sensor Settings</h2>
            <span className="font-mono text-[10px] px-1.5 py-0.5 rounded bg-sky-500/15 text-sky-300 border border-sky-500/25">
              {config.driver_id}
            </span>
            <StatusBadge status={config.overall_status} />
          </div>
          <p className="text-xs text-slate-400">
            Schema-driven onboard recording &amp; alerts.{" "}
            <span className="text-slate-300">sync_server</span> automatically pushes pending changes
            and repairs drift on every BLE sync.
          </p>
        </div>

        <div className="flex items-center gap-2">
          {hasAnyDesired && (
            <button
              type="button"
              disabled={clearConfig.isPending || updateConfig.isPending}
              onClick={() => {
                setSavedBanner(null);
                clearConfig.mutate(undefined, {
                  onSuccess: () => {
                    hasHydratedRef.current = false;
                  },
                });
              }}
              className="px-2.5 py-1.5 rounded-lg text-xs text-slate-400 hover:text-slate-200 viz-pill cursor-pointer disabled:opacity-50"
            >
              Clear Overrides
            </button>
          )}
          {isDirty && (
            <button
              type="button"
              onClick={() => {
                setDraft(baseline);
                setSavedBanner(null);
              }}
              className="flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-xs text-slate-300 hover:text-white viz-pill cursor-pointer"
            >
              <RotateCcw className="w-3.5 h-3.5" />
              Revert
            </button>
          )}
          <button
            type="button"
            disabled={!hasDevice || updateConfig.isPending || (!isDirty && hasAnyDesired)}
            onClick={handleSave}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/30 cursor-pointer disabled:opacity-50"
          >
            <Save className="w-3.5 h-3.5" />
            {updateConfig.isPending ? "Saving…" : "Save Desired Settings"}
          </button>
        </div>
      </div>

      {updateConfig.isError && (
        <div className="rounded-lg p-3 text-xs bg-rose-500/10 border border-rose-500/25 text-rose-300">
          {(updateConfig.error as Error).message}
        </div>
      )}

      {savedBanner && (
        <div className="rounded-lg p-3 text-xs bg-sky-500/10 border border-sky-500/25 text-sky-300">
          {savedBanner}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-3">
        {schemaFields.map((field) => {
          const entry = entries[field.key];
          const val = draft[field.key];
          const status = entry?.status ?? "unconfigured";
          const actualVal = entry?.actual;

          return (
            <div
              key={field.key}
              className={`viz-pill rounded-xl p-4 space-y-2.5 ${
                field.type === "enum" ? "lg:col-span-2" : ""
              }`}
            >
              <div className="flex items-center justify-between gap-3">
                <div>
                  <div className="flex items-center gap-2">
                    <span className="text-xs font-semibold">{field.label}</span>
                    {field.field_id !== undefined && (
                      <span className="font-mono text-[10px] text-slate-400">
                        FID {field.field_id}
                      </span>
                    )}
                  </div>
                </div>
                {field.type === "bool" && (
                  <ToggleSwitch
                    checked={Boolean(val)}
                    onChange={(next) => setDraft((d) => ({ ...d, [field.key]: next }))}
                    label={field.label}
                    disabled={!hasDevice}
                  />
                )}
              </div>

              {field.type === "enum" && field.options && (
                <div className="flex flex-wrap gap-1.5 pt-1">
                  {field.options.map((opt) => {
                    const selected = val === opt;
                    const lbl = field.option_labels?.[String(opt)] ?? `${opt}${field.unit ?? ""}`;
                    return (
                      <button
                        key={String(opt)}
                        type="button"
                        disabled={!hasDevice}
                        onClick={() => setDraft((d) => ({ ...d, [field.key]: opt }))}
                        className={`px-2.5 py-1 rounded-md text-xs font-medium tabular-nums transition-colors cursor-pointer disabled:opacity-45 ${
                          selected
                            ? "bg-sky-500/25 text-sky-300 border border-sky-500/40"
                            : "bg-white/5 text-slate-400 hover:text-slate-200 border border-transparent"
                        }`}
                      >
                        {lbl}
                      </button>
                    );
                  })}
                </div>
              )}

              <div className="flex items-center justify-between text-[11px] text-slate-400 pt-1 border-t border-white/5">
                <span>
                  Actual:{" "}
                  <span className="font-mono text-slate-300">
                    {actualVal === null || actualVal === undefined
                      ? "—"
                      : field.type === "bool"
                        ? actualVal
                          ? "ON"
                          : "OFF"
                        : (field.option_labels?.[String(actualVal)] ?? String(actualVal))}
                  </span>
                </span>
                <StatusBadge status={status} compact />
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}

export function WatchConfigCard({ deviceMac }: { deviceMac?: string | null }) {
  const { data: config, isLoading } = useWatchConfig(deviceMac);
  if (isLoading) {
    return (
      <div className="viz-card p-5 text-xs text-slate-400">Loading watch sensor settings…</div>
    );
  }
  if (isDynamicSchemaDriver(config) && config) {
    return <DynamicSchemaConfigCard config={config} deviceMac={deviceMac} />;
  }
  return <Hk13WatchConfigCard config={config} deviceMac={deviceMac} />;
}

function Hk13WatchConfigCard({
  config,
  deviceMac,
}: {
  config: WatchConfigResponse | undefined;
  deviceMac?: string | null;
}) {
  const updateConfig = useUpdateWatchConfig(deviceMac);
  const clearConfig = useClearWatchConfig(deviceMac);

  const baselineDraft = useMemo(() => buildDraftFromResponse(config), [config]);
  const [draft, setDraft] = useState<DraftConfig>(baselineDraft);
  const [savedBanner, setSavedBanner] = useState<string | null>(null);
  const hasHydratedRef = useRef(false);
  const isDirtyRef = useRef(false);

  const isDirty = useMemo(
    () => JSON.stringify(draft) !== JSON.stringify(baselineDraft),
    [draft, baselineDraft],
  );
  isDirtyRef.current = isDirty;

  // Hydrate form on initial load or when clean; never overwrite unsaved edits during auto-refresh
  useEffect(() => {
    if (!config) return;
    if (hasHydratedRef.current && isDirtyRef.current) {
      return;
    }
    hasHydratedRef.current = true;
    setDraft(baselineDraft);
  }, [baselineDraft, config]);

  const thresholdError =
    draft.hrWarnEnabled && draft.hrLow > 0 && draft.hrHigh > 0 && draft.hrLow >= draft.hrHigh
      ? "Low HR warning threshold must be less than High HR threshold."
      : null;

  const hasDevice = Boolean(config?.device_mac);
  const hasAnyDesired =
    config?.hr_continuous.desired !== null ||
    config?.spo2_timed.desired !== null ||
    config?.stress_continuous.desired !== null ||
    config?.hrv_continuous.desired !== null;

  const handleSave = () => {
    if (!hasDevice || thresholdError) return;
    setSavedBanner(null);
    updateConfig.mutate(
      {
        hr_continuous: {
          enabled: draft.hrEnabled,
          interval_min: draft.hrInterval,
          low_hr_threshold: draft.hrWarnEnabled ? draft.hrLow : 0,
          high_hr_threshold: draft.hrWarnEnabled ? draft.hrHigh : 0,
          warning_switch: draft.hrWarnEnabled ? 1 : 2,
        },
        spo2_timed: { enabled: draft.spo2Enabled },
        stress_continuous: { enabled: draft.stressEnabled },
        hrv_continuous: { enabled: draft.hrvEnabled },
      },
      {
        onSuccess: (res) => {
          hasHydratedRef.current = false;
          setDraft(buildDraftFromResponse(res));
          setSavedBanner(
            res.overall_status === "synced"
              ? "Desired settings saved — already matched on watch."
              : "Desired settings saved — will be applied automatically on the next BLE sync.",
          );
        },
      },
    );
  };

  const hrActual = config?.hr_continuous.actual;
  const spo2Actual = config?.spo2_timed.actual;
  const stressActual = config?.stress_continuous.actual;
  const hrvActual = config?.hrv_continuous.actual;

  return (
    <div className="viz-card p-5 space-y-4">
      <div className="flex items-start justify-between flex-wrap gap-3">
        <div className="space-y-0.5">
          <div className="flex items-center gap-2">
            <Sliders className="w-4 h-4 text-sky-400" />
            <h2 className="text-sm font-semibold">Watch Sensor Settings</h2>
            {config && <StatusBadge status={config.overall_status} />}
          </div>
          <p className="text-xs text-slate-400">
            Configure desired onboard background recording (`0x16`, `0x2C`, `0x36`, `0x38`).{" "}
            <span className="text-slate-300">sync_server</span> automatically pushes pending changes
            and repairs drift on every BLE sync.
          </p>
        </div>

        <div className="flex items-center gap-2">
          {hasAnyDesired && (
            <button
              type="button"
              disabled={clearConfig.isPending || updateConfig.isPending}
              onClick={() => {
                setSavedBanner(null);
                clearConfig.mutate(undefined, {
                  onSuccess: () => {
                    hasHydratedRef.current = false;
                  },
                });
              }}
              className="px-2.5 py-1.5 rounded-lg text-xs text-slate-400 hover:text-slate-200 viz-pill cursor-pointer disabled:opacity-50"
              title="Stop enforcing desired overrides"
            >
              Clear Overrides
            </button>
          )}
          {isDirty && (
            <button
              type="button"
              onClick={() => {
                setDraft(baselineDraft);
                setSavedBanner(null);
              }}
              className="flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-xs text-slate-300 hover:text-white viz-pill cursor-pointer"
            >
              <RotateCcw className="w-3.5 h-3.5" />
              Revert
            </button>
          )}
          <button
            type="button"
            disabled={
              !hasDevice ||
              Boolean(thresholdError) ||
              updateConfig.isPending ||
              (!isDirty && hasAnyDesired)
            }
            onClick={handleSave}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/30 cursor-pointer disabled:opacity-50"
          >
            <Save className="w-3.5 h-3.5" />
            {updateConfig.isPending ? "Saving…" : "Save Desired Settings"}
          </button>
        </div>
      </div>

      {!hasDevice && (
        <div className="viz-pill rounded-lg p-3 text-xs text-amber-300">
          No watch registered in the database yet. Run a sync first so settings can be bound to your
          device.
        </div>
      )}

      {thresholdError && (
        <div className="rounded-lg p-3 text-xs bg-rose-500/10 border border-rose-500/25 text-rose-300">
          {thresholdError}
        </div>
      )}

      {updateConfig.isError && (
        <div className="rounded-lg p-3 text-xs bg-rose-500/10 border border-rose-500/25 text-rose-300">
          {(updateConfig.error as Error).message}
        </div>
      )}

      {savedBanner && (
        <div className="rounded-lg p-3 text-xs bg-sky-500/10 border border-sky-500/25 text-sky-300">
          {savedBanner}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-3">
        {/* Continuous Heart Rate (0x16) */}
        <div className="viz-pill rounded-xl p-4 space-y-3 lg:col-span-2">
          <div className="flex items-center justify-between gap-3">
            <div className="flex items-center gap-2">
              <HeartPulse className="w-4 h-4 text-rose-400" />
              <div>
                <div className="flex items-center gap-2">
                  <span className="text-xs font-semibold">Continuous Heart Rate</span>
                  <span className="font-mono text-[10px] text-slate-400">0x16</span>
                  {config && <StatusBadge status={config.hr_continuous.status} compact />}
                </div>
                <p className="text-[11px] text-slate-400">
                  Background PPG sampling interval and optional high/low HR alerts
                </p>
              </div>
            </div>
            <ToggleSwitch
              checked={draft.hrEnabled}
              onChange={(v) => setDraft((d) => ({ ...d, hrEnabled: v }))}
              label="Enable continuous heart rate monitoring"
              disabled={!hasDevice}
            />
          </div>

          <div className="grid grid-cols-1 md:grid-cols-2 gap-3 pt-1">
            <div className="space-y-1.5">
              <span className="text-[11px] text-slate-400 block">Sampling Interval</span>
              <div className="flex flex-wrap gap-1.5">
                {HR_INTERVALS.map((interval) => {
                  const selected = draft.hrInterval === interval;
                  return (
                    <button
                      key={interval}
                      type="button"
                      disabled={!hasDevice || !draft.hrEnabled}
                      onClick={() => setDraft((d) => ({ ...d, hrInterval: interval }))}
                      className={`px-2.5 py-1 rounded-md text-xs font-medium tabular-nums transition-colors cursor-pointer disabled:opacity-45 ${
                        selected
                          ? "bg-sky-500/25 text-sky-300 border border-sky-500/40"
                          : "bg-white/5 text-slate-400 hover:text-slate-200 border border-transparent"
                      }`}
                    >
                      {interval}m
                    </button>
                  );
                })}
              </div>
            </div>

            <div className="space-y-2">
              <div className="flex items-center justify-between">
                <span className="text-[11px] text-slate-400">HR Warning Thresholds (Optional)</span>
                <ToggleSwitch
                  checked={draft.hrWarnEnabled}
                  onChange={(v) =>
                    setDraft((d) => ({
                      ...d,
                      hrWarnEnabled: v,
                      hrLow: v && d.hrLow === 0 ? 45 : d.hrLow,
                      hrHigh: v && d.hrHigh === 0 ? 150 : d.hrHigh,
                    }))
                  }
                  label="Enable HR warning alerts"
                  disabled={!hasDevice || !draft.hrEnabled}
                />
              </div>

              {draft.hrWarnEnabled && (
                <div className="grid grid-cols-2 gap-2">
                  <label className="text-[11px] text-slate-400">
                    Low HR (bpm)
                    <input
                      type="number"
                      min={0}
                      max={220}
                      value={draft.hrLow}
                      disabled={!hasDevice || !draft.hrEnabled}
                      onChange={(e) =>
                        setDraft((d) => ({
                          ...d,
                          hrLow: Math.max(0, Math.min(220, Number(e.target.value) || 0)),
                        }))
                      }
                      className="mt-1 w-full rounded-lg px-2.5 py-1 text-xs viz-pill tabular-nums"
                    />
                  </label>
                  <label className="text-[11px] text-slate-400">
                    High HR (bpm)
                    <input
                      type="number"
                      min={0}
                      max={240}
                      value={draft.hrHigh}
                      disabled={!hasDevice || !draft.hrEnabled}
                      onChange={(e) =>
                        setDraft((d) => ({
                          ...d,
                          hrHigh: Math.max(0, Math.min(240, Number(e.target.value) || 0)),
                        }))
                      }
                      className="mt-1 w-full rounded-lg px-2.5 py-1 text-xs viz-pill tabular-nums"
                    />
                  </label>
                </div>
              )}
            </div>
          </div>

          <div className="flex items-center justify-between text-[11px] text-slate-400 pt-1 border-t border-white/5">
            <span>
              Watch actual:{" "}
              {hrActual ? (
                <span className="font-mono text-slate-300">
                  {hrActual.enabled ? `ON (${hrActual.interval_min}m)` : "OFF"}
                  {hrActual.warning_switch === 1
                    ? ` · warn ${hrActual.low_hr_threshold}/${hrActual.high_hr_threshold} bpm`
                    : ""}
                </span>
              ) : (
                "Not synced yet"
              )}
            </span>
            {config?.hr_continuous.actual_updated_utc && (
              <span>Read {formatRelativeTime(config.hr_continuous.actual_updated_utc)}</span>
            )}
          </div>
        </div>

        {/* Timed SpO2 (0x2C) */}
        <div className="viz-pill rounded-xl p-4 space-y-2.5">
          <div className="flex items-center justify-between gap-3">
            <div className="flex items-center gap-2">
              <Wind className="w-4 h-4 text-cyan-400" />
              <div>
                <div className="flex items-center gap-2">
                  <span className="text-xs font-semibold">Timed Blood Oxygen (SpO2)</span>
                  <span className="font-mono text-[10px] text-slate-400">0x2C</span>
                </div>
                <p className="text-[11px] text-slate-400">Scheduled hourly SpO2 monitoring</p>
              </div>
            </div>
            <ToggleSwitch
              checked={draft.spo2Enabled}
              onChange={(v) => setDraft((d) => ({ ...d, spo2Enabled: v }))}
              label="Enable timed SpO2 monitoring"
              disabled={!hasDevice}
            />
          </div>
          <div className="flex items-center justify-between text-[11px] text-slate-400 pt-1 border-t border-white/5">
            <span>
              Actual:{" "}
              <span className="font-mono text-slate-300">
                {spo2Actual ? (spo2Actual.enabled ? "ON" : "OFF") : "—"}
              </span>
            </span>
            {config && <StatusBadge status={config.spo2_timed.status} compact />}
          </div>
        </div>

        {/* Continuous Stress (0x36) */}
        <div className="viz-pill rounded-xl p-4 space-y-2.5">
          <div className="flex items-center justify-between gap-3">
            <div className="flex items-center gap-2">
              <Activity className="w-4 h-4 text-amber-400" />
              <div>
                <div className="flex items-center gap-2">
                  <span className="text-xs font-semibold">Continuous Stress</span>
                  <span className="font-mono text-[10px] text-slate-400">0x36</span>
                </div>
                <p className="text-[11px] text-slate-400">30-minute background stress tracking</p>
              </div>
            </div>
            <ToggleSwitch
              checked={draft.stressEnabled}
              onChange={(v) => setDraft((d) => ({ ...d, stressEnabled: v }))}
              label="Enable continuous stress monitoring"
              disabled={!hasDevice}
            />
          </div>
          <div className="flex items-center justify-between text-[11px] text-slate-400 pt-1 border-t border-white/5">
            <span>
              Actual:{" "}
              <span className="font-mono text-slate-300">
                {stressActual ? (stressActual.enabled ? "ON" : "OFF") : "—"}
              </span>
            </span>
            {config && <StatusBadge status={config.stress_continuous.status} compact />}
          </div>
        </div>

        {/* Continuous HRV (0x38) */}
        <div className="viz-pill rounded-xl p-4 space-y-2.5 lg:col-span-2">
          <div className="flex items-center justify-between gap-3">
            <div className="flex items-center gap-2">
              <Sparkles className="w-4 h-4 text-violet-400" />
              <div>
                <div className="flex items-center gap-2">
                  <span className="text-xs font-semibold">Continuous HRV</span>
                  <span className="font-mono text-[10px] text-slate-400">0x38</span>
                </div>
                <p className="text-[11px] text-slate-400">
                  {hrvActual?.interval_min
                    ? `${hrvActual.interval_min}-minute background heart rate variability`
                    : "30-minute background heart rate variability"}
                </p>
              </div>
            </div>
            <ToggleSwitch
              checked={draft.hrvEnabled}
              onChange={(v) => setDraft((d) => ({ ...d, hrvEnabled: v }))}
              label="Enable continuous HRV monitoring"
              disabled={!hasDevice}
            />
          </div>
          <div className="flex items-center justify-between text-[11px] text-slate-400 pt-1 border-t border-white/5">
            <span>
              Actual:{" "}
              <span className="font-mono text-slate-300">
                {hrvActual
                  ? hrvActual.enabled
                    ? `ON${hrvActual.interval_min ? ` (${hrvActual.interval_min}m)` : ""}`
                    : "OFF"
                  : "—"}
              </span>
            </span>
            {config && <StatusBadge status={config.hrv_continuous.status} compact />}
          </div>
        </div>
      </div>
    </div>
  );
}
