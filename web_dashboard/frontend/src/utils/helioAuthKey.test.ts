import { describe, expect, it } from "vitest";
import {
  DRIVER_ID_QCWIRELESS_HK13,
  DRIVER_ID_ZEPP_HELIO_STRAP,
  driverDisplayLabel,
  isHelioDriver,
  normalizeAuthKeyHex,
  validateAuthKeyHex,
} from "./helioAuthKey";

describe("helioAuthKey helpers", () => {
  it("identifies Helio Strap vs HK13 driver IDs", () => {
    expect(isHelioDriver(DRIVER_ID_ZEPP_HELIO_STRAP)).toBe(true);
    expect(isHelioDriver("ZEPP_HELIO_STRAP")).toBe(true);
    expect(isHelioDriver(DRIVER_ID_QCWIRELESS_HK13)).toBe(false);
    expect(isHelioDriver(null)).toBe(false);
    expect(isHelioDriver(undefined)).toBe(false);

    expect(driverDisplayLabel(DRIVER_ID_ZEPP_HELIO_STRAP)).toBe("Helio Strap");
    expect(driverDisplayLabel(DRIVER_ID_QCWIRELESS_HK13)).toBe("HK13");
    expect(driverDisplayLabel(null)).toBe("HK13");
  });

  it("normalizes 0x prefixes, spaces, dashes, and colons", () => {
    expect(normalizeAuthKeyHex("0x01 23-45:67 89ab cdef 0123 4567 89ab cdef")).toBe(
      "0123456789abcdef0123456789abcdef",
    );
  });

  it("accepts valid 16-byte (32 hex char) auth keys", () => {
    const res = validateAuthKeyHex("0x00112233-4455-6677-8899-aabbccddeeff");
    expect(res.valid).toBe(true);
    expect(res.normalized).toBe("00112233445566778899aabbccddeeff");
    expect(res.error).toBeNull();
  });

  it("rejects empty, non-hex, and wrong-length keys", () => {
    expect(validateAuthKeyHex("").valid).toBe(false);
    expect(validateAuthKeyHex("zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz").valid).toBe(false);
    expect(validateAuthKeyHex("0123456789abcdef").valid).toBe(false);
    expect(validateAuthKeyHex("00112233445566778899aabbccddeeff00").valid).toBe(false);
  });
});
