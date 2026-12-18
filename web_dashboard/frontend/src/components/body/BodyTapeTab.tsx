import type { EChartsCoreOption } from "echarts";
import { Pencil, Trash2 } from "lucide-react";
import { useMemo, useState } from "react";
import type {
  BodyMeasurementSessionEntry,
  BodyMeasurementsSummaryResponse,
  BodyMetricsSummaryResponse,
  TapeUnit,
  WeightUnit,
} from "../../api/types";
import { EChartBox } from "../charts/EChartBox";

const CM_PER_INCH = 2.54;
const KG_TO_LB = 2.2046226218;

type PartGroupFilter = "core" | "upper" | "lower" | "custom" | "all";

const GROUP_PARTS: Record<Exclude<PartGroupFilter, "all" | "custom">, string[]> = {
  core: ["waist", "abdomen", "hip", "chest"],
  upper: ["neck", "shoulder", "left_arm", "right_arm", "chest"],
  lower: ["left_thigh", "right_thigh", "left_calf", "right_calf"],
};

const SERIES_PALETTE = [
  "#38bdf8",
  "#34d399",
  "#a78bfa",
  "#fbbf24",
  "#fb7185",
  "#2dd4bf",
  "#f472b6",
  "#818cf8",
];

function formatTapeNum(cm: number | null | undefined, unit: TapeUnit): string {
  if (cm == null) return "—";
  const val = unit === "in" ? cm / CM_PER_INCH : cm;
  return val.toFixed(1);
}

function formatTapeDelta(deltaCm: number | null | undefined, unit: TapeUnit): string {
  if (deltaCm == null) return "—";
  const val = unit === "in" ? deltaCm / CM_PER_INCH : deltaCm;
  const sign = val > 0 ? "+" : "";
  return `${sign}${val.toFixed(1)} ${unit}`;
}

function whtrBadge(status: string | null): { label: string; cls: string } {
  switch (status) {
    case "healthy":
      return {
        label: "Healthy",
        cls: "bg-emerald-500/15 text-emerald-400 border-emerald-500/30",
      };
    case "increased_risk":
      return {
        label: "Action",
        cls: "bg-amber-500/15 text-amber-400 border-amber-500/30",
      };
    case "high_risk":
      return {
        label: "High Risk",
        cls: "bg-rose-500/15 text-rose-400 border-rose-500/30",
      };
    case "underweight":
      return {
        label: "Low",
        cls: "bg-sky-500/15 text-sky-400 border-sky-500/30",
      };
    default:
      return { label: "—", cls: "viz-pill text-[var(--text-secondary)]" };
  }
}

interface BodyTapeTabProps {
  tapeSummary: BodyMeasurementsSummaryResponse | undefined;
  bodySummary: BodyMetricsSummaryResponse | undefined;
  tapeUnit: TapeUnit;
  weightUnit: WeightUnit;
  onEditSession: (session: BodyMeasurementSessionEntry) => void;
  onDeleteSession: (sessionId: number) => void;
}

export function BodyTapeTab({
  tapeSummary,
  bodySummary,
  tapeUnit,
  weightUnit,
  onEditSession,
  onDeleteSession,
}: BodyTapeTabProps) {
  const [groupFilter, setGroupFilter] = useState<PartGroupFilter>("core");

  const latestParts = tapeSummary?.latest_parts ?? {};
  const ratios = tapeSummary?.ratios;
  const waistPart = latestParts.waist;
  const whtrPill = whtrBadge(ratios?.whtr_status ?? null);
  const omronBf = bodySummary?.latest_scale_entry?.body_fat_pct ?? null;

  // Shared calendar date axis across Weight/Lean Mass (Omron) & Circumference Trends (Renpho)
  const sharedDates = useMemo(() => {
    const set = new Set<string>();
    for (const pt of bodySummary?.weight_trend ?? []) set.add(pt.local_date);
    for (const pt of tapeSummary?.trend ?? []) set.add(pt.local_date);
    return Array.from(set).sort();
  }, [bodySummary?.weight_trend, tapeSummary?.trend]);

  const weightLeanOption = useMemo<EChartsCoreOption>(() => {
    const weightByDate = new Map<string, number>();
    const leanByDate = new Map<string, number>();
    for (const pt of bodySummary?.weight_trend ?? []) {
      const w = weightUnit === "lb" ? pt.weight_kg * KG_TO_LB : pt.weight_kg;
      weightByDate.set(pt.local_date, Number(w.toFixed(1)));
    }
    for (const cp of bodySummary?.composition_trend ?? []) {
      if (cp.lean_mass_kg != null) {
        const l = weightUnit === "lb" ? cp.lean_mass_kg * KG_TO_LB : cp.lean_mass_kg;
        leanByDate.set(cp.local_date, Number(l.toFixed(1)));
      }
    }
    return {
      backgroundColor: "transparent",
      tooltip: {
        trigger: "axis",
        backgroundColor: "#111622",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      legend: {
        data: [`Weight (${weightUnit})`, `Lean Mass (${weightUnit})`],
        top: 0,
        textStyle: { color: "#94a3b8", fontSize: 11 },
      },
      grid: { left: 48, right: 20, top: 32, bottom: 24 },
      xAxis: {
        type: "category",
        data: sharedDates,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
        axisLine: { lineStyle: { color: "rgba(255,255,255,0.12)" } },
      },
      yAxis: {
        type: "value",
        scale: true,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
        splitLine: { lineStyle: { color: "rgba(255,255,255,0.06)" } },
      },
      series: [
        {
          name: `Weight (${weightUnit})`,
          type: "line",
          smooth: true,
          connectNulls: true,
          symbolSize: 6,
          data: sharedDates.map((d) => weightByDate.get(d) ?? null),
          itemStyle: { color: "#38bdf8" },
          lineStyle: { width: 2.5 },
        },
        {
          name: `Lean Mass (${weightUnit})`,
          type: "line",
          smooth: true,
          connectNulls: true,
          symbolSize: 5,
          data: sharedDates.map((d) => leanByDate.get(d) ?? null),
          itemStyle: { color: "#34d399" },
          lineStyle: { width: 2, type: "dashed" },
        },
      ],
    };
  }, [bodySummary?.weight_trend, bodySummary?.composition_trend, sharedDates, weightUnit]);

  const circumferenceOption = useMemo<EChartsCoreOption>(() => {
    const trendByDate = new Map<string, Record<string, number>>();
    for (const pt of tapeSummary?.trend ?? []) {
      trendByDate.set(pt.local_date, pt.parts);
    }
    const availableKeys = Object.keys(latestParts);
    const activeKeys = availableKeys.filter((k) => {
      if (groupFilter === "all") return true;
      if (groupFilter === "custom") return k.startsWith("custom_");
      return GROUP_PARTS[groupFilter].includes(k);
    });

    return {
      backgroundColor: "transparent",
      tooltip: {
        trigger: "axis",
        backgroundColor: "#111622",
        borderColor: "rgba(255,255,255,0.12)",
        textStyle: { color: "#f1f5f9", fontSize: 12 },
      },
      legend: {
        data: activeKeys.map((k) => latestParts[k]?.label ?? k),
        top: 0,
        textStyle: { color: "#94a3b8", fontSize: 11 },
      },
      grid: { left: 48, right: 20, top: 36, bottom: 26 },
      xAxis: {
        type: "category",
        data: sharedDates,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
        axisLine: { lineStyle: { color: "rgba(255,255,255,0.12)" } },
      },
      yAxis: {
        type: "value",
        scale: true,
        axisLabel: { color: "#94a3b8", fontSize: 11 },
        splitLine: { lineStyle: { color: "rgba(255,255,255,0.06)" } },
      },
      series: activeKeys.map((k, idx) => {
        const label = latestParts[k]?.label ?? k;
        const color = SERIES_PALETTE[idx % SERIES_PALETTE.length];
        return {
          name: label,
          type: "line",
          smooth: true,
          connectNulls: true,
          symbolSize: 6,
          data: sharedDates.map((d) => {
            const cm = trendByDate.get(d)?.[k];
            if (cm == null) return null;
            return Number((tapeUnit === "in" ? cm / CM_PER_INCH : cm).toFixed(1));
          }),
          itemStyle: { color },
          lineStyle: { width: 2.2 },
        };
      }),
    };
  }, [tapeSummary?.trend, latestParts, groupFilter, sharedDates, tapeUnit]);

  const partList = Object.values(latestParts);

  return (
    <div className="space-y-4">
      {/* 4-Card KPI & Ratios Strip */}
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <div className="viz-card p-4">
          <div className="text-xs font-medium text-[var(--text-secondary)]">Latest Waist</div>
          <div className="mt-1 flex items-baseline gap-2">
            <span className="text-2xl font-bold tabular-nums text-[var(--text-primary)]">
              {waistPart ? `${formatTapeNum(waistPart.latest_cm, tapeUnit)} ${tapeUnit}` : "—"}
            </span>
            {waistPart?.delta_cm != null && (
              <span
                className={`text-xs font-medium tabular-nums ${
                  waistPart.delta_cm <= 0 ? "text-emerald-400" : "text-sky-400"
                }`}
              >
                {formatTapeDelta(waistPart.delta_cm, tapeUnit)}
              </span>
            )}
          </div>
          <div className="mt-1 text-xs text-[var(--text-muted)]">
            {waistPart?.latest_date ?? "No waist logged"}
          </div>
        </div>

        <div className="viz-card p-4">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-[var(--text-secondary)]">
              Waist-to-Height (WHtR)
            </span>
            <span
              className={`rounded-full border px-2 py-0.5 text-[11px] font-medium ${whtrPill.cls}`}
            >
              {whtrPill.label}
            </span>
          </div>
          <div className="mt-1 text-2xl font-bold tabular-nums text-[var(--text-primary)]">
            {ratios?.whtr != null ? ratios.whtr.toFixed(2) : "—"}
          </div>
          <div className="mt-1 text-xs text-[var(--text-muted)]">Target &lt; 0.50</div>
        </div>

        <div className="viz-card p-4">
          <div className="text-xs font-medium text-[var(--text-secondary)]">Waist-to-Hip (WHR)</div>
          <div className="mt-1 text-2xl font-bold tabular-nums text-[var(--text-primary)]">
            {ratios?.whr != null ? ratios.whr.toFixed(2) : "—"}
          </div>
          <div className="mt-1 text-xs text-[var(--text-muted)]">
            Chest / Waist: {ratios?.chest_to_waist != null ? ratios.chest_to_waist.toFixed(2) : "—"}
          </div>
        </div>

        <div className="viz-card p-4">
          <div className="text-xs font-medium text-[var(--text-secondary)]">
            U.S. Navy Est. BF %
          </div>
          <div className="mt-1 text-2xl font-bold tabular-nums text-[var(--text-primary)]">
            {ratios?.navy_body_fat_pct != null ? `${ratios.navy_body_fat_pct.toFixed(1)}%` : "—"}
          </div>
          <div className="mt-1 text-xs text-[var(--text-muted)]">
            Omron BIA: {omronBf != null ? `${omronBf.toFixed(1)}%` : "—"}
          </div>
        </div>
      </div>

      {/* Biggest Impact Ranked Summary */}
      {(tapeSummary?.biggest_impact.length ?? 0) > 0 && (
        <div className="viz-card p-4">
          <div className="mb-2 text-xs font-semibold uppercase tracking-wide text-[var(--text-secondary)]">
            Biggest Impact
          </div>
          <div className="flex flex-wrap gap-2">
            {tapeSummary?.biggest_impact.slice(0, 6).map((item) => (
              <div
                key={item.part_key}
                className="viz-pill inline-flex items-center gap-2 px-3 py-1.5 text-xs"
              >
                <span className="font-medium text-[var(--text-primary)]">{item.label}</span>
                <span
                  className={`font-semibold tabular-nums ${
                    item.delta_cm <= 0 ? "text-emerald-400" : "text-sky-400"
                  }`}
                >
                  {item.delta_pct > 0 ? "+" : ""}
                  {item.delta_pct.toFixed(1)}% ({formatTapeDelta(item.delta_cm, tapeUnit)})
                </span>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Synchronized Correlation Charts (echarts.connect) */}
      <div className="viz-card space-y-4 p-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 className="text-sm font-semibold text-[var(--text-primary)]">
              Weight &amp; Lean Mass × Circumference Trends
            </h3>
            <p className="text-xs text-[var(--text-muted)]">
              Synchronized crosshair across Omron scale and Renpho R-Y002 tape measurements
            </p>
          </div>
          <div className="flex flex-wrap gap-1.5">
            {(["core", "upper", "lower", "custom", "all"] as PartGroupFilter[]).map((g) => (
              <button
                key={g}
                type="button"
                onClick={() => setGroupFilter(g)}
                className={`viz-pill px-3 py-1 text-xs font-medium capitalize ${
                  groupFilter === g
                    ? "border-sky-500/50 bg-sky-500/15 text-sky-400"
                    : "text-[var(--text-secondary)]"
                }`}
              >
                {g}
              </button>
            ))}
          </div>
        </div>

        <EChartBox option={weightLeanOption} height={180} connectGroup="body-tape-sync" />
        <EChartBox option={circumferenceOption} height={230} connectGroup="body-tape-sync" />
      </div>

      {/* 2-Column Latest Measurements + Limb Symmetry */}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
        <div className="viz-card p-4">
          <h3 className="mb-3 text-sm font-semibold text-[var(--text-primary)]">
            Latest Measurements ({tapeUnit})
          </h3>
          {partList.length === 0 ? (
            <p className="text-xs text-[var(--text-muted)]">
              No tape measurements recorded yet. Click + Log Session to add one.
            </p>
          ) : (
            <div className="grid grid-cols-2 gap-x-6 gap-y-2.5">
              {partList.map((p) => (
                <div
                  key={p.part_key}
                  className="flex items-center justify-between border-b border-[var(--border-subtle)] pb-1.5"
                >
                  <span className="text-xs text-[var(--text-secondary)]">{p.label}</span>
                  <div className="text-right">
                    <span className="text-sm font-semibold tabular-nums text-[var(--text-primary)]">
                      {formatTapeNum(p.latest_cm, tapeUnit)}
                    </span>
                    {p.delta_cm != null && (
                      <span
                        className={`ml-1.5 text-[11px] tabular-nums ${
                          p.delta_cm <= 0 ? "text-emerald-400" : "text-sky-400"
                        }`}
                      >
                        {formatTapeDelta(p.delta_cm, tapeUnit)}
                      </span>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="viz-card p-4">
          <h3 className="mb-3 text-sm font-semibold text-[var(--text-primary)]">
            Limb Symmetry &amp; Proportions (R − L)
          </h3>
          <div className="space-y-3">
            {(tapeSummary?.limb_symmetry ?? []).map((sym) => (
              <div
                key={sym.limb}
                className="flex items-center justify-between border-b border-[var(--border-subtle)] pb-2"
              >
                <div>
                  <div className="text-xs font-medium text-[var(--text-primary)]">{sym.label}</div>
                  <div className="text-[11px] tabular-nums text-[var(--text-muted)]">
                    L {formatTapeNum(sym.left_cm, tapeUnit)} · R{" "}
                    {formatTapeNum(sym.right_cm, tapeUnit)} {tapeUnit}
                  </div>
                </div>
                <div className="text-right">
                  <span className="text-sm font-semibold tabular-nums text-[var(--text-primary)]">
                    {sym.diff_cm != null ? formatTapeDelta(sym.diff_cm, tapeUnit) : "—"}
                  </span>
                  {sym.pct_diff != null && (
                    <div className="text-[11px] tabular-nums text-[var(--text-muted)]">
                      {sym.pct_diff > 0 ? "+" : ""}
                      {sym.pct_diff.toFixed(1)}%
                    </div>
                  )}
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>

      {/* Sessions History Table */}
      <div className="viz-card overflow-hidden">
        <div className="border-b border-[var(--border-subtle)] px-4 py-3">
          <h3 className="text-sm font-semibold text-[var(--text-primary)]">
            Measurement Sessions ({tapeSummary?.sessions.length ?? 0})
          </h3>
        </div>
        {(tapeSummary?.sessions.length ?? 0) === 0 ? (
          <div className="p-4 text-xs text-[var(--text-muted)]">No sessions yet.</div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="border-b border-[var(--border-subtle)] text-[var(--text-secondary)]">
                <tr>
                  <th className="px-4 py-2.5 font-medium">Date</th>
                  <th className="px-4 py-2.5 font-medium">Source</th>
                  <th className="px-4 py-2.5 font-medium">Waist</th>
                  <th className="px-4 py-2.5 font-medium">Hip</th>
                  <th className="px-4 py-2.5 font-medium">Parts</th>
                  <th className="px-4 py-2.5 font-medium">Notes</th>
                  <th className="px-4 py-2.5 text-right font-medium">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--border-subtle)]">
                {tapeSummary?.sessions.map((s) => (
                  <tr key={s.session_id} className="hover:bg-[var(--bg-elevated)]">
                    <td className="px-4 py-2.5 font-medium tabular-nums text-[var(--text-primary)]">
                      {s.local_date}
                    </td>
                    <td className="px-4 py-2.5 text-[var(--text-secondary)]">{s.source}</td>
                    <td className="px-4 py-2.5 tabular-nums text-[var(--text-primary)]">
                      {s.parts.waist != null
                        ? `${formatTapeNum(s.parts.waist, tapeUnit)} ${tapeUnit}`
                        : "—"}
                    </td>
                    <td className="px-4 py-2.5 tabular-nums text-[var(--text-primary)]">
                      {s.parts.hip != null
                        ? `${formatTapeNum(s.parts.hip, tapeUnit)} ${tapeUnit}`
                        : "—"}
                    </td>
                    <td className="px-4 py-2.5 tabular-nums text-[var(--text-secondary)]">
                      {Object.keys(s.parts).length}
                    </td>
                    <td className="px-4 py-2.5 text-[var(--text-muted)]">{s.notes || "—"}</td>
                    <td className="px-4 py-2.5 text-right">
                      <div className="inline-flex items-center gap-1.5">
                        <button
                          type="button"
                          onClick={() => onEditSession(s)}
                          className="viz-pill p-1.5 text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
                          title="Edit session"
                        >
                          <Pencil className="h-3.5 w-3.5" />
                        </button>
                        <button
                          type="button"
                          onClick={() => onDeleteSession(s.session_id)}
                          className="viz-pill p-1.5 text-rose-400 hover:bg-rose-500/15"
                          title="Delete session"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
