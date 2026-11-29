# `watch-viz` Feature Backlog (`todo.md`)

## Watch Configuration Settings UI
- [ ] **Watch Sensor Settings Page / Panel** — Allow viewing and editing desired `HK13_XXXX` onboard background-recording settings directly in `watch-viz`:
  - **Continuous Heart Rate (`0x16`):** ON/OFF toggle + interval selector (`5, 10, 15, 20, 30, 60 min`) + optional high/low HR warning thresholds.
  - **Timed Blood Oxygen / SpO2 (`0x2C`):** ON/OFF toggle.
  - **Continuous Stress (`0x36`):** ON/OFF toggle.
  - **Continuous HRV (`0x38`):** ON/OFF toggle.
- [ ] **Desired vs. Actual Config Sync (Shared DB Handoff):**
  - Store desired watch settings in the shared SQLAlchemy database (isolated write engine, matching `daily_notes` pattern in `D-008`) alongside the last-synced actual watch config (`device_configs`).
  - Display sync status (`Synced` vs. `Pending — will apply on next sync`) so `sync-server` automatically pushes pending changes (and repairs config drift after watch reboots/battery drain) on its next BLE connection.
