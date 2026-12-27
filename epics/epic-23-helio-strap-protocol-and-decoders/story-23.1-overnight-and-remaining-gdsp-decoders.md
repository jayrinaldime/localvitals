# Story 23.1: Overnight &amp; Remaining GDSP Binary Stream Decoders

**Status:** `[x]` Completed  
**Scope:** Investigation / Decompiled Zepp APK + Live Overnight Strap Capture

## Goal
Verify exact wire-level binary/Protobuf layouts for every remaining Amazfit Helio Strap GDSP stream and Channel module not yet fully decoded, cross-checking decompiled Zepp APK parsers against captured live payloads (including 1 full overnight sleep cycle).

## Investigation Tasks
1. **Milestone 1 Critical Streams:**
   - **`0x48` (`sleep_result`):** Decode bedtime, wake time, naps, and stage codes (`awake`, `light`, `deep`, `rem`) from Zepp `jadx` + verify against captured 594 B payload and a fresh overnight capture.
   - **`0x13` (`allday_stress`):** Verify 1-minute slot timestamp alignment, invalid/null sentinel values (`0` / `0xFF`), and range (`1–100`) against captured 68 B payload + Zepp `jadx`.
   - **`0x49` (`hrv`) &amp; `0x4E` (`hrv_sdnn`):** Decode overnight RMSSD and SDNN record structs from Zepp `jadx` and validate against a live overnight pull.
2. **Milestone 2 Overnight, Readiness &amp; Workout Streams:**
   - **Sleep Respiratory Rate (`0x38`, `0x39`):** Decode overnight breaths/min series and breathing anomaly events.
   - **Overnight SpO2 / OSA (`0x26`, `0x27`, `0x4A`):** Decode overnight SpO2 curve, desaturation events, and final OSA/ODI summary.
   - **Sleep Plan (`0x42`), Daily RHR (`0x3A`), PAI (`0x0D`), Extended Activity (`0x58`), AFib (`0x11`):** Decode each struct/Protobuf layout and confirm units/sentinels.
   - **Readiness / BioCharge (Channel Mod `73`):** Identify query command bytes and response layout.
   - **Auto-Detected Workouts (`0x06` `gps_detail`, `0x3B` `sports_effect`, `0x46` `recovery_heart_rate`):** Decode detail track records, aerobic/anaerobic training effect, load, and post-workout HR recovery.

## Automated Unit Test &amp; Verification Criteria
- Prototype decoder script parses every captured stream from live dumps with zero unhandled exceptions and produces physiologically valid values (matching Zepp/known baselines).
- Raw investigation notes saved in `epics/epic-23-helio-strap-protocol-and-decoders/artifacts/story-23.1-gdsp-decoders.md` (with all personal identifiers scrubbed).

## Evidence &amp; Artifacts
- [`artifacts/story-23.1-gdsp-decoders.md`](./artifacts/story-23.1-gdsp-decoders.md) — Verified binary &amp; Protobuf layouts for all remaining GDSP streams and Mod `73` Readiness (scrubbed).
