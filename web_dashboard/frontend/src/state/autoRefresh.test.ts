import { describe, expect, it } from "vitest";
import { getLocalIsoDate, shouldCheckFreshness, shouldInvalidateForVersion } from "./autoRefresh";

describe("autoRefresh freshness helpers", () => {
  const MIN_MS = 60_000;

  it("checks freshness only when visible, enabled, idle, and interval elapsed", () => {
    const start = 1_700_000_000_000;

    // Interval not yet elapsed (19m < 20m)
    expect(
      shouldCheckFreshness({
        intervalMin: 20,
        isVisible: true,
        lastCheckedAtMs: start,
        nowMs: start + 19 * MIN_MS,
        isInFlight: false,
      }),
    ).toBe(false);

    // Exactly 20m elapsed while visible -> should check
    expect(
      shouldCheckFreshness({
        intervalMin: 20,
        isVisible: true,
        lastCheckedAtMs: start,
        nowMs: start + 20 * MIN_MS,
        isInFlight: false,
      }),
    ).toBe(true);

    // Hidden tab -> never checks in background
    expect(
      shouldCheckFreshness({
        intervalMin: 20,
        isVisible: false,
        lastCheckedAtMs: start,
        nowMs: start + 60 * MIN_MS,
        isInFlight: false,
      }),
    ).toBe(false);

    // Disabled (intervalMin = 0) -> never checks
    expect(
      shouldCheckFreshness({
        intervalMin: 0,
        isVisible: true,
        lastCheckedAtMs: start,
        nowMs: start + 60 * MIN_MS,
        isInFlight: false,
      }),
    ).toBe(false);

    // Already in flight -> skip duplicate check
    expect(
      shouldCheckFreshness({
        intervalMin: 15,
        isVisible: true,
        lastCheckedAtMs: start,
        nowMs: start + 30 * MIN_MS,
        isInFlight: true,
      }),
    ).toBe(false);
  });

  it("invalidates only when version changes, midnight rolls over, or forced", () => {
    // Unchanged version and same day -> skip invalidation
    expect(
      shouldInvalidateForVersion({
        prevVersion: "1:100:0:0:0:0:0:0:0:0",
        nextVersion: "1:100:0:0:0:0:0:0:0:0",
        prevLocalDate: "2026-12-03",
        nextLocalDate: "2026-12-03",
        force: false,
      }),
    ).toBe(false);

    // Initial seed (prevVersion null) on same day -> skip redundant invalidation
    expect(
      shouldInvalidateForVersion({
        prevVersion: null,
        nextVersion: "1:100:0:0:0:0:0:0:0:0",
        prevLocalDate: "2026-12-03",
        nextLocalDate: "2026-12-03",
        force: false,
      }),
    ).toBe(false);

    // Server version changed -> invalidate
    expect(
      shouldInvalidateForVersion({
        prevVersion: "1:100:0:0:0:0:0:0:0:0",
        nextVersion: "2:200:0:0:0:0:0:0:0:0",
        prevLocalDate: "2026-12-03",
        nextLocalDate: "2026-12-03",
        force: false,
      }),
    ).toBe(true);

    // Midnight rollover even if version unchanged -> invalidate
    expect(
      shouldInvalidateForVersion({
        prevVersion: "1:100:0:0:0:0:0:0:0:0",
        nextVersion: "1:100:0:0:0:0:0:0:0:0",
        prevLocalDate: "2026-12-03",
        nextLocalDate: "2026-12-04",
        force: false,
      }),
    ).toBe(true);

    // Manual refresh (force = true) -> always invalidate
    expect(
      shouldInvalidateForVersion({
        prevVersion: "1:100:0:0:0:0:0:0:0:0",
        nextVersion: "1:100:0:0:0:0:0:0:0:0",
        prevLocalDate: "2026-12-03",
        nextLocalDate: "2026-12-03",
        force: true,
      }),
    ).toBe(true);
  });

  it("formats local ISO dates as YYYY-MM-DD", () => {
    expect(getLocalIsoDate(new Date(2026, 0, 5, 23, 59, 0))).toBe("2026-01-05");
    expect(getLocalIsoDate(new Date(2026, 11, 3, 0, 1, 0))).toBe("2026-12-03");
  });
});
