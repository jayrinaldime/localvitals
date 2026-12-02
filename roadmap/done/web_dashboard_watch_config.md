# Feature: Web Dashboard Watch Configuration Settings UI (`web_dashboard/`)

> **Status:** Implemented (`D-013`)  
> **Target Component:** `web_dashboard/` + `sync_server/` (shared DB handoff via `core/`)  
> **Related Decisions:** [`decisions.md`](../../decisions.md) (`D-008`, `D-009`, `D-013`)

---

## Problem Statement

Currently, changing `HK13_XXXX` onboard background-recording settings (`0x16`, `0x2C`, `0x36`, `0x38`) requires running `watchctl config set ...` over BLE manually from the CLI. When running the always-on `sync_server` + `web_dashboard` setup, there is no UI in `web_dashboard` to view or edit desired watch sensor settings or automatically reconcile config drift after a watch reboot or battery drain.

---

## Goal

Add a **Watch Sensor Settings** page/panel to `web_dashboard` backed by a **Desired vs. Actual Config** handoff in the shared SQLAlchemy database so `sync_server` applies pending changes automatically on its next BLE sync.

---

## Planned Capabilities

1. **Watch Sensor Settings UI (`web_dashboard/`):**
   - View and edit desired `HK13_XXXX` onboard background-recording settings directly in the web dashboard:
     - **Continuous Heart Rate (`0x16`):** ON/OFF toggle, interval selector (`5, 10, 15, 20, 30, 60 min`), and optional low/high HR warning thresholds.
     - **Timed Blood Oxygen / SpO2 (`0x2C`):** ON/OFF toggle.
     - **Continuous Stress (`0x36`):** ON/OFF toggle.
     - **Continuous HRV (`0x38`):** ON/OFF toggle.
2. **Desired vs. Actual Config Sync (Shared DB Handoff):**
   - Store desired watch settings in the shared SQLAlchemy database via an isolated write engine (matching the `daily_notes` write-isolation pattern in `D-008`), alongside the last-synced actual watch config (`device_configs`).
   - Display clear per-setting / overall sync status in the UI: `Synced` vs. `Pending — will apply on next sync`.
3. **Automatic Application & Drift Repair (`sync_server/`):**
   - On each BLE sync, `sync_server` compares desired settings against the watch's actual reported config, pushes any pending changes, and automatically repairs config drift (e.g., after a watch reboot or full battery drain).
