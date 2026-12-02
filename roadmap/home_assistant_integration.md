# Feature: Deeper Home Assistant Integration

> **Status:** Exploratory / Planned  
> **Target Component:** `sync_server/` (MQTT Discovery & Automations) + optional Home Assistant blueprints / custom cards / add-on  
> **Baseline:** [`sync_server/prd.md`](../sync_server/prd.md) · [`decisions.md`](../decisions.md) (`D-009`)

---

## Current Baseline

`sync_server` already publishes core Home Assistant MQTT Discovery entities under a single `HK13_XXXX` device:
- **Binary sensors:** `presence`, `worn`, `charging`, `low_battery`, `full_charge`, `sleep_detected`, `activity_detected`
- **Sensors:** `battery`, `heart_rate`, `stress`, `spo2`, `rssi`, `last_sync`
- **Buttons / Commands:** `find_device` (`0x50`) and `vibrate` (`0x72`/`0x50` with ack event for follow-up TTS)

---

## Goal

Explore richer, practical Home Assistant integrations that turn watch telemetry and haptic control into useful smart-home automations, dashboards, and alerts—without sacrificing watch battery life or local-first privacy.

---

## Areas to Explore

1. **Additional Health & Wellness Entities:**
   - **Energy Score (`BodyBattery`):** Publish current 1–100 Energy Score and recovery trend as HA sensors so automations can react to low energy/fatigue.
   - **HRV (`hrv`) & Daily Steps / Active Calories:** Expose latest 30-min HRV (`0x39`), today's step count, and daily sleep summary (total duration, deep/light/REM minutes, bedtime/wake time) as dedicated HA sensors.
   - **Anomaly / Baseline Alerts:** Surface Z-score anomalies from `core.analytics` (e.g., elevated resting HR, unusually low HRV or SpO2, prolonged high stress) as HA `binary_sensor` / `event` entities.
2. **Richer Home Assistant → Watch Commands:**
   - **On-Demand Sync Button (`sync_now`):** Trigger an immediate `SyncEngine` run from HA dashboards or automations (e.g., right after waking up or arriving home).
   - **On-Demand Live Measurement Triggers (`0x69`/`0x6A`):** Trigger a one-shot live HR / SpO2 / Stress / HRV reading from HA and publish the result back to MQTT.
   - **Distinct Haptic Patterns:** Explore whether `0x72` notification types or pulse sequences can distinguish urgent alerts (e.g., doorbell, water leak, timer done) from gentle nudges before TTS announcements.
3. **Smart-Home Automation Blueprints:**
   - **Sleep & Wake Automations:** Dim/turn off lights, enable DND, or adjust HVAC when `sleep_detected` transitions `ON` (combined with `presence` and time-of-day); trigger morning routines on wake-up.
   - **Battery Care Reminders:** Smart notifications / TTS reminders when `low_battery` triggers or when `full_charge` is reached so the watch isn't left on the charger indefinitely.
   - **Attention-Then-TTS Workflows:** Reusable HA blueprint that buzzes the wrist (`vibrate`), waits for the MQTT ack, and plays a contextual TTS message on the nearest speaker.
   - **Room-Level Presence (Multi-Proxy BLE):** Combine `sync_server` passive scans with ESPHome Bluetooth Proxies / satellite scanners ([`satellite_ble_scanners.md`](./satellite_ble_scanners.md)) or Bermuda BLE Trilateration to estimate which room the watch is in.
4. **Home Assistant Dashboard & Packaging:**
   - **Embedded / Linked Dashboard:** Embed `web_dashboard` inside Home Assistant via an iframe panel / Ingress or provide Lovelace card templates for key watch metrics.
   - **Config Controls in HA:** Expose desired sensor config toggles (`0x16`, `0x2C`, `0x36`, `0x38`) via HA `switch`/`select` entities backed by the same desired-vs-actual DB handoff implemented in [`done/web_dashboard_watch_config.md`](./done/web_dashboard_watch_config.md).

---

## Open Questions

- Which automations provide the highest day-to-day value without adding noisy false positives (especially for `sleep_detected` latency, since sleep syncs every 30 minutes rather than real-time)?
- Should Home Assistant-triggered commands (`sync_now`, live measurements) be rate-limited to protect watch battery life?
- Is MQTT Discovery sufficient for all planned entities, or would a lightweight HA custom integration / blueprint repo be worthwhile?
