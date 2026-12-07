import { useCallback } from "react";
import { useSearchParams } from "react-router-dom";
import type { TimeframePreset } from "../api/types";

const VALID_RANGES: ReadonlySet<string> = new Set(["1d", "7d", "30d", "90d", "1y"]);

export function shiftIsoDate(isoDate: string, deltaDays: number): string {
  const parts = isoDate.split("-").map(Number);
  const year = parts[0] ?? 2026;
  const month = parts[1] ?? 1;
  const day = parts[2] ?? 1;
  const dt = new Date(Date.UTC(year, month - 1, day + deltaDays));
  return dt.toISOString().slice(0, 10);
}

export function stepDaysForRange(range: TimeframePreset): number {
  switch (range) {
    case "1d":
      return 1;
    case "7d":
      return 7;
    case "30d":
      return 30;
    case "90d":
      return 90;
    case "1y":
      return 365;
  }
}

export function useTimeframeState(defaultDate?: string) {
  const [searchParams, setSearchParams] = useSearchParams();
  const rawRange = searchParams.get("range") ?? "1d";
  const range: TimeframePreset = VALID_RANGES.has(rawRange) ? (rawRange as TimeframePreset) : "1d";
  const dateParam = searchParams.get("date");
  const anchorDate = dateParam && /^\d{4}-\d{2}-\d{2}$/.test(dateParam) ? dateParam : defaultDate;

  const setRange = useCallback(
    (nextRange: TimeframePreset) => {
      setSearchParams(
        (prev) => {
          const next = new URLSearchParams(prev);
          next.set("range", nextRange);
          return next;
        },
        { replace: false },
      );
    },
    [setSearchParams],
  );

  const setAnchorDate = useCallback(
    (nextDate: string | undefined) => {
      setSearchParams(
        (prev) => {
          const next = new URLSearchParams(prev);
          if (nextDate) {
            next.set("date", nextDate);
          } else {
            next.delete("date");
          }
          return next;
        },
        { replace: false },
      );
    },
    [setSearchParams],
  );

  const drillToDay = useCallback(
    (isoDate: string) => {
      setSearchParams(
        (prev) => {
          const next = new URLSearchParams(prev);
          next.set("range", "1d");
          next.set("date", isoDate);
          return next;
        },
        { replace: false },
      );
    },
    [setSearchParams],
  );

  const stepWindow = useCallback(
    (direction: -1 | 1) => {
      if (!anchorDate) return;
      const step = stepDaysForRange(range) * direction;
      setAnchorDate(shiftIsoDate(anchorDate, step));
    },
    [anchorDate, range, setAnchorDate],
  );

  return { range, anchorDate, setRange, setAnchorDate, drillToDay, stepWindow };
}
