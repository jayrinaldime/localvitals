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

Expose practical, **person-state** watch telemetry and wrist haptic control to Home Assistant for reliable smart-home automations and status glances—without sacrificing watch battery life, local-first privacy, or cluttering HA with non-automation health journals.

---

## Scope & Design Principles

1. **Primary Use Cases (Priority):**
   - **Sleep (`sleep_detected`):** Drive night-mode / wake-up smart-home automations (lights, HVAC, DND/muting).
   - **Home Presence (`presence` + `worn`):** Whole-home presence confirming the person is home *and* wearing the watch (leaving room-level BLE tracking to Home Assistant / Bermuda over the same ESPHome Bluetooth Proxies).
   - **Vibration Notifications (`vibrate`):** Silent wrist haptic alerts anywhere in the house via ESP32 proxies (e.g., doorbell, timers, alerts, or vibrate → TTS), automatically routed to whichever watch the profile is currently wearing.
   - **Watch Battery Management (`battery`, `charging`, `low_battery`, `full_charge`):**
     - **Low battery when home:** Notify when `low_battery` triggers while `presence == ON` (and optionally `sleep_detected == OFF` so it doesn't interrupt sleep).
     - **Full charge (100%):** Notify when `full_charge` (`battery == 100` and `charging == True`) triggers so you can take the watch off the charger. *(Optional optimization: poll lightweight `0x03` battery/charging every ~5 min only while `charging == True` so the 100% alert fires promptly without waiting up to 30 min, at zero net battery cost.)*
   - *(Secondary passive sensors already published: latest `heart_rate`, `spo2`, `stress`, `activity_detected`. Explicitly out of scope for HA: diet/meal logs and gym workout logs, which stay in `web_dashboard`, `android_app`, and `watch-health`.)*
2. **By-Profile vs. By-Device HA Entity Split:**
   - **By Profile (`LocalVitals: <Profile>` HA device):** Person-state entities (`presence`, `worn`, `sleep_detected`, `activity_detected`, `heart_rate`, `spo2`, `stress`, plus `vibrate` routed to whichever watch the user is currently wearing). Keeps HA automations stable across watch upgrades, handoffs, and multi-wearable setups (`D-018`, `D-022`).
   - **By Physical Device (`<Watch Name>` HA device):** Hardware-specific entities (`battery`, `charging`, `low_battery`, `full_charge`, `rssi`, `last_sync`, `find_device`).
3. **Wear Detection (`worn`) via Recent Heartbeat:**
   - Derived offline from `charging == False` + a recent valid Heart Rate sample (`0x15` 5-min HR or point HR), avoiding extra watch PPG battery drain.
   - Pairing `presence` + `worn` distinguishes *"person is home and wearing the watch"* from *"watch is sitting on the desk/charger"*.
   - **Timing note:** `HK13_XXXX` logs HR on fixed 5-minute clock slots (`:00`, `:05`, `:10`, …), so evaluating wear against the last **5–10 minutes** of HR at sync time avoids false `OFF`s at slot boundaries; sub-30-minute wear latency requires either a shorter sync interval or a lightweight `0x03` + today-only `0x15` HR poll (trading off watch battery).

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
   - **Sleep & Wake Automations:** Dim/turn off lights, enable DND, or adjust HVAC when `sleep_detected` transitions `ON` (combined with `presence` + `worn` and time-of-day); trigger morning routines on wake-up.
   - **Battery Care Reminders:** Smart notifications / TTS reminders when `low_battery` triggers or when `full_charge` is reached so the watch isn't left on the charger indefinitely.
   - **Attention-Then-TTS Workflows:** Reusable HA blueprint that buzzes the wrist (`vibrate`), waits for the MQTT ack, and plays a contextual TTS message on the nearest speaker.
4. **Home Assistant Dashboard & Packaging:**
   - **Embedded / Linked Dashboard:** Embed `web_dashboard` inside Home Assistant via an iframe panel / Ingress or provide Lovelace card templates for key watch metrics.
   - **Config Controls in HA:** Expose desired sensor config toggles (`0x16`, `0x2C`, `0x36`, `0x38`) via HA `switch`/`select` entities backed by the same desired-vs-actual DB handoff implemented in [`done/web_dashboard_watch_config.md`](./done/web_dashboard_watch_config.md).

---

## Open Questions

- Should `worn` stay on the 30-minute full sync cadence (checked against the last 5–10 min of HR at sync time), or add a lightweight 5–10 min HR+battery poll for faster wear updates?
- Which automations provide the highest day-to-day value without adding noisy false positives (especially for `sleep_detected` latency, since sleep syncs every 30 minutes rather than real-time)?
- Should Home Assistant-triggered commands (`sync_now`, live measurements) be rate-limited to protect watch battery life?
- Is MQTT Discovery sufficient for all planned entities, or would a lightweight HA custom integration / blueprint repo be worthwhile?
