import { describe, expect, it } from "vitest";
import type { MealMarkerDto } from "../api/types";
import {
  buildTimelineMealPins,
  classifyDayIntakeColor,
  formatMealPinTooltipHtml,
  goalPolarityColor,
} from "./dietCharts";

describe("dietCharts", () => {
  it("resolves goal polarity colors for fat_loss and lean_bulk", () => {
    expect(classifyDayIntakeColor(1950, 2000, "fat_loss")).toBe("#38bdf8");
    expect(classifyDayIntakeColor(2250, 2000, "fat_loss")).toBe("#fb7185");
    expect(classifyDayIntakeColor(2800, 2750, "lean_bulk")).toBe("#34d399");
    expect(classifyDayIntakeColor(2300, 2750, "lean_bulk")).toBe("#fbbf24");
    expect(goalPolarityColor("over_cut")).toBe("#fb7185");
    expect(goalPolarityColor("on_track")).toBe("#34d399");
  });

  it("groups meal markers into sorted 5-minute timeline pins", () => {
    const base = new Date(2026, 11, 7, 12, 32, 0).getTime() / 1000;
    const morning = new Date(2026, 11, 7, 7, 45, 0).getTime() / 1000;
    const markers: MealMarkerDto[] = [
      {
        entry_id: 1,
        logged_ts_utc: base,
        meal_type: "lunch",
        name: "Chicken Salad",
        kcal: 460,
        carbs_g: 34,
        protein_g: 48,
      },
      {
        entry_id: 2,
        logged_ts_utc: base + 60,
        meal_type: "lunch",
        name: "Onigiri",
        kcal: 185,
        carbs_g: 37,
        protein_g: 6,
      },
      {
        entry_id: 3,
        logged_ts_utc: morning,
        meal_type: "breakfast",
        name: "Greek Yogurt",
        kcal: 340,
        carbs_g: 28,
        protein_g: 36,
      },
    ];

    const pins = buildTimelineMealPins(markers);
    expect(pins).toHaveLength(2);
    const [firstPin, secondPin] = pins;
    expect(firstPin?.slotLabel).toBe("07:45");
    expect(firstPin?.pinLabel).toBe("07:45·340");
    expect(secondPin?.slotLabel).toBe("12:30");
    expect(secondPin?.totalKcal).toBe(645);
    expect(secondPin?.entries).toHaveLength(2);

    if (!secondPin) throw new Error("Expected second pin");
    const tooltip = formatMealPinTooltipHtml(secondPin);
    expect(tooltip).toContain("Chicken Salad");
    expect(tooltip).toContain("Onigiri");
    expect(tooltip).toContain("645 kcal");
  });
});
