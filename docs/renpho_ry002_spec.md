# Renpho R-Y002 Smart Tape Measure Clean-Room BLE Protocol Specification

> **Scope:** Clean-room protocol documentation for the Renpho `R-Y002` Bluetooth smart body tape measure, verified via [`scripts/renpho_tape_proto.py`](../scripts/renpho_tape_proto.py) and live hardware captures.  
> **Privacy:** All addresses, identifiers, and measurement vectors in this document are synthetic/anonymized examples.

---

## 1. BLE Advertisement & GATT Services

- **Advertisement Signature:**
  - Local Name: `R-Y002`
  - Bluetooth SIG Company ID (Manufacturer Data): `0x1A10`
    - Example payload: `0008 0023 AABBCCDDEE11 01 05` (`12` bytes)
    - `[0:2]`: Manufacturer ID (`0x0008` → `"00008"`)
    - `[2:4]`: Device Type (`0x0023` = `35` → `"00035"`, `R-Y002` V2)
    - `[4:10]`: 6-byte device MAC address (`AA:BB:CC:DD:EE:11`), enabling deterministic matching on both Linux BlueZ and macOS CoreBluetooth
    - `[10]`: Hardware version (`0x01` → `1`)
    - `[11]`: Firmware version (`0x05` → `5` / `5.0`, since `0x180A` returns placeholder strings)
  - Advertised Service UUIDs: none (`[]` in advertisement; GATT services are discovered after connecting).

- **Standard Services:**
  - **Device Information Service (`0x180A`):** Exposes generic placeholder strings (`"Model Number"`, `"Serial Number"`, `"Firmware Revision"`, `"Hardware Revision"`, `"Software Revision"`, `"Manufacturer Name"`).
  - **Nordic DFU Service (`00001530-1212-efde-1523-785feabcd123`):** `0x1531` DFU Control Point, `0x1532` DFU Packet, `0x1534` DFU Version (`0001`).
  - **No Standard Battery Service (`0x180F`):** `0x2A19` is not present on `R-Y002`.

- **Renpho Tape Vendor Service (`00001a10-0000-1000-8000-00805f9b34fb`):**
  - **Write (`CHR_WRITE`):** `00001a11-0000-1000-8000-00805f9b34fb` (`write`)
  - **Notify (`CHR_NOTIFY`):** `00001a12-0000-1000-8000-00805f9b34fb` (`notify`)
  - No BLE SMP bonding is required; subscribing to `0x1A12` immediately streams notifications.

---

## 2. Packet Framing & Checksum

Every command and notification uses a big-endian `55 AA` frame:

```text
[0]     0x55
[1]     0xAA
[2]     cmd (uint8)
[3..4]  payload_len (uint16 big-endian)
[5..-1] payload (payload_len bytes)
[-1]    checksum = sum(bytes[0..-1]) & 0xFF
```

Because `0x55 + 0xAA = 0xFF`, `checksum` is simply the 8-bit sum of all preceding bytes (including the `55 AA` header).

---

## 3. Body Part Wire Mapping (`measurePart`)

| Code | Key | Label |
| --- | --- | --- |
| `0` | `none` | Unassigned / WHR |
| `1` | `neck` | Neck |
| `2` | `shoulder` | Shoulder |
| `3` | `right_arm` | Right Biceps |
| `4` | `left_arm` | Left Biceps |
| `5` | `chest` | Chest |
| `6` | `waist` | Waist |
| `7` | `abdomen` | Abdomen |
| `8` | `hip` | Hip |
| `9` | `right_thigh` | Right Thigh |
| `10` | `left_thigh` | Left Thigh |
| `11` | `right_calf` | Right Calf |
| `12` | `left_calf` | Left Calf |
| `13`–`18` | `custom_1`–`custom_6` | Custom Parts 1–6 |

*(Note: Right-side limbs precede left-side limbs on the wire: `3=right_arm`, `4=left_arm`, `9=right_thigh`, `10=left_thigh`, `11=right_calf`, `12=left_calf`. The `R-Y002` hardware 3D LED display only supports the 12 standard parts `1–12` and wraps from `12` back to `1`; `custom_1–6` (`13–18`) are app-side custom slots—the official app zeroes out those 6 bits in `0x93`, and sending only custom bits causes the tape to fall back to `waist` `0x000020`.)*

---

## 4. Notification Frames (`0x1A12`)

### 4.1 Live Measurement Frame (`cmd = 0x14`, 12-byte payload)

| Offset | Size | Field | Notes |
| --- | --- | --- | --- |
| `0..1` | `uint16` BE | `raw_value` | Scaled by `100.0` (`value = raw_value / 100.0`, e.g. `3684` → `36.84`) |
| `2` | `uint8` | `sub_tag` | Observed constant `0x3B` (`59`) |
| `3` | `uint8` | `measure_part` | Body part wire code (`1..18`, see Section 3) |
| `4` | `uint8` | `action` | `0` = live/idle, `1` = **Save** (single part), `2` = **Save All** |
| `5` | `uint8` | `unit` | Display/measurement unit flag |
| `6` | `uint8` | `mode` | Measurement mode (`0` = all parts/default, `1` = custom bitmask via `0x93`) |
| `7..9` | `uint24` BE | `collect_bits` | 24-bit collected-parts bitmask |
| `10` | `uint8` | `battery` | Reads `0x00` in normal operation (no `%` UI in vendor app; likely low-battery flag or unused) |
| `11` | `uint8` | `switch` | `0` = active, `1` = **power-off / sleep** (emitted right before disconnect) |

**Observed Button & State Behavior (Live Hardware):**
- **Save (`action=1`):** Emitted as a ~5-frame burst carrying the locked `raw_value` and `measure_part`, followed ~0.5 s later by `0x10` (`SWITCH_PART`) advancing to the next body part.
- **Save All (`action=2`):** Emitted as a ~5-frame burst when the Save All button is pressed, followed by `0x10` (`SWITCH_PART`) and returning to `action=0`.
  - **Driver Caveat:** In an `action=2` frame, `raw_value` may still hold the *previous* saved measurement rather than the current live pull. Drivers should treat `action=2` strictly as a session-commit trigger rather than recording its `raw_value` for the current `measure_part`.
- **Power Off (`switch=1`):** Emitted right before the tape drops the BLE connection.

### 4.2 Switch Body Part (`cmd = 0x10`, 1-byte payload)

- `payload[0]`: `measure_part` (`1..18`). Sent when the user cycles body parts on the tape or ~0.5 s after `action=1`.

### 4.3 Offline Status (`cmd = 0x17`, 2-byte payload)

- `payload[0]`: `offline_status` (`0` = no pending offline data, `1` = offline sessions waiting)
- `payload[1]`: `offline_count` (number of stored offline sessions)

### 4.4 Offline Session Record (`cmd = 0x96`, 4 packets per session)

Each stored session is transmitted across 4 sequential `0x96` notifications (`page = 3, 2, 1, 0`), where `payload[0] = page` and `payload[1] = rec_idx` (`1..offline_count`):

- **`page = 3` (14-byte payload):**
  - `[2..5]` (`uint32` BE): `elapsed_seconds_ago` (`measured_ts = now - elapsed_seconds_ago`)
  - `[6..7]`: `neck / 100.0`
  - `[8..9]`: `shoulder / 100.0`
  - `[10..11]`: `right_arm / 100.0`
  - `[12..13]`: `left_arm / 100.0`
- **`page = 2` (14-byte payload):**
  - `[2..3]`: `chest / 100.0`
  - `[4..5]`: `waist / 100.0`
  - `[6..7]`: `abdomen / 100.0`
  - `[8..9]`: `hip / 100.0`
  - `[10..11]`: `right_thigh / 100.0`
  - `[12..13]`: `left_thigh / 100.0`
- **`page = 1` (14-byte payload):**
  - `[2..3]`: `right_calf / 100.0`
  - `[4..5]`: `left_calf / 100.0`
  - `[6..13]`: `custom_1..custom_4 / 100.0`
- **`page = 0` (6-byte payload):**
  - `[2..5]`: `custom_5..custom_6 / 100.0`

Synthetic example (`page = 3`, `rec_idx = 1`, `elapsed_s = 60`, `36.00 / 45.00 / 32.00 / 32.00 cm`):
`55 aa 96 00 0e 03 01 00 00 00 3c 0e 10 11 94 0c 80 0c 80 be`

### 4.5 Online Sync (`cmd = 0x9A`, 14-byte payload)

- `payload[0]`: `page` (`1`, `0`)
- `payload[1]`: `data_status`
- `payload[2..13]`: 6 × `uint16` BE values (`/ 100.0`)

---

## 5. Control Commands (`0x1A11`)

| Command | Payload | Purpose |
| --- | --- | --- |
| `0x91` | `0x01` (`cm`) / `0x02` (`in`) | Defined in `CommandTape` but **unused by Renpho app & ignored by `R-Y002` V2 (`5.0`)** — display remains `cm`; app converts `cm / 2.54` in software |
| `0x92` | `0x00` / `0x01` | Defined in `CommandTape` (linear vs. circumference); **did not produce an ack or change `0x14.mode` on `R-Y002` V2 (`5.0`)** in live testing |
| `0x93` | `<mode:u8> <collect_mask:3B>` | Set mode (`0/1/2`) and 24-bit enabled-parts mask (`1 << (part_code - 1)`, e.g. `0x0000B0` = `chest \| waist \| hip`) |
| `0x95` | `0x00` | Offline status acknowledgment |
| `0x96` | `0xAA` (latest) or `<rec_idx - 1>` | Pull stored offline session (`page=3..0`) |
| `0x98` | `<page:u8> 0x3B <6 × uint16_be>` | Push body-part history (`page = 2, 1, 0`) to tape |
| `0x9A` | `0x01` | Init / request online part sync |

---

## 6. Offline vs. Online Storage Semantics

- **Disconnected (Offline):** Measurements taken while not connected over BLE are buffered in the tape's onboard memory and advertised via `0x17` (`status=1, count=N`) on the next connection. Sending `55 aa 96 00 01 aa 40` pulls the stored session (`page=3..0`), after which the tape clears the pending flag (`0x17 status=0 count=0`).
- **Connected (Online):** Measurements taken while connected stream live via `0x14` and `0x10` notifications and are **not** queued in onboard offline memory.

---

## 7. LocalVitals Integration Notes

1. **Deduplicating `0x14` Bursts:** Both `action=1` (Save) and `action=2` (Save All) repeat ~5 times per button press; debounce by `(measure_part, action)` or edge-trigger on `0 → 1` / `0 → 2`.
2. **Custom Body-Part Ordering via Single-Bit `0x93`:** Although the tape has no "jump to part" opcode, sending `0x93` (`mode=1`) with a single-bit mask (`1 << (part_code - 1)`) immediately switches the tape's 3D LED indicator to that exact part. After each `action=1` (Save), LocalVitals can push the next desired part's single-bit mask so users can measure in any order (e.g., clockwise/counterclockwise or left-then-right) while keeping the tape's LED and app UI 100% in sync.
3. **App-Side Custom Parts (`custom_1–6`):** Because the tape has no LEDs for custom parts, users select custom parts (e.g., *Forearm*, *Wrist*, *Ankle*) in the LocalVitals UI; the driver captures the live `val` / `action=1` from `0x14` and binds it to the active app-side custom slot.
4. **Online-Only Live Capture (Per-Profile Attribution):** Because `R-Y002` has no onboard user slots, LocalVitals uses **online live recording** (`CaptureSession` scoped to the active `user_id`) rather than auto-importing unattributed `0x17` / `0x96` offline records. This guarantees deterministic multi-user attribution alongside custom `0x93` ordering and app-side custom parts.
5. **Clean Disconnect:** Treat `switch=1` in `0x14` as an imminent graceful power-off.
