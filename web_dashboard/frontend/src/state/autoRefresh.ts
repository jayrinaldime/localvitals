import { useQueryClient } from "@tanstack/react-query";
import { useCallback, useEffect, useRef, useState } from "react";
import type { VersionResponse } from "../api/types";
import type { AutoRefreshInterval } from "./preferences";

const HEARTBEAT_MS = 60_000;

export const DASHBOARD_QUERY_KEYS: ReadonlyArray<readonly [string]> = [
  ["users"],
  ["user-devices"],
  ["meta"],
  ["today"],
  ["range"],
  ["trends"],
  ["correlations"],
  ["device-status"],
  ["watch-config"],
  ["daily-note"],
  ["notes-list"],
  ["diet-day"],
  ["diet-range"],
  ["diet-goals"],
  ["diet-foods"],
  ["diet-combos"],
];

/** Return local calendar date formatted as YYYY-MM-DD (used to detect midnight rollover). */
export function getLocalIsoDate(now: Date = new Date()): string {
  const year = now.getFullYear();
  const month = String(now.getMonth() + 1).padStart(2, "0");
  const day = String(now.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

export interface FreshnessCheckInput {
  intervalMin: number;
  isVisible: boolean;
  lastCheckedAtMs: number | null;
  nowMs: number;
  isInFlight: boolean;
}

/** Decide whether an active-tab or catch-up freshness check should run now. */
export function shouldCheckFreshness({
  intervalMin,
  isVisible,
  lastCheckedAtMs,
  nowMs,
  isInFlight,
}: FreshnessCheckInput): boolean {
  if (intervalMin <= 0 || !isVisible || isInFlight) {
    return false;
  }
  if (lastCheckedAtMs === null) {
    return false;
  }
  const intervalMs = intervalMin * 60_000;
  return nowMs - lastCheckedAtMs >= intervalMs;
}

export interface VersionDecisionInput {
  prevVersion: string | null;
  nextVersion: string;
  prevLocalDate: string;
  nextLocalDate: string;
  force: boolean;
}

/** Decide whether cached dashboard queries should be invalidated. */
export function shouldInvalidateForVersion({
  prevVersion,
  nextVersion,
  prevLocalDate,
  nextLocalDate,
  force,
}: VersionDecisionInput): boolean {
  if (force) return true;
  if (prevLocalDate !== nextLocalDate) return true;
  if (prevVersion === null) return false;
  return prevVersion !== nextVersion;
}

export interface AutoRefreshState {
  isChecking: boolean;
  lastCheckedAtMs: number | null;
  lastUpdatedAtMs: number | null;
  checkNow: () => Promise<void>;
}

/**
 * Active-tab change-aware auto-refresh:
 * - While the tab is visible and `intervalMin > 0`, checks `GET /api/v1/version` once
 *   `intervalMin` minutes have elapsed since the last check.
 * - Pauses completely while the tab is hidden (`document.visibilityState !== "visible"`).
 * - On tab return (`visibilitychange` / `focus`), immediately runs a catch-up check if
 *   `intervalMin` minutes have elapsed.
 * - Only invalidates TanStack Query caches when `sync_version` actually changes or the
 *   local calendar date rolls past midnight (unless manually triggered via `checkNow()`).
 */
export function useAutoRefresh(
  intervalMin: AutoRefreshInterval,
  metaSyncVersion?: string,
): AutoRefreshState {
  const qc = useQueryClient();
  const [isChecking, setIsChecking] = useState(false);
  const [lastCheckedAtMs, setLastCheckedAtMs] = useState<number | null>(() => Date.now());
  const [lastUpdatedAtMs, setLastUpdatedAtMs] = useState<number | null>(null);

  const lastVersionRef = useRef<string | null>(metaSyncVersion ?? null);
  const lastLocalDateRef = useRef<string>(getLocalIsoDate());
  const lastCheckedRef = useRef<number | null>(lastCheckedAtMs);
  const inFlightRef = useRef<boolean>(false);

  // Keep known version aligned with any in-tab meta refresh (e.g., manual BLE sync or note save)
  useEffect(() => {
    if (metaSyncVersion) {
      if (lastVersionRef.current !== metaSyncVersion) {
        setLastUpdatedAtMs(Date.now());
      }
      lastVersionRef.current = metaSyncVersion;
    }
  }, [metaSyncVersion]);

  const runCheck = useCallback(
    async (force: boolean) => {
      if (inFlightRef.current) return;
      inFlightRef.current = true;
      setIsChecking(true);
      try {
        const res = await fetch("/api/v1/version");
        if (!res.ok) {
          return;
        }
        const payload = (await res.json()) as VersionResponse;
        const nowMs = Date.now();
        lastCheckedRef.current = nowMs;
        setLastCheckedAtMs(nowMs);

        const nextLocalDate = getLocalIsoDate(new Date(nowMs));
        const shouldRefresh = shouldInvalidateForVersion({
          prevVersion: lastVersionRef.current,
          nextVersion: payload.sync_version,
          prevLocalDate: lastLocalDateRef.current,
          nextLocalDate,
          force,
        });

        lastVersionRef.current = payload.sync_version;
        lastLocalDateRef.current = nextLocalDate;

        if (shouldRefresh) {
          setLastUpdatedAtMs(nowMs);
          await Promise.all(
            DASHBOARD_QUERY_KEYS.map((queryKey) => qc.invalidateQueries({ queryKey })),
          );
        }
      } catch {
        // Silently ignore transient offline/network errors during background freshness checks
      } finally {
        inFlightRef.current = false;
        setIsChecking(false);
      }
    },
    [qc],
  );

  const maybeCheck = useCallback(() => {
    const isVisible =
      typeof document === "undefined" ? true : document.visibilityState === "visible";
    if (
      shouldCheckFreshness({
        intervalMin,
        isVisible,
        lastCheckedAtMs: lastCheckedRef.current,
        nowMs: Date.now(),
        isInFlight: inFlightRef.current,
      })
    ) {
      void runCheck(false);
    }
  }, [intervalMin, runCheck]);

  useEffect(() => {
    if (intervalMin <= 0) return;

    const timerId = window.setInterval(maybeCheck, HEARTBEAT_MS);
    const onVisibilityChange = () => {
      if (document.visibilityState === "visible") {
        maybeCheck();
      }
    };
    const onFocus = () => {
      maybeCheck();
    };

    document.addEventListener("visibilitychange", onVisibilityChange);
    window.addEventListener("focus", onFocus);

    return () => {
      window.clearInterval(timerId);
      document.removeEventListener("visibilitychange", onVisibilityChange);
      window.removeEventListener("focus", onFocus);
    };
  }, [intervalMin, maybeCheck]);

  const checkNow = useCallback(async () => {
    await runCheck(true);
  }, [runCheck]);

  return { isChecking, lastCheckedAtMs, lastUpdatedAtMs, checkNow };
}
