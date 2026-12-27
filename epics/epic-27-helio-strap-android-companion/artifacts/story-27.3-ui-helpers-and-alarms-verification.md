# Story 27.3 Verification Evidence

- Date: 2026-12-28
- Component: `android_app/`
- Deliverables:
  - `ble/transport/BleScanner.kt`: detects `"Amazfit Helio Strap"` / `"Stuttgart"` / `0000fee0` alongside `HK13_XXXX` and tags `driverId`
  - `ble/WatchBleManager.kt`: persists `driverId`, `configSchemaJson`, and `syncIntervalMinutes` on pairing
  - `domain/HelioConfigHelpers.kt`: 16-byte hex `authKey` validator/parser, dynamic `config_schema_json` parser, 1-min vs 5-min HR series selector, conditional Skin Temp / Resp Rate / BioCharge / PAI summary builder, sync interval formatting
  - `ui/watch/WatchAlarmsSheet.kt`: vibration alarm list, toggle, delete, and add sheet
  - `res/values/strings.xml`: localized Helio Strap strings
  - `app/src/test/java/com/watchcompanion/app/domain/HelioConfigAndChartsTest.kt`: unit tests for all pure-Kotlin helpers
