import type { KpiCardData, Polarity } from "../../api/types";

const METRIC_ACCENT: Record<string, string> = {
  energy: "#38bdf8",
  sleep: "#3b82f6",
  steps: "#fbbf24",
  resting_hr: "#fb7185",
  overnight_hrv: "#34d399",
  stress_spo2: "#818cf8",
  pai: "#f59e0b",
  biocharge: "#10b981",
  skin_temp_delta: "#f97316",
};

function deltaClasses(polarity: Polarity): string {
  if (polarity === "positive") return "text-emerald-400 bg-emerald-500/12 border-emerald-500/25";
  if (polarity === "negative") return "text-rose-400 bg-rose-500/12 border-rose-500/25";
  return "text-slate-400 bg-slate-500/12 border-slate-500/25";
}

function MiniSparkline({ values, color }: { values: Array<number | null>; color: string }) {
  const nums = values.filter((v): v is number => v !== null && !Number.isNaN(v));
  if (nums.length < 2) return null;
  const min = Math.min(...nums);
  const max = Math.max(...nums);
  const span = max - min || 1;
  const width = 120;
  const height = 22;
  const stepX = width / (nums.length - 1);
  const points = nums
    .map((v, i) => {
      const x = (i * stepX).toFixed(1);
      const y = (height - 2 - ((v - min) / span) * (height - 4)).toFixed(1);
      return `${x},${y}`;
    })
    .join(" ");

  return (
    <svg
      viewBox={`0 0 ${width} ${height}`}
      className="w-full h-5 mt-2 overflow-visible"
      aria-hidden="true"
    >
      <polyline
        fill="none"
        stroke={color}
        strokeWidth="1.75"
        strokeLinecap="round"
        strokeLinejoin="round"
        opacity="0.85"
        points={points}
      />
    </svg>
  );
}

export function KpiStrip({ kpis }: { kpis: KpiCardData[] }) {
  if (!kpis.length) return null;

  return (
    <section
      aria-label="Key health metrics"
      className="grid grid-cols-2 md:grid-cols-3 xl:grid-cols-6 gap-3.5"
    >
      {kpis.map((card) => {
        const accent = METRIC_ACCENT[card.key] ?? "#38bdf8";
        return (
          <div key={card.key} className="viz-card p-4 flex flex-col justify-between">
            <div className="flex items-center justify-between gap-2">
              <span className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">
                {card.title}
              </span>
              {card.status_badge && (
                <span className="text-[10px] font-semibold px-1.5 py-0.5 rounded-md bg-sky-500/15 text-sky-300 border border-sky-500/25">
                  {card.status_badge}
                </span>
              )}
            </div>

            <div className="mt-2 flex items-baseline gap-1.5">
              <span className="text-2xl font-bold tracking-tight tabular-nums">
                {card.formatted_value}
              </span>
              {card.unit && <span className="text-xs font-medium text-slate-400">{card.unit}</span>}
            </div>

            <div className="mt-1.5 flex items-center justify-between gap-1.5 flex-wrap">
              <span className="text-xs text-slate-400 truncate">{card.subtitle}</span>
              {card.delta && card.delta.delta_abs !== null && (
                <span
                  className={`text-[11px] font-semibold px-1.5 py-0.5 rounded border tabular-nums ${deltaClasses(card.delta.polarity)}`}
                >
                  {card.delta.delta_abs > 0 ? "+" : ""}
                  {card.delta.delta_pct !== null
                    ? `${card.delta.delta_pct}%`
                    : `${card.delta.delta_abs}`}
                </span>
              )}
            </div>

            <MiniSparkline values={card.sparkline} color={accent} />
          </div>
        );
      })}
    </section>
  );
}
