# BLE Device Discovery & Filtering Investigation

> **Target APK:** `QWatch Pro 1.0.3.61` (`com.qcwireless.qcwatch`, decompiled in [`src_apk/decompiled/`](../src_apk/decompiled/))
> **Goal:** Determine how the official Android app discovers compatible watches and filters out unrelated BLE devices, and define a clean, offline discovery strategy for our own tools (`core`, `watchctl`, `web_dashboard`, `sync_server`) so users can add a watch without hardcoding its Bluetooth MAC address or installing the Android app.
> **Related Docs:** [`docs/bluetooth_spec.md`](./bluetooth_spec.md) · [`docs/broadcast_interval.md`](./broadcast_interval.md) · [`docs/watch_capability_investigation.md`](./watch_capability_investigation.md)

---

## 1. Executive Summary

1. **How QWatch Pro actually filters live BLE scans:** Contrary to what one might expect, the Android app does **not** use a hardware `ScanFilter`, Service UUID filter, or Manufacturer Data filter during interactive device pairing. Instead, it runs an **unfiltered** `SCAN_MODE_LOW_LATENCY` scan for 12 seconds and filters results **purely by a Device Name prefix whitelist** (`T1/c.java`).
2. **Cloud dependency in the official app:** The name-prefix whitelist is fetched from the QCWireless cloud endpoint `GET device/scanConfig` (`D7/k.java`, `A7/l.java`) and cached in SharedPreferences (`com.qc.app_scan_config`). Its 65-prefix offline fallback (`QCApplication.java`) does **not** even include `HK`, meaning the official app relies on cloud config to discover `HK13_XXXX` and newly rebranded OEM models.
3. **What Service UUIDs and Manufacturer Data actually tell us:**
   - The watch advertises a **16-bit Service UUID** that identifies the QCWireless device class (`0xFEE7` for standard watches, `0xFE00` for screenless wearables like `HK13_XXXX`, `0xFE01`–`0xFE04` for other form factors). The Android app parses this *after* the name-prefix match to set `typeDevice`.
   - On the wire, the watch also broadcasts **Manufacturer Specific Data** under Company ID `0x1234` with payload `fe e7 <6-byte static MAC>` (`docs/broadcast_interval.md`). The Android app's SDK parses AD type `0xFF` (`b7/b.java`) but discards it; however, **our tools can use it both as a strong filter and to extract the watch's real static MAC address on macOS** (where CoreBluetooth hides `device.address` behind a random UUID).
4. **Recommended strategy for our tools:** Use a **two-stage offline discovery pipeline** — (1) passive BLE advertisement matching on **Service UUID (`0xFEE7`, `0xFE00`–`0xFE04`)** and/or **Manufacturer Data (`0x1234` starting with `0xFE 0xE7`)**, followed by (2) optional active **GATT verification** confirming the Oudmon/QCWireless primary command service (`6e40fff0-b5a3-f393-e0a9-e50e24dcca9e`) and `0x03`/`0x3C` handshake.

---

## 2. How the Official Android App Discovers Devices

### 2.1 Scan Entry Point & Parameters

When the user opens **Add Device** (`DeviceBindActivity`) and taps scan (`A0/K.java:408-505`), the app executes two steps:

1. **Pre-populate already-bonded OS devices (`A0/K.java:423-469`):**
   - Queries `BluetoothAdapter.getDefaultAdapter().getBondedDevices()`.
   - Filters bonded devices by name prefixes (see §2.2) and adds matches to the UI list with a synthetic RSSI of `90` and `typeDevice = 0`.
2. **Start BLE scan (`A0/K.java:478-496` → `S0/b.java:78-108`):**
   - Loads the prefix list into `b7.C0613a.a().f11522c = h7.r.g().h()`.
   - Calls `S0.b.a(context).d(scanCallback)` with a **12-second scan timer** (`12000L`, `A0/K.java:488`) and a **15-second UI stop timer** (`15000L`, `A0/K.java:496`).
   - Stops scanning early if **more than 20 unique matching devices** are found (`A0/U.java:296-316`).

Inside `S0/b.java:88-105`, scan parameters depend on whether the app is in the foreground or background:

| Mode | Condition (`AbstractC0606b.java:155-178`) | Android `ScanFilter` | `ScanSettings` | Purpose |
| --- | --- | --- | --- | --- |
| **Foreground** | App process is `IMPORTANCE_FOREGROUND` (`100`) and top activity belongs to `qcwatch` | **None** (`arrayList.clear()`) | `SCAN_MODE_LOW_LATENCY` (`2`) | Interactive pairing (`DeviceBindActivity`) & foreground reconnect |
| **Background** | App is backgrounded (`G(ctx) \|\| F(ctx)`) | `ServiceUuid = 0000fee7-0000-1000-8000-00805f9b34fb` | `SCAN_MODE_LOW_POWER` (`0`), `MATCH_MODE_AGGRESSIVE` (`1`), `CALLBACK_TYPE_ALL_MATCHES` (`1`) | Background reconnect to an already-bound MAC (`J6/c.java:215-225` → `a8/i0.java:61-67`) |

> **Note:** Android requires a non-empty `ScanFilter` for screen-off/background BLE scans; QWatch Pro hardcodes `0000fee7-...` for that filter. During foreground discovery, **no hardware `ScanFilter` is applied at all**.

### 2.2 Live Scan Filtering Logic (Name-Prefix Whitelist)

Every raw BLE `ScanResult` arrives in `b7/b.java:42-115` and is forwarded to `T1/c.java:121-173` (`b7.e.b()`):

```java
// Simplified from T1/c.java:122-172
String name = bluetoothDevice.getName();
if (name == null || name.isEmpty()) return;

StringBuilder prefix = new StringBuilder();
for (int i = 0; i < name.length(); i++) {
    prefix.append(name.charAt(i));
    if (h7.r.g().i().get(prefix.toString()) != null) {
        // MATCHED! Now optionally classify typeDevice from serviceUuids (Bf/d.c)
        ...
        emit(new SmartWatch(rssi, typeDevice, name, device.getAddress()));
        return;
    }
}
```

Key observations from this logic:
- **Devices with no advertised name are immediately dropped.**
- **Every prefix `name[0..i]` is checked** against `h7.r.g().i()` (a `ConcurrentHashMap<String, String>` built by splitting SharedPreferences key `"com.qc.app_scan_config"` on `,`, defaulting to `"O_"` if unset — `h7/r.java:549-571`).
- **Cloud-updated prefix list:** On app startup (`A7/o.java:72-94` → `D7/k.java:197`), the app calls:
  ```http
  GET device/scanConfig?app=<appName>
  ```
  and saves the comma-separated response into `"com.qc.app_scan_config"` (`A7/l.java:30-46`).
- **Offline fallback prefix list (`QCApplication.java:143-153`):** If the cloud call fails or returns empty, the app populates 65 hardcoded prefixes:
  ```text
  R19, G69, O_, o_, MS, Ma, Mi, H5, H1, Ha, HW, Exo, Evoke, P4, P5, P6, P7, P8, PBL,
  S2, S4, S5, "S ", ST, SW, SE, AFTWS0423S, iHunt, T88, Moi, WT001, N5, E7, GT,
  FireBoltt 172, FireBoltt 188, FireBoltt 130, FireBoltt 106, FireBoltt 138,
  EW11, RSW007, TS105, Watch, Y15, Ul, ul, Unbound, Duke, "Capri ", TR, i31, GS9,
  OG, Go, W2, AHA, AMD, ADM, LYCKA, Laleli, Ch, TM05, air, Hello, FT9 MINI
  ```
  *(Notice `HK` is absent from this offline fallback — the app depends on the cloud `device/scanConfig` response to discover `HK13_XXXX`.)*
- **Additional legacy prefixes (bonded-device check & unbond cleanup only — `A0/K.java:432-458`, `D8/f.java:29`, `b7/C0613a.java:31,102-115`):**
  - `O_`, `o_`, `Q_`, `q_`, `R3L`, `QC`, `qc`, `Wa`
  - `T80`, `T90`, `T91`, `T93`, `T95`, `TW68`, `S9`, `C60`, `C66`, `C67`, `C68`, `C80`, `C86`, `C88`, `C96`, `wxb_w4`

### 2.3 Device Type Classification via Advertised 16-bit Service UUIDs

**After** a device matches a name prefix, `T1/c.java:129-160` inspects `scanRecord.getServiceUuids()`, extracts the 16-bit UUID `(uuid.getMostSignificantBits() >> 32) & 0xFFFF` as a 4-char uppercase hex string, and maps it via `Bf/d.java:68-87`:

| Advertised 16-bit Service UUID | Full 128-bit UUID | `typeDevice` | App Preference Flag (`A7/j.java:611-645`, `u7/C1960a.java:784,859-862`) | Device Category |
| --- | --- | --- | --- | --- |
| `0xFEE7` | `0000fee7-0000-1000-8000-00805f9b34fb` | `0` | *(default)* | Standard smartwatch / band with screen (WeChat Sport UUID) |
| `0xFE00` | `0000fe00-0000-1000-8000-00805f9b34fb` | `1` | `Action_DeviceNotScreen` | **Screenless wearable** (e.g., `HK13_XXXX`) |
| `0xFE01` | `0000fe01-0000-1000-8000-00805f9b34fb` | `3` | *(auxiliary)* | Alternate QCWireless wearable |
| `0xFE02` | `0000fe02-0000-1000-8000-00805f9b34fb` | `4` | `ACTION_earStud` | Smart ear stud |
| `0xFE03` | `0000fe03-0000-1000-8000-00805f9b34fb` | `5` | `ACTION_smartCard` | Smart card |
| `0xFE04` | `0000fe04-0000-1000-8000-00805f9b34fb` | `6` | `ACTION_screenBand` | Screen band |

If no recognized Service UUID is present in the advertisement, `typeDevice` defaults to `0` — the device is **not** filtered out. After connecting, the app refines these flags using command `0x3C` (`DeviceSupportFunction`, `db/C0783g.java:378-449`).

### 2.4 Deduplication, Sorting & Reconnection

- **Deduplication (`F8/a.java:28-38`, `A0/U.java:281`):** `SmartWatch.equals()` compares `(deviceName, deviceAddress)`.
- **Sorting (`A0/U.java:287-289`, `D8/d.java:53-54`):** Sorts descending by RSSI (strongest signal first) whenever the list size exceeds 5 and is a multiple of 5.
- **Manufacturer Data parsing in `b7/b.java:53-114`:** The SDK manually parses raw AD structures (including `0xFF` Manufacturer Specific Data into a local `SparseArray`), **but never passes the parsed structures to any callback** — they are discarded at the end of `onScanResult`.
- **Reconnection after binding (`J6/c.java:195-225`, `a8/i0.java:61-67`):** Once bound, the app stores the watch's MAC address and reconnects either directly (`connectGatt`) or by scanning and matching `device.getAddress().equalsIgnoreCase(savedMac)`.

---

## 3. What the Watch Actually Advertises Over BLE

From live BLE captures of `HK13_XXXX` ([`docs/broadcast_interval.md`](./broadcast_interval.md)), a disconnected watch broadcasts the following every `1000 ms` (`ADV_IND` + `SCAN_RSP`):

| Advertisement Field | Observed Value (Redacted Example) | Notes |
| --- | --- | --- |
| **Local Name** | `HK13_XXXX` | Model prefix + last 4 hex chars of MAC (varies by OEM/model) |
| **16-bit Service UUID** | `0000fe00-0000-1000-8000-00805f9b34fb` | Matches `0xFE00` (`typeDevice = 1`, screenless wearable) in `Bf/d.java:74` |
| **Manufacturer Specific Data** | Company ID `0x1234` → `fe e7 aa bb cc dd ee ff` (8 bytes) | Bytes `[0:2]` = `0xFE 0xE7` (QCWireless/WeChat marker); bytes `[2:8]` = **static 6-byte BLE MAC** (`AA:BB:CC:DD:EE:FF`) |
| **Advertising Interval** | `1000 ms` (+ 0–10 ms BLE jitter) | Stops completely while connected to any host; may enter idle cutoff after ~7 min |

### Why Manufacturer Data `0x1234` Matters for Cross-Platform Tools
On **Linux (BlueZ)**, `device.address` is the real Bluetooth MAC (`AA:BB:CC:DD:EE:FF`).  
On **macOS (CoreBluetooth)**, Apple masks `device.address` with a host-local UUID (`00000000-0000-0000-0000-000000000000`).  
Because the watch embeds its real 6-byte static MAC in bytes `[2:8]` of Manufacturer Data `0x1234` (after `0xFE 0xE7`), our tools can **recover the real canonical MAC address passively on macOS without even opening a GATT connection**!

---

## 4. Recommended Discovery Strategy for Our Tools

Rather than copying QWatch Pro's fragile cloud-dependent name-prefix whitelist, our tools (`core.ble.discovery`, `watchctl`, `web_dashboard`, `sync_server`) should use a **two-stage offline discovery pipeline** that works for `HK13_XXXX` and any other Oudmon/QCWireless wearable without hardcoding a MAC address.

### Stage 1 — Passive Advertisement Candidate Filter (Zero GATT Connections)

Run a continuous `BleakScanner` for **`12–20 s`** (at least `12 s` on macOS so CoreBluetooth's scan window reliably catches 1 Hz broadcasts) and collect candidates matching **any** of these signals:

| Signal | Condition | Confidence | Notes |
| --- | --- | --- | --- |
| **A. Manufacturer Data (Strongest)** | `0x1234` in `adv.manufacturer_data` AND `len(payload) == 8` AND `payload[:2] == b"\xfe\xe7"` | **Very High** | Also yields the real static MAC `":".join(f"{b:02X}" for b in payload[2:8])` on macOS! |
| **B. QCWireless Service UUID** | Any UUID in `adv.service_uuids` has 16-bit prefix in `{"0000fe00", "0000fe01", "0000fe02", "0000fe03", "0000fe04", "0000fee7"}` | **High** (`FE00–FE04`), **Medium** (`FEE7`) | `0xFEE7` is also used by other WeChat-Sport-compatible bands (e.g. Mi Band); Stage 2 eliminates false positives. Also identifies `typeDevice`. |
| **C. Optional Name Hint** | `local_name` matches known prefixes (only as a tie-breaker / display hint, not a gate) | **Low** | Avoid gating on name prefixes so new OEM models are never missed offline. |

**Ranking candidates in UI / CLI:**
1. Sort by **match confidence** (both Signal A + B first, then Signal A or `FE00–FE04`, then `FEE7`-only), then by **RSSI descending** (closest watch at the top).
2. Extract `mac`:
   - On Linux: `device.address` (verified against `mfg[0x1234][2:8]` if present).
   - On macOS: `mfg[0x1234][2:8]` if present (falling back to `device.address` UUID only if absent).

### Stage 2 — Active GATT Verification (100% Definitive)

When adding/pairing a candidate (e.g., `watchctl discover --verify` or clicking **Pair** in `web_dashboard`):

1. Connect to the candidate `BLEDevice` (20 s timeout, 1 retry — per `D-012`).
2. Inspect GATT services:
   - **Required:** Primary Oudmon/QCWireless Command Service `6e40fff0-b5a3-f393-e0a9-e50e24dcca9e` with Write `6e400002-...` and Notify `6e400003-...`.
   - **Optional (confirms bulk sync support):** BigData Service `de5bf728-d711-4e47-af26-65e3012a5dc7`.
   - If `6e40fff0-...` is missing, reject the device as a non-QCWireless peripheral (e.g., a Mi Band that only shared `0xFEE7`).
3. Read standard Device Information (`0x180A`): Firmware Revision (`0x2A26`) and Hardware Revision (`0x2A27`).
4. Send `0x03` (Battery) and `0x3C` (`DeviceSupportFunction`) and verify valid 16-byte checksummed responses.
5. Persist the verified `device_name`, canonical `device_mac` (from Linux address or macOS `0x1234` mfg bytes), firmware/hardware strings, and capability bitmask — no manual MAC lookup or Android app required.

---

## 5. Operational Caveats for UX

When guiding a user through "Add Watch" in CLI or Web UI, surface these hardware behaviors:

1. **Must be disconnected from the phone:** If the watch is currently connected to QWatch Pro (or another host), it emits **0 BLE advertisements** and will not appear in scans.
2. **Allow 15–20 seconds per scan:** Firmware advertises at `1000 ms`, and macOS CoreBluetooth catches roughly 1 in 10 packets (mean ~10 s between detections).
3. **Wake the watch if silent:** If the watch has been disconnected and idle for > 7 minutes, it may stop advertising until moved/tapped or placed briefly on its charger.

---

## 6. Decompiled Source Reference Index

| File | Lines | Role |
| --- | --- | --- |
| [`DeviceBindActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/connect/DeviceBindActivity.java) | 118–173 | Pairing UI setup, RecyclerView adapter, scan button binding |
| [`A0/K.java`](../src_apk/decompiled/sources/A0/K.java) | 408–505 | Bonded-device pre-scan check + 12 s BLE scan start |
| [`S0/b.java`](../src_apk/decompiled/sources/S0/b.java) | 78–108 | `BluetoothLeScanner.startScan` (unfiltered foreground vs `0xFEE7` background filter) |
| [`b7/b.java`](../src_apk/decompiled/sources/b7/b.java) | 42–115 | `ScanCallback.onScanResult` wrapper (raw AD parsing discarded) |
| [`T1/c.java`](../src_apk/decompiled/sources/T1/c.java) | 121–173 | Live scan filter (name-prefix map lookup + 16-bit Service UUID → `typeDevice`) |
| [`Bf/d.java`](../src_apk/decompiled/sources/Bf/d.java) | 68–87 | Maps `FEE7`, `FE00`, `FE01`, `FE02`, `FE03`, `FE04` → `typeDevice` (`0, 1, 3, 4, 5, 6`) |
| [`h7/r.java`](../src_apk/decompiled/sources/h7/r.java) | 549–571 | Loads `com.qc.app_scan_config` prefix list into `ArrayList` / `ConcurrentHashMap` |
| [`QCApplication.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/QCApplication.java) | 143–153 | 65-prefix offline fallback for `com.qc.app_scan_config` |
| [`D7/k.java`](../src_apk/decompiled/sources/D7/k.java) | 197–198 | Cloud API endpoint `GET device/scanConfig` |
| [`A7/l.java`](../src_apk/decompiled/sources/a7/l.java) | 30–46 | Persists cloud `device/scanConfig` response into `com.qc.app_scan_config` |
| [`A0/U.java`](../src_apk/decompiled/sources/A0/U.java) | 279–318 | Deduplicates discovered `SmartWatch` items, sorts by RSSI, stops after 20 devices |
| [`A7/j.java`](../src_apk/decompiled/sources/A7/j.java) | 601–650 | Persists `typeDevice` flags on device bind selection |
| [`u7/C1960a.java`](../src_apk/decompiled/sources/u7/C1960a.java) | 784, 859–862 | SharedPreferences names for `Action_DeviceNotScreen`, `earStud`, `smartCard`, `smartEyeMask`, `screenBand` |
| [`J6/c.java`](../src_apk/decompiled/sources/J6/c.java) | 195–225 | Reconnect flow using saved MAC address (`a8/i0.java:61-67`) |
