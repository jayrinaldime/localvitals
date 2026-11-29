import * as echarts from "echarts";
import type { ECharts, EChartsCoreOption } from "echarts";
import { useEffect, useRef } from "react";
import { usePreferences } from "../../state/preferences";

interface EChartBoxProps {
  option: EChartsCoreOption;
  height: number | string;
  connectGroup?: string;
  onPointClick?: (params: { name?: string; dataIndex?: number; value?: unknown }) => void;
  className?: string;
}

function applyLightThemeOption(opt: EChartsCoreOption): EChartsCoreOption {
  const next: Record<string, unknown> = { ...opt };
  if (next.tooltip && typeof next.tooltip === "object") {
    next.tooltip = {
      ...(next.tooltip as Record<string, unknown>),
      backgroundColor: "#ffffff",
      borderColor: "rgba(15,23,42,0.14)",
      textStyle: { color: "#0f172a", fontSize: 12 },
    };
  }
  if (next.legend && typeof next.legend === "object") {
    next.legend = {
      ...(next.legend as Record<string, unknown>),
      textStyle: { color: "#475569", fontSize: 11 },
    };
  }
  if (next.calendar && typeof next.calendar === "object") {
    const cal = next.calendar as Record<string, unknown>;
    next.calendar = {
      ...cal,
      itemStyle: {
        color: "#f1f5f9",
        borderColor: "#ffffff",
        borderWidth: 2,
      },
      dayLabel: { color: "#64748b", fontSize: 10 },
      monthLabel: { color: "#475569", fontSize: 10 },
    };
  }
  return next as EChartsCoreOption;
}

export function EChartBox({
  option,
  height,
  connectGroup,
  onPointClick,
  className = "",
}: EChartBoxProps) {
  const { prefs } = usePreferences();
  const containerRef = useRef<HTMLDivElement | null>(null);
  const chartRef = useRef<ECharts | null>(null);
  const clickRef = useRef(onPointClick);
  clickRef.current = onPointClick;

  useEffect(() => {
    const el = containerRef.current;
    if (!el) return;

    const chart = echarts.init(el, undefined, { renderer: "canvas" });
    chartRef.current = chart;

    if (connectGroup) {
      chart.group = connectGroup;
      echarts.connect(connectGroup);
    }

    chart.on("click", (params) => {
      if (clickRef.current) {
        clickRef.current({
          name: typeof params.name === "string" ? params.name : undefined,
          dataIndex: typeof params.dataIndex === "number" ? params.dataIndex : undefined,
          value: params.value,
        });
      }
    });

    const observer = new ResizeObserver(() => {
      chart.resize();
    });
    observer.observe(el);

    return () => {
      observer.disconnect();
      chart.dispose();
      chartRef.current = null;
    };
  }, [connectGroup]);

  useEffect(() => {
    const chart = chartRef.current;
    if (!chart) return;
    const themedOption = prefs.theme === "light" ? applyLightThemeOption(option) : option;
    chart.setOption(themedOption, { notMerge: true, lazyUpdate: true });
  }, [option, prefs.theme]);

  return (
    <div
      ref={containerRef}
      className={`w-full ${className}`}
      style={{ height: typeof height === "number" ? `${height}px` : height }}
    />
  );
}
