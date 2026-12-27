# Story 23.2: Control Write Formats, GDSP Pagination &amp; BLE Advertising Cadence

**Status:** `[x]` Completed  
**Scope:** Investigation / Decompiled Zepp APK + Live Strap Verification

## Goal
Verify all remaining on-strap control write commands required to replace the Zepp app full-time, document GDSP multi-segment pagination rules for reliable incremental delta sync, and measure idle BLE advertising intervals for `sync_server` presence scanning.

## Investigation Tasks
1. **Clock Sync Write (`0x2A2B` Current Time):**
   - Confirm exact 10/11-byte payload (year, month, day, hour, minute, second, day-of-week, fractions256, adjust reason, timezone quarter-hours) accepted by the strap on GATT write.
2. **`SettingsModule` (Mod `10`, Encrypted) Enum &amp; Multi-Category Writes:**
   - Confirm write encoding for enum fields (`ftype = 0x10`, e.g., `HEALTH:1` HR frequency `0xFE/1/5/10/30/0`, `HEALTH:2/3` HR alerts, `HEALTH:50` low SpO2 alert) and non-`HEALTH` categories (`WEARING` wrist/bicep mode, `SOUND_AND_VIBRATION` DND/intensity).
3. **`AlarmModule` (Mod `15`) Full CRUD:**
   - Confirm wire payloads for listing alarms (`cmd 0x02`), editing/toggling an existing alarm slot, and deleting/clearing alarms (adding via `cmd 0x03` is already verified).
4. **`UserInfoModule` (Mod `23`, Encrypted):**
   - Confirm read (`0x01`) and write payload formats for birthday, sex, height (cm), weight (`raw / 200.0` kg), wear location, and daily step goal.
5. **GDSP Multi-Segment Pagination &amp; Cursor Advancement:**
   - Verify which GDSP streams besides `0x01` return multiple segments per `0x01` timestamp query (e.g., `0x55`, `0x57`, `0x2E`, `0x25`, `0x13`, `0x48`) and exact cursor advancement logic to avoid gaps or infinite loops.
6. **Idle BLE Advertising Cadence:**
   - Observe advertising interval and MAC visibility while disconnected from phone Bluetooth (for `sync_server` `SCAN_TIMEOUT_SEC` and BlueZ discovery).

## Automated Unit Test &amp; Verification Criteria
- All verified control payloads and pagination rules documented in `epics/epic-23-helio-strap-protocol-and-decoders/artifacts/story-23.2-controls-and-pagination.md` (with personal identifiers scrubbed).

## Evidence &amp; Artifacts
- [`artifacts/story-23.2-controls-and-pagination.md`](./artifacts/story-23.2-controls-and-pagination.md) — Verified control write payloads (`0x2A2B`, Mod `10`/`15`/`23`), per-stream GDSP pagination rules, and BLE discovery notes (scrubbed).
