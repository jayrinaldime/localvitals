# HK13_XXXX BLE Broadcast & Advertising Interval Investigation

> **Target Device:** `HK13_XXXX` (MAC: `AA:BB:CC:DD:EE:FF`, Firmware: `HK13_1.00.10_260902`, Hardware: `HK13_V1.0`)
> **Host:** macOS (CoreBluetooth via Python `bleak 3.1.0`, peripheral UUID `00000000-0000-0000-0000-000000000000`)
> **Raw Evidence:** [`data/adv_log_HK13_XXXX.csv`](../data/adv_log_HK13_XXXX.csv)
> **Tools Used:** [`scripts/detect_watch.py`](../scripts/detect_watch.py), [`scripts/scan_all_ble.py`](../scripts/scan_all_ble.py), [`scripts/measure_adv_interval.py`](../scripts/measure_adv_interval.py)

---

## 1. Key Findings

1. **Connected vs. Disconnected Visibility:**
   - **Connected to phone:** The watch **completely stops broadcasting** (0 detections during a 300-second scan and a 30-second scan while connected).
   - **Disconnected from phone:** The watch immediately resumes advertising and accepts **unauthenticated** BLE GATT connections (verified with [`check_battery.py`](../scripts/check_battery.py), which read `74% Charging` with no PIN/bonding prompt).
2. **Advertised Payload (Even on macOS):**
   - **Local Name:** `HK13_XXXX`
   - **Service UUID:** `0000fe00-0000-1000-8000-00805f9b34fb`
   - **Manufacturer Data:** `0x1234:fee7aabbccddeeff`
     - Contains the watch's **static Bluetooth MAC (`AA:BB:CC:DD:EE:FF`) in plain bytes** (`aabbccddeeff`), making the MAC readable even on macOS where CoreBluetooth masks `device.address` with a UUID.
   - **Health data is NOT broadcast** in advertisements; it is only accessible after establishing a GATT connection.
3. **True Firmware Advertising Interval: `1000 ms` (1.000 s / 1 Hz)**
   - Derived from a 10-minute continuous scan with zero scanner restarts (`adv_log_HK13_XXXX.csv`).
4. **Idle Advertising Cutoff (~7 minutes):**
   - Broadcasts ceased at `21:05:08` (424.2 s after first packet) with **0 packets** for the remaining 172.8 s of the 10-minute capture — indicating either phone reconnection or an idle advertising timeout.

---

## 2. Experiment 1: Windowed 2-Second Scans (`scripts/scan_all_ble.py`)

Command:
```bash
uv run python scripts/scan_all_ble.py --interval 2 --duration 1000 --named-only
```

Across **48 cycles (~99 s, `20:53:30`–`20:55:09`)**, `HK13_XXXX` appeared in **10 of 48 cycles (20.8%)**:

| # | Cycle | Timestamp | Gap Since Previous | RSSI |
| --- | --- | --- | --- | --- |
| 1 | 2 | `20:53:32` | — | `-44 dBm` |
| 2 | 10 | `20:53:48` | 16 s | `-44 dBm` |
| 3 | 13 | `20:53:55` | 7 s | `-45 dBm` |
| 4 | 15 | `20:53:59` | 4 s | `-46 dBm` |
| 5 | 18 | `20:54:05` | 6 s | `-45 dBm` |
| 6 | 20 | `20:54:09` | 4 s | `-46 dBm` |
| 7 | 25 | `20:54:19` | 10 s | `-44 dBm` |
| 8 | 30 | `20:54:30` | 11 s | `-46 dBm` |
| 9 | 41 | `20:54:52` | 22 s | `-44 dBm` |
| 10 | 47 | `20:55:05` | 13 s | `-46 dBm` |

- **Observed mean gap:** `10.3 s` (median `10 s`, min `4 s`, max `22 s`).
- **Why gaps looked irregular:** Stopping/restarting `BleakScanner` every 2 s introduces macOS CoreBluetooth startup dead-time and channel-hopping misses (even a nearby `iPad` at `-46 dBm` was missed in ~40% of cycles).

---

## 3. Experiment 2: 10-Minute Continuous Scan (`scripts/measure_adv_interval.py`)

Command:
```bash
uv run python scripts/measure_adv_interval.py --duration 600
```

A single unbroken `BleakScanner` session ran for **600.0 s** (`20:58:00`–`21:08:00`) and logged all detections to [`data/adv_log_HK13_XXXX.csv`](../data/adv_log_HK13_XXXX.csv).

### Deduplicated Event Statistics
Each detected broadcast arrived as a **2-packet pair ~1 ms apart** (`ADV_IND` + `SCAN_RSP`). Collapsing pairs within 50 ms yields the unique advertising events:

| Metric | Value |
| --- | --- |
| Total raw BLE callbacks | `85` |
| Unique advertising events | `43` (`20:58:03.811` → `21:05:08.018`) |
| Active capture span | `424.23 s` (~7 min 4 s) |
| Trailing silence (`21:05:08`–`21:08:00`) | `172.8 s` (0 packets) |
| Signal strength (RSSI) | `-44` to `-54 dBm` (typical `-46 dBm`) |
| Min inter-event delta | `1.002 s` |
| Median inter-event delta | `7.534 s` |
| Mean inter-event delta | `10.101 s` |
| Max inter-event delta | `48.247 s` |
| **Estimated base period** $T = \text{mean}(\Delta t / \text{round}(\Delta t))$ | **`1.0054 s`** ($\sigma = 0.0031\text{ s}$) |

### Proof of `1000 ms` Firmware Advertising Interval
Every single observed inter-event gap is an exact integer multiple of **`1.0054 s`**:
- Observed multiples: `1×, 3×, 4×, 5×, 7×, 8×, 9×, 11×, 12×, 13×, 15×, 18×, 19×, 22×, 48×` (e.g., `1.002s`, `3.008s`, `4.015s`, `19.092s`, `22.093s`, `48.247s`).
- Per the Bluetooth Core Specification (Vol. 6, Part B, §4.4.2.2), consecutive BLE advertising events are spaced by:
  $$T_{\text{adv}} = \text{advInterval} + \text{advDelay}, \quad \text{advDelay} \sim \text{Uniform}(0\text{ ms}, 10\text{ ms})$$
- Since $\mathbb{E}[\text{advDelay}] = 5\text{ ms}$, the measured base period of `1005.4 ms` confirms the watch firmware sets **`advInterval = 1000 ms` (1.000 s)**.
- On macOS, CoreBluetooth's low-duty-cycle passive/active scan window catches roughly **1 in 10** of these 1 Hz broadcasts (mean observed interval ~10.1 s), which is why short 2 s scans frequently miss it and a ≥12 s scan timeout is recommended when connecting from macOS.
