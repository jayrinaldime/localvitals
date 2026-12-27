import { describe, expect, it } from "vitest";
import type { WatchConfigResponse } from "../api/types";
import { isDynamicSchemaDriver } from "../components/device/WatchConfigCard";

function makeBaseConfig(overrides: Partial<WatchConfigResponse>): WatchConfigResponse {
  return {
    device_mac: "11:22:33:44:55:66",
    device_name: "Test Watch",
    overall_status: "unconfigured",
    pending_count: 0,
    drift_count: 0,
    hr_continuous: {
      config_key: "hr_continuous",
      status: "unconfigured",
      desired: null,
      actual: null,
      desired_updated_utc: null,
      actual_updated_utc: null,
      applied_utc: null,
    },
    spo2_timed: {
      config_key: "spo2_timed",
      status: "unconfigured",
      desired: null,
      actual: null,
      desired_updated_utc: null,
      actual_updated_utc: null,
      applied_utc: null,
    },
    stress_continuous: {
      config_key: "stress_continuous",
      status: "unconfigured",
      desired: null,
      actual: null,
      desired_updated_utc: null,
      actual_updated_utc: null,
      applied_utc: null,
    },
    hrv_continuous: {
      config_key: "hrv_continuous",
      status: "unconfigured",
      desired: null,
      actual: null,
      desired_updated_utc: null,
      actual_updated_utc: null,
      applied_utc: null,
    },
    ...overrides,
  };
}

describe("isDynamicSchemaDriver", () => {
  it("keeps HK13 on the legacy 4-register UI", () => {
    const cfg = makeBaseConfig({
      driver_id: "qcwireless_hk13",
      config_schema: {
        driver_id: "qcwireless_hk13",
        fields: [{ key: "hr_continuous", label: "HR", type: "enum", options: [5, 10] }],
      },
    });
    expect(isDynamicSchemaDriver(cfg)).toBe(false);
  });

  it("enables schema-driven controls for zepp_helio_strap", () => {
    const cfg = makeBaseConfig({
      driver_id: "zepp_helio_strap",
      config_schema: {
        driver_id: "zepp_helio_strap",
        fields: [
          {
            key: "hr_continuous",
            label: "Continuous Heart Rate",
            type: "enum",
            options: [0, 1, 5, 10, 30, 254],
          },
          { key: "spo2_auto", label: "All-Day SpO2", type: "bool" },
        ],
      },
    });
    expect(isDynamicSchemaDriver(cfg)).toBe(true);
  });
});
