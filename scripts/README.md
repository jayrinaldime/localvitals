# Standalone BLE Test Scripts (`HK13_XXXX`)

Offline, zero-telemetry Python scripts for testing individual **HK13_XXXX** smartwatch features (`AA:BB:CC:DD:EE:FF`, Oudmon / QCWireless BLE protocol) directly over Bluetooth Low Energy.

> **Project Docs:**
> - Product Requirements: [`prd.md`](../prd.md)
> - Architectural Design: [`architectural_design.md`](../architectural_design.md)
> - BLE Protocol Spec: [`docs/bluetooth_spec.md`](../docs/bluetooth_spec.md)
> - Watch Capabilities: [`docs/watch_capability_investigation.md`](../docs/watch_capability_investigation.md)
> - Security & Privacy Audit: [`docs/security_analysis.md`](../docs/security_analysis.md)

---

## Prerequisites

1. **Install Python dependencies with `uv` (from repo root):**
   ```bash
   uv sync
   ```
2. **Disconnect the watch from your phone:**
   `HK13_XXXX` stops advertising over BLE while connected to a phone. Disconnect/unpair it from QWatch Pro (or toggle phone Bluetooth off) before running these scripts.

---

## Common CLI Options

All feature scripts accept the following flags:

| Flag | Default | Description |
| --- | --- | --- |
| `--name` | `HK13_XXXX` | Target BLE advertised name |
| `--mac` | `AA:BB:CC:DD:EE:FF` | Target watch Bluetooth MAC (matched via Manufacturer Data on macOS) |
| `--address` | *(none)* | Connect directly to an OS BLE address / macOS CoreBluetooth UUID (skips scanning) |
| `--scan-timeout` | `60` | BLE scan timeout in seconds |
| `--timeout` | `10` | BLE command response timeout in seconds |
| `--raw` | `false` | Print raw TX/RX hex frames for debugging |

**Fast-connect tip on macOS:**
```bash
uv run python scripts/<script>.py --address 00000000-0000-0000-0000-000000000000
```

---

## Feature Scripts

### 1. Battery & Device Info — [`check_battery.py`](./check_battery.py)
Connects to the watch and reads battery percentage and charging state (`0x03`). With `--info`, also reads Firmware and Hardware revisions from the standard Device Information Service (`0x180A`).

```bash
# Read battery percentage and charging status
uv run python scripts/check_battery.py

# Also read Firmware & Hardware revision
uv run python scripts/check_battery.py --info
```

---

### 2. Find Device (Vibrate Watch) — [`find_device.py`](./find_device.py)
Triggers the watch's **Find Device** vibration alert (`0x50` with payload `55 AA`). The watch vibrates and automatically stops after its firmware timeout.

```bash
uv run python scripts/find_device.py
```

---

### 3. Sync Time & Query Capabilities — [`sync_time.py`](./sync_time.py)
Synchronizes the watch clock and timezone to the host computer (`0x01`), reads DIS Firmware/Hardware revisions, and decodes both the primary (`0x01`) and extended (`0x3C`) hardware capability bitmasks.

```bash
# Sync local clock/timezone and display capabilities
uv run python scripts/sync_time.py

# Include raw hex frames
uv run python scripts/sync_time.py --raw
```

---

### 4. Sensor Monitoring Configs — [`watch_config.py`](./watch_config.py)
Reads or updates onboard continuous sensor settings:
- Continuous Heart Rate & high/low BPM warnings (`0x16`)
- Timed hourly SpO2 (`0x2C`)
- Continuous 30-min Stress (`0x36`)
- Continuous 30-min HRV (`0x38`)

```bash
# Read all current sensor configurations (non-destructive)
uv run python scripts/watch_config.py

# Set continuous HR to 10-min interval with 160 BPM high warning
uv run python scripts/watch_config.py --hr on --hr-interval 10 --hr-high 160 --hr-warn on

# Toggle timed SpO2, Stress, or HRV
uv run python scripts/watch_config.py --spo2 on --stress on --hrv on
```

---

### 5. Steps, Calories & Distance — [`read_steps.py`](./read_steps.py)
Reads today's live activity summary (`0x48`: total steps, running steps, calories, distance, active time) and 15-minute activity buckets (`0x43`, up to 30 days back).

```bash
# Read today's totals + today's 15-minute buckets
uv run python scripts/read_steps.py --day 0

# Read yesterday's 15-minute buckets only
uv run python scripts/read_steps.py --day 1 --details-only

# Read today's totals only (fast)
uv run python scripts/read_steps.py --totals-only
```

---

### 6. Heart Rate History — [`read_hr.py`](./read_hr.py)
Reads 5-minute scheduled Heart Rate history (`0x15`, 288 slots/day, rolling ~7-day buffer) and optionally queries manual HR history (BigData `0x28`).

```bash
# Read today's 5-minute Heart Rate readings
uv run python scripts/read_hr.py --day 0

# Read yesterday's HR + manual HR history
uv run python scripts/read_hr.py --day 1 --manual
```

---

### 7. Sleep & Nap History — [`read_sleep.py`](./read_sleep.py)
Reads sleep sessions and stage segments (`deep`, `light`, `rem`, `awake`) via BigData `0x27`, and optionally nap sessions via BigData `0x3E`.

```bash
# Read all buffered sleep days + naps
uv run python scripts/read_sleep.py --all --naps

# Read only today's sleep record with raw hex
uv run python scripts/read_sleep.py --day 0 --raw
```

---

### 8. Blood Oxygen (SpO2) History — [`read_spo2.py`](./read_spo2.py)
Reads scheduled hourly SpO2 min/max records (BigData `0x2A`) and optionally manual timestamped SpO2 readings (BigData `0x49`).

```bash
# Read all buffered hourly SpO2 days + manual readings
uv run python scripts/read_spo2.py --all --manual

# Read today's hourly SpO2 only
uv run python scripts/read_spo2.py --day 0
```

---

### 9. Stress & HRV History — [`read_stress_hrv.py`](./read_stress_hrv.py)
Reads 30-minute Stress history (`0x37`, `0–100`) and 30-minute HRV (RMSSD in ms) history (`0x39`) for the specified day (`0` = today, `1..6` = past days).

```bash
# Read today's Stress and HRV
uv run python scripts/read_stress_hrv.py --day 0

# Read yesterday's HRV only
uv run python scripts/read_stress_hrv.py --day 1 --hrv-only

# Read yesterday's Stress only
uv run python scripts/read_stress_hrv.py --day 1 --stress-only
```

---

### 10. Live Real-Time Measurement — [`live_measure.py`](./live_measure.py)
Starts an on-demand real-time sensor reading (`0x69`), streams live values to the terminal, and cleanly stops the sensor (`0x6A`) when `--duration` ends or on `Ctrl+C`.

Supported metrics: `hr`, `spo2`, `stress`, `hrv`.

```bash
# Measure live Heart Rate for 20 seconds
uv run python scripts/live_measure.py hr --duration 20

# Measure live Blood Oxygen (SpO2) for 30 seconds
uv run python scripts/live_measure.py spo2 --duration 30

# Measure live Stress or HRV
uv run python scripts/live_measure.py stress --duration 30
uv run python scripts/live_measure.py hrv --duration 30
```

---

## Diagnostic & Discovery Scripts

| Script | Purpose | Example Command |
| --- | --- | --- |
| [`detect_watch.py`](./detect_watch.py) | Check whether `HK13_XXXX` is actively broadcasting over BLE | `uv run python scripts/detect_watch.py --timeout 15` |
| [`scan_all_ble.py`](./scan_all_ble.py) | Periodically scan and list all nearby BLE devices, highlighting the watch | `uv run python scripts/scan_all_ble.py --interval 5 --duration 30 --named-only` |
| [`measure_adv_interval.py`](./measure_adv_interval.py) | Continuously log `HK13_XXXX` advertisement timing to CSV (`data/adv_log_HK13_XXXX.csv`) | `uv run python scripts/measure_adv_interval.py --duration 60` |

> Shared BLE helpers (discovery, 16-byte checksums, BigData `0xBC` CRC-16/MODBUS framing) live in [`_ble_common.py`](./_ble_common.py).
