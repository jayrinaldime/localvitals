import { describe, expect, it } from "vitest";
import { shiftIsoDate, stepDaysForRange } from "../state/timeframe";
import { formatDecimalHour, formatDistance, formatDuration } from "./format";

describe("formatters and timeframe helpers", () => {
  it("formats durations cleanly", () => {
    expect(formatDuration(450)).toBe("7h 30m");
    expect(formatDuration(45)).toBe("45m");
    expect(formatDuration(null)).toBe("—");
  });

  it("formats decimal hours and distances", () => {
    expect(formatDecimalHour(23.5)).toBe("23:30");
    expect(formatDecimalHour(6.25)).toBe("06:15");
    expect(formatDistance(5000, "metric")).toBe("5.00 km");
    expect(formatDistance(1609.344, "imperial")).toBe("1.00 mi");
  });

  it("shifts ISO dates and maps timeframe step sizes", () => {
    expect(shiftIsoDate("2026-11-29", -7)).toBe("2026-11-22");
    expect(shiftIsoDate("2026-11-29", 2)).toBe("2026-12-01");
    expect(stepDaysForRange("1d")).toBe(1);
    expect(stepDaysForRange("7d")).toBe(7);
    expect(stepDaysForRange("30d")).toBe(30);
    expect(stepDaysForRange("90d")).toBe(90);
    expect(stepDaysForRange("1y")).toBe(365);
  });
});
