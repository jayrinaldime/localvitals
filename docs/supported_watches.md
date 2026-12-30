# Supported Watches & Wearables

A living capability comparison matrix for all watches and wearable bands supported by **LocalVitals**. Each column represents a driver registered in `WearableDriverRegistry` (`core/src/core/ble/wearables/registry.py`).

> **Legend:** `✅` Supported & verified · `⚠️` Partial / caveat (see note) · `❌` Not supported by hardware or protocol · `—` N/A

---

## Quick Overview

| Attribute | VWAR Air Ultra Smart Band (`HK13_XXXX`) | Amazfit Helio Strap (`stuttgartw`) |
| --- | --- | --- |
| **Driver ID** | `qcwireless_hk13` | `zepp_helio_strap` |
| **Form Factor** | Screenless smart band | Screenless smart strap |
| **Protocol Family** | QCWireless / Oudmon (`6e40fff0` + `0xBC` BigData) | ZeppOS Channel V2 / GDSP Mod `75` (`0000fee0`) |
| **Reference Firmware / HW** | `HK13_1.00.10_260902` / `HK13_V1.0` | `3.27.0.1` (`stuttgartw`) |
| **Hardware Sensors** | 3-axis accelerometer, Optical PPG | BioTracker 6.0 PPG, Skin Temp thermistor, 3-axis accel/gyro |
| **Built-in GPS** | ❌ | ❌ |
| **Authentication / Encryption** | ❌ Unencrypted GATT | ✅ 16-byte `authKey`, NIST B-163 ECDH + `o4g` AES-128-ECB |
| **Single-Central Exclusivity** | Standard BLE | ⚠️ Yes (connectable adv pauses while connected) |
| **Default Server Sync Interval** | `30 min` | `15 min` (configurable per device) |
| **Protocol Spec** | [`bluetooth_spec.md`](./bluetooth_spec.md) · [`watch_capability_investigation.md`](./watch_capability_investigation.md) | [`amazfit_helio_strap_spec.md`](./amazfit_helio_strap_spec.md) |

---

## Platform Support

| Platform / Feature | VWAR Air Ultra (`qcwireless_hk13`) | Amazfit Helio Strap (`zepp_helio_strap`) |
| --- | --- | --- |
| **Home Sync Server (`sync_server`)** | ✅ Linux BlueZ + Home Assistant MQTT | ✅ Linux BlueZ + Home Assistant MQTT |
| **Web Dashboard (`/device` & Charts)** | ✅ | ✅ (plus adaptive 1m/5m, Skin Temp, Resp Rate, Readiness, Alerts) |
| **Android App (Direct BLE)** | ✅ `BluetoothGatt` + BLE handoff | ✅ `ZeppHelioClient` (Keystore AES-GCM) |
| **Secret / Key Storage** | — (no key needed) | ✅ `DeviceSecretStore` (`chmod 600`, outside SQLite) + client-syncable `/api/v1/devices/{mac}/auth-key` |
| **CLI (`watchctl`)** | ✅ | ✅ |
| **Non-Destructive Historical Sync** | ✅ | ✅ (GDSP `0x03 0x00` close preserves ring buffer) |

---

## Biometrics & Health Telemetry

| Capability | VWAR Air Ultra (`qcwireless_hk13`) | Amazfit Helio Strap (`zepp_helio_strap`) |
| --- | --- | --- |
| **Continuous Heart Rate** | ✅ 5-min samples (`0x15`); config `0 / 5 / 10 / 15 / 30 / 60 min` | ✅ 1-min (`0x01`) & packed 1 Hz blocks (`0x57`); config `0 / 1 / 5 / 10 / 30 min / 1 sec` |
| **Live Heart Rate (On-Demand / Workout)** | ✅ On-demand (`0x69`/`0x6A`) & live workout HR (`0x77`/`0x78`) | ✅ Standard BLE HRS `0x2A37` 1 Hz broadcast (requires broadcast toggle ON) |
| **Resting Heart Rate (RHR)** | ⚠️ Derived host-side from sleep/HR | ✅ Native stream (`0x3A`) |
| **Daily Max Exercise HR** | ❌ | ✅ Native stream (`0x3D`) |
| **Sleep Stages & Naps** | ✅ BigData `0x27` (`light`, `deep`, `rem`, `awake`) + naps (legacy `0x44` supported) | ✅ GDSP `0x48` (`light`, `deep`, `rem`, `awake`) + short sleeps / naps + sleep score |
| **Sleep Plan / Schedule** | ❌ | ✅ Stream (`0x42`) |
| **Steps, Calories & Distance** | ✅ 15-min buckets (`0x43`) & daily totals (`0x48`) | ✅ 1-min activity (`0x01`) & extended (`0x58`: floors, stand/sit/walk/run durations) |
| **Blood Oxygen (SpO2)** | ✅ Hourly min/max (`0x2A`), manual history (`0x49`), live (`0x69`) | ✅ All-day (`0x25`) & sleep OSA SpO2 (`0x26`) |
| **OSA / Sleep Breathing Events** | ❌ | ✅ `0x27` events & `0x4A` ODI result (plotted on HR & Sleep charts) |
| **Overnight Respiratory Rate** | ❌ | ✅ Stream (`0x38`) & event (`0x39`) |
| **Stress** | ✅ 30-min (`0x37`) & live (`0x69`) | ✅ 1-min (`0x13`) & spot (`0x12`) |
| **HRV** | ✅ 30-min (`0x39`) & live (`0x69`) | ✅ RMSSD (`0x49`) & SDNN (`0x4E`) |
| **Skin / Wrist Temperature** | ❌ (`0x3E` acks, UI bit disabled) | ✅ 1-min (`0x2E`) + 14-day nocturnal baseline / illness-spike detection |
| **AFib / Arrhythmia Screening** | ❌ | ✅ `0x11` (`code 1` = AFib alert; `code 3` = daily `wear_fit` strap-fit notice) |
| **PAI / BioCharge / Readiness** | — (host-computed Energy Score) | ✅ Native PAI (`0x0D`) & Mod `73` readiness + host-computed Energy Score |
| **Auto-Detected Workouts** | ❌ (`0x3B` unsupported on `HK13_V1.0`) | ✅ GDSP workout summaries (`0x05`), sport HR (`0x55`), training effect (`0x3B`), recovery HR (`0x46`) |
| **Blood Pressure / Blood Glucose / ECG** | ❌ *(APK "One-Key" fakes SpO2 & Fatigue; omitted)* | ❌ |
| **Battery & Charging State** | ✅ `0x03` (% + charging) | ✅ Standard BAS `0x2A19` + Huami `0x00000006` (% + charging + last charge) |

---

## Device Controls & Configurable Settings

| Control / Setting | VWAR Air Ultra (`qcwireless_hk13`) | Amazfit Helio Strap (`zepp_helio_strap`) |
| --- | --- | --- |
| **Clock / Time Sync** | ✅ `0x01` | ✅ Standard CTS `0x2A2B` |
| **Sensor Config Sync (Desired vs Actual)** | ✅ `hr_continuous`, `spo2_auto`, `stress_auto`, `hrv_auto` | ✅ `hr_continuous`, `spo2_auto`, `stress_auto`, `scientific_sleep`, `sleep_spo2_osa`, `external_hr_broadcast` |
| **User Biometrics Push** | — | ✅ Mod `23` (birthday, gender, height, weight) |
| **On-Device Alarms** | ❌ (`supportAlarm = false`) | ✅ Mod `15` CRUD (Web UI + Android `WatchAlarmsSheet`) |
| **Find Device (Long Vibrate)** | ✅ `0x50 [0x55, 0xAA]` | ✅ Mod `24` motor vibrate |
| **Gentle Vibrate / Notification Push** | ✅ `0x72` (brief single vibration) | ✅ Mod `24` motor vibrate |
| **Sedentary / Drink Reminders** | ❌ (`0x3C` flags `false`) | — (use host-side reminders / Mod `15` alarms) |
| **On-Device Factory Reset** | ✅ `0xFF` (triggered on watch removal) | — |
| **Wear Detection** | ⚠️ Host-derived (`heart_rate_5m` + `charging == 0`) or PPG `0x69` probe | ✅ Native `category == NONWEAR / CHARGING` in `0x01` + `wear_fit` summary |

---

## Adding a New Watch to This Matrix

When adding support for another wearable driver:

1. Register the driver in `WearableDriverRegistry` (`core/src/core/ble/wearables/registry.py`) and document its wire protocol in `docs/<device>_spec.md`.
2. Add a new column to all four tables above (`Quick Overview`, `Platform Support`, `Biometrics & Health Telemetry`, `Device Controls & Configurable Settings`).
3. Keep all examples and firmware/model identifiers free of real MAC addresses, UUIDs, serial numbers, or `authKey`s (see `AGENTS.md` Rule 7).
4. Add a row to the summary table in root [`README.md`](../README.md) and link to the new protocol spec in [`docs/README.md`](./README.md).
