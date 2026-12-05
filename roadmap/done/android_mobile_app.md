# Feature: Android Mobile Companion App (`android_app/`)

> **Status:** In Progress — PRD & Architectural Design approved (`D-020`)  
> **Target Location:** [`android_app/docs/prd.md`](../android_app/docs/prd.md) · [`android_app/docs/architectural_design.md`](../android_app/docs/architectural_design.md) · [`android_app/docs/ui_design.md`](../android_app/docs/ui_design.md)

---

## Problem Statement

The current `sync_server` (Python Docker daemon) and `web_dashboard` only work for BLE sync and device control **when the watch is physically at the home server location**. When away from home ("out and about"), there is no mobile-native way to:
1. Pull fresh health metrics directly from the watch over BLE and view them on the go.
2. Control the watch or trigger live sensor measurements (`HR`, `SpO2`, `Stress`, `HRV`, `Find Device`, sensor settings) away from the server.

---

## Goal

Build a **privacy-first, zero-telemetry Android companion app** that extends the platform beyond the home server so you can view health data and control `HK13_XXXX` anywhere—while staying consistent with the home server's database and deduplication guarantees.

---

## Planned Capabilities

1. **Direct Mobile BLE Sync & Control (Away from Home):**
   - Implement the verified `HK13_XXXX` BLE GATT protocol ([`docs/bluetooth_spec.md`](../docs/bluetooth_spec.md)) on Android BLE.
   - Pull incremental health history (HR, Sleep & Naps, Steps/Calories/Distance, SpO2, Stress, HRV, Battery) directly from the watch while out and about.
   - Control the watch on the go: clock sync (`0x01`), Find Device / vibration (`0x50` / `0x72`), sensor configuration (`0x16`, `0x2C`, `0x36`, `0x38`), and live on-demand measurements (`0x69` / `0x6A`).
2. **Mobile Health Viewing & Insights:**
   - Browse today's summary, intraday timelines, Energy Score, and multi-day trends directly on Android (both offline from local phone storage and synced with historical data from the home server).
   - Support adding/viewing `daily_notes` and sleep ground-truth annotations on mobile.
3. **Home Wi-Fi Detection & Automatic BLE/Server Handoff:**
   - Inspect the phone's currently connected Wi-Fi network (configured known home Wi-Fi SSID / BSSID / subnet).
   - **When on a known home Wi-Fi:**
     - Automatically **stop / pause direct BLE syncing** with `HK13_XXXX` so the watch remains free to advertise for `sync_server` (avoiding BLE contention, since `HK13_XXXX` stops advertising while connected to a phone).
     - Automatically **sync mobile-collected data to the home server**—including gym workout logs/notes taken that day, away-from-home watch telemetry, body/BP/glucose/diet logs, and `daily_notes`—and pull updated server data and workout plans back onto the phone.
   - **When away from home Wi-Fi:**
     - Resume direct on-the-go BLE syncing and watch control from the phone, with optional remote viewing of home-server history over private VPN.
4. **Strict Privacy & Real-Data Principles:**
   - Zero third-party trackers, zero cloud accounts, and zero fabricated metrics (same principles as [`prd.md`](../prd.md)).

---

## Open Design Questions (for `android_app/docs/prd.md`)

- **App Stack:** Native Kotlin + Jetpack Compose vs. cross-platform (Flutter / React Native) for reliable background Android BLE handling and Wi-Fi state callbacks.
- **Phone ↔ Home Server Sync:** REST sync API (e.g., on `web_dashboard` or a dedicated endpoint) over LAN / private VPN, including conflict handling and idempotent batch upserts.
- **Android Wi-Fi Identification Permissions:** Android requires runtime permissions (`ACCESS_FINE_LOCATION` / `ACCESS_WIFI_STATE` via `ConnectivityManager`) to read the connected Wi-Fi SSID/BSSID—also consider fallback server-reachability detection (e.g., local LAN health-check ping) if SSID is hidden or permissions are restricted.
- **Energy Score Parity:** Computing Energy Score locally on Android vs. relying on server-computed values.

---

## Planned Post-MVP UX Enhancements

- **One-Tap Current Wi-Fi SSID Picker (Home Wi-Fi Setup & Settings):** Add a Home Assistant Companion-style button in Onboarding and `Settings → Manage Home Wi-Fi` that lets the user tap **"Use Current Wi-Fi"** to select/add the phone's currently connected Wi-Fi SSID without typing it manually—automatically prompting for the optional `ACCESS_FINE_LOCATION` runtime permission on demand (with graceful fallback to manual SSID entry and LAN server probing if declined).
