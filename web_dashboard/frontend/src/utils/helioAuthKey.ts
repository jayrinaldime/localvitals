/** Helpers for Amazfit Helio Strap driver identity and 16-byte hex authKey validation. */

export const DRIVER_ID_QCWIRELESS_HK13 = "qcwireless_hk13";
export const DRIVER_ID_ZEPP_HELIO_STRAP = "zepp_helio_strap";

export function isHelioDriver(driverId?: string | null): boolean {
  return (driverId ?? "").trim().toLowerCase() === DRIVER_ID_ZEPP_HELIO_STRAP;
}

export function driverDisplayLabel(driverId?: string | null): string {
  return isHelioDriver(driverId) ? "Helio Strap" : "HK13";
}

/**
 * Normalize an authKey hex string by removing whitespace, hyphens, colons, and an optional `0x` prefix.
 */
export function normalizeAuthKeyHex(raw: string): string {
  const stripped = raw.trim().replace(/[\s:-]/g, "");
  return stripped.toLowerCase().startsWith("0x") ? stripped.slice(2) : stripped;
}

export interface AuthKeyValidationResult {
  valid: boolean;
  normalized: string;
  error: string | null;
}

/**
 * Validate a 16-byte (32 hex char) Amazfit Helio Strap authKey.
 */
export function validateAuthKeyHex(raw: string): AuthKeyValidationResult {
  const normalized = normalizeAuthKeyHex(raw);
  if (!normalized) {
    return {
      valid: false,
      normalized: "",
      error: "Enter the 32-character hex authKey (16 bytes).",
    };
  }
  if (!/^[0-9a-fA-F]+$/.test(normalized)) {
    return {
      valid: false,
      normalized,
      error: "authKey must contain only hexadecimal characters (0–9, a–f).",
    };
  }
  if (normalized.length !== 32) {
    return {
      valid: false,
      normalized,
      error: `Expected 32 hex chars (16 bytes), got ${normalized.length}.`,
    };
  }
  return { valid: true, normalized: normalized.toLowerCase(), error: null };
}
