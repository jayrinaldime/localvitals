# Story 28.1: Fix `0x4E` HRV SDNN Decoder &amp; Validate Overnight Streams

**Status:** `[ ]` Todo  
**Scope:** `core/src/core/ble/zepp/decoders.py`, `android_app/.../ble/protocol/zepp/GdspCodecs.kt`, `docs/amazfit_helio_strap_spec.md`

## Goal
Fix live-hardware decoder discrepancies caught against the real overnight Amazfit Helio Strap capture (`0x4E` HRV SDNN byte-offset bug, plus `0x48` sleep and `0x13` stress verification) and keep Python `core/` and Kotlin `android_app/` decoders in exact parity.

## Implementation Tasks
1. **Fix `0x4E` (`hrv_sdnn`) Layout:**
   - Cross-check the decompiled Zepp APK `0x4E` parser against the live 18-byte overnight capture (currently producing a 1989 timestamp and `4015 ms`).
   - Update `decode_hrv_sdnn_0x4e` in `core/src/core/ble/zepp/decoders.py`, `GdspCodecs.decodeHrvSdnn0x4e` in `android_app/`, and `docs/amazfit_helio_strap_spec.md`.
2. **Validate `0x48` (`sleep_result`) &amp; `0x13` (`allday_stress`):**
   - Verify overnight `0x48` record #2 (main sleep start/end, deep/light/rem/wake minutes, and stage segments) and confirm `0x13` stress decoding across paginated segments.
   - Fix any field-offset or sentinel discrepancies found in both `core/` and `android_app/`.
3. **Golden Regression Fixtures:**
   - Add anonymized regression vectors in `core/tests/fixtures/zepp/` and `android_app/app/src/test/` (strictly zero personal data per `AGENTS.md` Rule 7).

## Automated Unit Test &amp; Lint Criteria
- `uv run pytest core/ && uv run ruff check core/ && uv run black --check core/ && uv run mypy core/`
- `./gradlew testDebugUnitTest ktlintCheck detekt` (matching parity tests for `GdspCodecs`).

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-28-helio-strap-android-wiring-and-decoder-fixes/artifacts/`.)*
