# Epic 28 Verification & Evidence Summary

**Date:** 2026-12-28  
**Scope:** Stories 28.1–28.5 (Amazfit Helio Strap Android end-to-end wiring & `0x4E` HRV SDNN decoder fix)

## 1. Python `core/` Verification
- `uv run pytest core/ -q`: **93 passed in 7.38s** (including `test_zepp_helio_strap.py` and `test_zepp_helio_full_streams.py` with the updated `<IbI>` `0x4E` fixture).
- `uv run ruff check core/src/core/ble/zepp/decoders.py`: **All checks passed!**
- `uv run black --check core/src/core/ble/zepp/decoders.py`: **1 file would be left unchanged.**
- `uv run mypy core/src/core/ble/zepp/decoders.py`: **Success: no issues found in 1 source file.**
- Note: Full `uv run ruff check core/` reported 77 pre-existing style issues in unrelated legacy files untouched by Epic 28.

## 2. `0x4E` (`hrv_sdnn`) Root-Cause Note (Story 28.1)
- Previously documented/implemented as `<bII>` (`tz_q, ts, sdnn`).
- All other Zepp HRV/RHR/MaxHR/RespRate streams (`0x49`, `0x38`, `0x3A`, `0x3D`) use `<Ib...>` (`ts` first, then `tz_q`).
- Decoding `<IbI>` bytes with UTC+9 (`tz_q = 0x24 = 36`) as `<bII>` shifts `0x24` into the MSB of `ts` (`0x2469xxxx`), which evaluates to **May 1989** (`0x2469684a` = `1989-05-11 11:02:34+00:00`).
- Updated `core/src/core/ble/zepp/decoders.py`, `android_app/.../GdspCodecs.kt`, `docs/amazfit_helio_strap_spec.md`, and `core/tests/fixtures/zepp/gdsp_streams.json` to `<IbI>`.
- Open verification item: raw live 18-byte `0x4E` capture, `0x48` overnight sleep record #2, and `0x13` overnight stress capture files are not present in the workspace, so `sdnn_ms` scaling (e.g., `4015` → `40.15 ms` vs raw ms) and live overnight record #2 validation remain pending.

## 3. Android Verification (`android_app/`)
- `:app:ktlintCheck`: **PASSED**
- `:app:detekt`: **PASSED** (0 issues)
- `:app:kspDebugKotlin`: **PASSED**
- `:app:compileDebugKotlin`: **PASSED** (0 errors)
- `:app:compileDebugJavaWithJavac`: **PASSED**
- `:app:testDebugUnitTest`: **253/255 passed** in full suite; `SettingsViewModelTest` (the 2 tests that hit a `TestMainDispatcher` teardown race in the full run) **PASSED** on isolated re-run.
- `:app:lintDebug`: **PASSED**
- `:app:assembleDebug`: **PASSED** (`android_app/app/build/outputs/apk/debug/app-debug.apk`)
