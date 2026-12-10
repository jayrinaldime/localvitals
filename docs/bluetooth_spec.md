# QWatch Pro / HK13 Watch Bluetooth (BLE) Protocol Specification

> **Source APK:** [`src_apk/QWatch+Pro_1.0.3.61_APKPure.apk`](../src_apk/QWatch+Pro_1.0.3.61_APKPure.apk) (`com.qcwireless.qcwatch`, v1.0.3.61, `versionCode 237`)
> **Decompiled Source Root:** [`src_apk/decompiled/sources/`](../src_apk/decompiled/sources/)
> **Target Watch:** `HK13_XXXX` (`AA:BB:CC:DD:EE:FF`)
> **Protocol Family:** Oudmon / QCWireless BLE SDK (16-byte fixed command channel + `0xBC` BigData channel)

---

## 1. GATT Services & Characteristics

All core UUIDs are defined in [`O6/b.java`](../src_apk/decompiled/sources/O6/b.java#L9-L46), [`O6/n.java`](../src_apk/decompiled/sources/O6/n.java#L32-L58), and [`O6/d.java`](../src_apk/decompiled/sources/O6/d.java#L15-L47).

| Channel / Purpose | Service UUID | Write Characteristic | Notify / Read Characteristic |
| --- | --- | --- | --- |
| **Primary Command Channel** (16-byte packets) | `6e40fff0-b5a3-f393-e0a9-e50e24dcca9e` | `6e400002-b5a3-f393-e0a9-e50e24dcca9e` | `6e400003-b5a3-f393-e0a9-e50e24dcca9e` (Notify) |
| **BigData / Bulk Sync / OTA / Watchfaces** (`0xBC` packets) | `de5bf728-d711-4e47-af26-65e3012a5dc7` | `de5bf72a-d711-4e47-af26-65e3012a5dc7` | `de5bf729-d711-4e47-af26-65e3012a5dc7` (Notify) |
| **Device Information Service (DIS)** | `0000180a-0000-1000-8000-00805f9b34fb` | — | `00002a26` (Firmware Rev), `00002a27` (Hardware Rev), `00002a28` (Software Rev) |
| **CCCD Descriptor** (enable notifications) | — | `00002902-0000-1000-8000-00805f9b34fb` (`0x01 0x00`) | — |

### Optional Classic Bluetooth (SPP)
For watches with Bluetooth calling or local audio playback ([`J6/f.java`](../src_apk/decompiled/sources/J6/f.java#L243-L263), [`L6/e.java`](../src_apk/decompiled/sources/L6/e.java#L9)):
- **Standard SPP:** `00001101-0000-1000-8000-00805f9b34fb`
- **Realtek Vendor SPP:** `6a24eeab-4b65-4693-986b-3c26c352264f`

---

## 2. Connection & Initialization Handshake

Implemented in [`J6/c.java`](../src_apk/decompiled/sources/J6/c.java#L134-L172), [`J6/a.java`](../src_apk/decompiled/sources/J6/a.java#L155-L252), and [`J6/f.java`](../src_apk/decompiled/sources/J6/f.java#L291-L299).

1. **Connect LE:** Connect to MAC `AA:BB:CC:DD:EE:FF` with `TRANSPORT_LE` (`autoConnect = false`).
2. **Discover Services:** Wait ~500 ms after connection, then run GATT service discovery.
3. **Enable Notifications:** Write `0x01 0x00` to CCCD (`0x2902`) on:
   - `6e400003-b5a3-f393-e0a9-e50e24dcca9e` (Primary Command responses & device push events)
   - `de5bf729-d711-4e47-af26-65e3012a5dc7` (BigData responses — Sleep, SpO2, Manual HR, ECG, etc.)
4. **Read Device Info:** Read `0x2A26` (Firmware Revision) and `0x2A27` (Hardware Revision) under `0x180A`.
5. **Initial Commands:**
   - Sync time (`0x01`)
   - Query battery (`0x03`)
   - Query watch capabilities (`0x3C`) — the app uses this bitmask to decide which features `HK13_XXXX` supports (there is no hardcoded `HK13` branch in the APK).

> **Important:** History reads are **non-destructive**. Querying the watch does **not** delete data on the watch; the watch keeps a rolling on-device history buffer (typically 7 days) indexed by `dayOffset`.

---

## 3. Packet Framing & Checksums

### 3.1 Primary Channel: 16-Byte Fixed Frame
Built by [`V6/b.java`](../src_apk/decompiled/sources/V6/b.java#L13-L32) and validated on receive by [`J6/j.java`](../src_apk/decompiled/sources/J6/j.java#L361-L415).

```text
Byte:   [ 0 ]     [ 1 .. 14 ]           [ 15 ]
Field:  CMD       PAYLOAD (14 bytes)    CHECKSUM
```

- **`CMD` (`byte[0]`):**
  - Request: 7-bit command ID (`0x00..0x7F`, except factory reset `0xFF`).
  - Response: `cmd_id = byte[0] & 0x7F`; `error_flag = byte[0] & 0x80` (`0` = OK, `0x80` = error/unsupported).
- **`PAYLOAD` (`byte[1..14]`):** Up to 14 bytes, zero-padded to length 14.
- **`CHECKSUM` (`byte[15]`):** `sum(byte[0..14]) & 0xFF`.

```python
def build_16b_cmd(cmd_id: int, payload: bytes = b"") -> bytes:
    buf = bytearray(16)
    buf[0] = cmd_id & 0xFF
    buf[1:1 + len(payload)] = payload[:14]
    buf[15] = sum(buf[:15]) & 0xFF
    return bytes(buf)
```

### 3.2 BigData Channel: `0xBC` Variable-Length Frame
Built by [`O6/n.java`](../src_apk/decompiled/sources/O6/n.java#L60-L73) and [`O6/d.java`](../src_apk/decompiled/sources/O6/d.java#L49-L62). CRC-16 is implemented in [`C3/c.java`](../src_apk/decompiled/sources/C3/c.java#L491-L503).

```text
Byte:   [ 0 ]   [ 1 ]   [ 2..3 ]         [ 4..5 ]        [ 6 .. 6+LEN-1 ]
Field:  0xBC    CMD     LEN (uint16 LE)  CRC16 (u16 LE)  PAYLOAD (LEN bytes)
```

- **Header:** `0xBC` (`-68` signed).
- **`CMD` (`byte[1]`):** BigData command ID.
- **`LEN` (`byte[2..3]`):** Little-endian unsigned 16-bit payload length.
- **`CRC16` (`byte[4..5]`):** Standard **CRC-16/MODBUS** (`init=0xFFFF`, `poly=0xA001`, reflected) over `PAYLOAD` only; `0xFFFF` if `LEN == 0`.
- **Fragmentation:** Split into chunks of `MTU - 3` (minimum 20 bytes, see [`O6/g.java`](../src_apk/decompiled/sources/O6/g.java#L149-L151)) and written sequentially to `de5bf72a`. Incoming chunks on `de5bf729` are reassembled until `6 + LEN` bytes are received.

```python
def crc16_modbus(data: bytes) -> int:
    if not data:
        return 0xFFFF
    crc = 0xFFFF
    for b in data:
        crc ^= b
        for _ in range(8):
            crc = (crc >> 1) ^ 0xA001 if (crc & 1) else (crc >> 1)
    return crc & 0xFFFF

def build_bigdata_cmd(cmd_id: int, payload: bytes = b"") -> bytes:
    length = len(payload)
    crc = crc16_modbus(payload)
    return bytes([0xBC, cmd_id & 0xFF]) + length.to_bytes(2, "little") + crc.to_bytes(2, "little") + payload
```

### 3.3 BCD Helper
Several commands (`0x01`, `0x23`, `0x43`, `0x44`, `0x69`) encode decimal integers as **BCD** ([`a/AbstractC0408a.java`](../src_apk/decompiled/sources/a/AbstractC0408a.java#L194-L196)):
- `to_bcd(n) = ((n // 10) << 4) | (n % 10)` (e.g., `25` → `0x25`).
- `from_bcd(b) = ((b >> 4) * 10) + (b & 0x0F)`.

---

## 4. Primary Channel (16-Byte) Command Reference

Complete response factory mapping is in [`Bf/l.java`](../src_apk/decompiled/sources/Bf/l.java#L358-L543).

### 4.1 System, Device Info & Settings

| Cmd (Hex / Dec) | Feature | Request Payload (`byte[1..14]`) | Response Payload (`byte[1..14]`) | Source Reference |
| --- | --- | --- | --- | --- |
| `0x01` (1) | **Set Time & Language** | `[BCD(YY), BCD(MM), BCD(DD), BCD(hh), BCD(mm), BCD(ss), langId, tzByte]`<br>`YY = year % 2000`; `langId`: `0=zh_CN, 1=en, 12=ja, 13=ko`; `tzByte = int(((tzHours + 24) % 24) * 2 + 1)` | Ack (`X6/M.java`) | [`V6/p.java`](../src_apk/decompiled/sources/V6/p.java#L19-L83) |
| `0x02` (2) | **Remote Camera Control** | `[action]` (`4` = enter camera, `6` = exit camera) | Ack (`X6/C0392i.java`) | [`V6/d.java`](../src_apk/decompiled/sources/V6/d.java), [`CameraActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/camera/CameraActivity.java#L86-L156) |
| `0x50` (80) | **Find Device (Long Vibrate)** | `[0x55, 0xAA]` (`85, -86`) — fire-and-forget; **long continuous vibration** then auto-stops (verified live on `HK13_XXXX`) | None required | [`x8/m.java`](../src_apk/decompiled/sources/x8/m.java#L37-L39), [`V6/g.java`](../src_apk/decompiled/sources/V6/g.java#L22-L23) |
| `0x51` (81) | **Social "Poke" / Ring Notify** | `[0x01]` — sent on social poke (`通知戒指`); untested on `HK13_XXXX` | None / optional | [`MainActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/activity/MainActivity.java#L455-L458), [`V6/g.java`](../src_apk/decompiled/sources/V6/g.java#L24-L25) |
| `0x03` (3) | **Read Battery** | Empty | `b[0]`: battery % (`0–100`)<br>`b[1]`: charging (`1` = charging, `0` = not) | [`X6/C0387d.java`](../src_apk/decompiled/sources/X6/C0387d.java#L16-L34) |
| `0x05` (5) | **Wrist-Raise Wake** | `[1]` read / `[2, enable, ...]` write | `b[1] == 1` enabled | [`X6/A.java`](../src_apk/decompiled/sources/X6/A.java#L10-L14) |
| `0x06` (6) | **Do Not Disturb (DND)** | `[1]` read / `[2, enable, startH, startM, endH, endM, ...]` | `b[1]` enabled, `b[2..5]` start/end HH:MM, `b[6]` flag | [`X6/C0400q.java`](../src_apk/decompiled/sources/X6/C0400q.java#L20-L29) |
| `0x0A` (10) | **Time Format (12/24h) & Units** | Read: `[1]`<br>Write: `[2, format, unit]` (`format`: `0=24h, 1=12h`) | `b[1]` action, `b[2]` format, etc. | [`V6/a.java`](../src_apk/decompiled/sources/V6/a.java#L28-L32), [`X6/T.java`](../src_apk/decompiled/sources/X6/T.java) |
| `0x19` (25) | **Sedentary / Reminder Settings** | Read/Write reminder config | Reminder state | [`V6/f.java`](../src_apk/decompiled/sources/V6/f.java#L9), [`X6/C0393j.java`](../src_apk/decompiled/sources/X6/C0393j.java) |
| `0x1A` (26) | **Weather Push** | `[dayIndex, ...]` | Weather ack | [`O6/a.java`](../src_apk/decompiled/sources/O6/a.java#L90-L92), [`X6/Y.java`](../src_apk/decompiled/sources/X6/Y.java) |
| `0x1F` (31) | **Screen Timeout & Display** | Read/Write display config | Screen time, brightness, etc. | [`V6/f.java`](../src_apk/decompiled/sources/V6/f.java#L12), [`X6/C0399p.java`](../src_apk/decompiled/sources/X6/C0399p.java) |
| `0x23` (35) | **Set Alarm** | `[index(0-4), enable(0-2), BCD(hh), BCD(mm), d0..d6]` | Ack | [`V6/n.java`](../src_apk/decompiled/sources/V6/n.java#L89-L102) |
| `0x24` / `0x28` (36 / 40) | **Read Alarm** | Alarm index | `b[0]` index, `b[1]` enable, `BCD(b[2]):BCD(b[3])`, `b[4..10]` weekday flags | [`X6/E.java`](../src_apk/decompiled/sources/X6/E.java#L11-L18) |
| `0x3C` (60) | **Query Supported Functions** | Empty | **Capability bitmask** (see Section 5) | [`X6/C0396m.java`](../src_apk/decompiled/sources/X6/C0396m.java#L131-L207) |
| `0x72` (114) | **Notification Push (Brief Vibrate / App Msg)** | `[msg_type, total_pkts, seq_1based, utf8[:11]]` (`msg_type=0x05` generic app, `seq` is 1-indexed `1..total_pkts`) — **single brief/minor vibration** (verified live on `HK13_XXXX`) | Ack (`72 00 ... 72`) | [`V6/n.java`](../src_apk/decompiled/sources/V6/n.java#L108-L117), [`i9/AbstractC1190d.java`](../src_apk/decompiled/sources/i9/AbstractC1190d.java#L155-L185), [`X6/N.java`](../src_apk/decompiled/sources/X6/N.java) |
| `0x73` (115) / `0x78` (120) | **Device Push Events** | *(Unsolicited from watch)* | `b[0]` event subtype (e.g. `12` = battery/charging update, live sensor pushes, watch-side actions) | [`J6/j.java`](../src_apk/decompiled/sources/J6/j.java#L541-L575), [`X6/C0395l.java`](../src_apk/decompiled/sources/X6/C0395l.java) |
| `0xFF` (-1) | **Factory Reset** | Empty *(destructive — wipes watch!)* | — | [`O6/a.java`](../src_apk/decompiled/sources/O6/a.java#L240-L258) |

---

### 4.2 Health History & Sensor Configuration Commands

| Cmd (Hex / Dec) | Feature | Request Payload (`byte[1..14]`) | Response Format | Source Reference |
| --- | --- | --- | --- | --- |
| `0x15` (21) | **Heart Rate History (5-min)** | `[u32_LE(unix_timestamp_local)]` (midnight of target day + tz offset) | **Multi-packet** (288 bytes = 24h × 12/hr):<br>• `b[0]==0xFF`: no data / end.<br>• `b[0]==0x00`: `b[1]=totalPackets`, `b[2]=intervalMin` (default `5`).<br>• `b[0]==0x01`: `b[1..4]=u32_LE(timestamp)`, `b[5..13]=first 9 HR bytes`.<br>• `b[0]>=0x02`: `b[1..13]=next 13 HR bytes` per packet until `b[0] == totalPackets - 1`. | [`V6/n.java`](../src_apk/decompiled/sources/V6/n.java#L45-L49), [`X6/H.java`](../src_apk/decompiled/sources/X6/H.java#L29-L93), [`e8/S0.java`](../src_apk/decompiled/sources/e8/S0.java#L266-L285) |
| `0x16` (22) | **Continuous HR Config** | Read: `[1]`<br>Write: `[2, enable(0/1), intervalMin]` | `b[1]==1` enabled, `b[2]` interval (minutes) | [`X6/C0403u.java`](../src_apk/decompiled/sources/X6/C0403u.java#L31-L39) |
| `0x36` (54) | **Stress Monitoring Config** | Read: `[1]` / Write: `[2, enable]` | `b[1]==1` enabled | [`X6/D.java`](../src_apk/decompiled/sources/X6/D.java#L10-L12) |
| `0x37` (55) | **Stress History (30-min)** | `[dayOffset]` (`0` = today, `1..6` = past days) | **Multi-packet** (`0–100` stress values):<br>• `b[0]==0xFF`: no data / end.<br>• `b[0]==0x00`: `b[1]=totalPackets`, `b[2]=intervalMin` (default `30`).<br>• `b[0]==0x01`: `b[1]=dayOffset`, `b[2..13]=first 12 stress bytes`.<br>• `b[0]>=0x02`: `b[1..13]=next 13 stress bytes` until `b[0] == totalPackets - 1`. | [`V6/a.java`](../src_apk/decompiled/sources/V6/a.java#L65-L68), [`X6/C.java`](../src_apk/decompiled/sources/X6/C.java#L30-L66) |
| `0x38` (56) | **HRV Monitoring Config** | Read: `[1]`<br>Write: `[2, enable(0/1)]` or `[2, enable, sub, interval]` | `b[1]==1` enabled, `b[2]!=0` flag, `b[3]` interval (default `30` min) | [`V6/a.java`](../src_apk/decompiled/sources/V6/a.java#L115-L143), [`X6/C0402t.java`](../src_apk/decompiled/sources/X6/C0402t.java#L17-L29) |
| `0x39` (57) | **HRV History (30-min)** | `[dayOffset]` (`0` = today, `1..6` = past days) | **Multi-packet** (HRV in ms):<br>• `b[0]==0xFF`: no data / end.<br>• `b[0]==0x00`: `b[1]=totalPackets`, `b[2]=intervalMin` (default `30`).<br>• `b[0]==0x01`: `b[1]=dayOffset`, `b[2..13]=first 12 HRV bytes`.<br>• `b[0]>=0x02`: `b[1..13]=next 13 HRV bytes` until `b[0] == totalPackets - 1`. | [`V6/a.java`](../src_apk/decompiled/sources/V6/a.java#L58-L76), [`X6/C0401s.java`](../src_apk/decompiled/sources/X6/C0401s.java#L29-L65) |
| `0x43` (67) | **Daily Step / Calorie / Distance Details (15-min)** | `[dayOffset(0-29), 0x0F, 0x00, 0x5F, 0x01]` | **Multi-packet:**<br>• `b[0]==0xFF`: empty.<br>• `b[0]==0xF0`: header (`b[2]==1` → calories × 10).<br>• Data packets: `BCD(YY, MM, DD)` at `b[0..2]`, `b[3]=slotIndex(0..95)`, `b[4]=pktIdx`, `b[5]=totalPkts`, `b[6..7]=calories (u16 LE)`, `b[8..9]=steps (u16 LE)`, `b[10..11]=distance_m (u16 LE)`. | [`V6/n.java`](../src_apk/decompiled/sources/V6/n.java#L65-L71), [`X6/G.java`](../src_apk/decompiled/sources/X6/G.java#L19-L54) |
| `0x44` (68) | **Legacy Sleep Details (15-min)** | `[dayOffset(0-29), 0x0F, 0x00, 0x5F]` | **Multi-packet:** `b[0]==0xFF` empty, `b[0]==0xF0` header, then 15-min motion epochs. App classifies `<= 50` as Deep Sleep and `> 50` as Light Sleep. *(Newer watches use BigData `0x27` instead.)* | [`V6/n.java`](../src_apk/decompiled/sources/V6/n.java#L75-L85), [`X6/K.java`](../src_apk/decompiled/sources/X6/K.java), [`e8/H1.java`](../src_apk/decompiled/sources/e8/H1.java#L245-L355) |
| `0x48` (72) | **Today's Total Steps / Cal / Dist** | Empty | `b[0..2]` total steps (u24 BE), `b[3..5]` running steps, `b[6..8]` calories, `b[9..11]` distance, `b[12..13]` active minutes × 60 | [`X6/U.java`](../src_apk/decompiled/sources/X6/U.java#L13-L29) |
| `0x69` (105) | **Start Real-Time Measurement** | `[type, param]`<br>`param = 0x00` if `type < 3`, else `BCD(25) = 0x25` | Streamed responses (`X6/Q.java`):<br>`b[0]=type`, `b[1]=errorCode` (`0`=OK), `b[2]=primaryValue` (HR/SpO2/HRV/Stress), `b[3]=sbp`, `b[4]=dbp` | [`V6/q.java`](../src_apk/decompiled/sources/V6/q.java#L16-L27), [`X6/Q.java`](../src_apk/decompiled/sources/X6/Q.java#L23-L42) |
| `0x6A` (106) | **Stop Real-Time Measurement** | `[type, 0x00, 0x00]` | Final summary (`X6/S.java`): `b[0]=type`, `b[1]=status`, `b[2]=value`, `b[3]=sbp`, `b[4]=dbp` | [`V6/n.java`](../src_apk/decompiled/sources/V6/n.java#L39-L43), [`X6/S.java`](../src_apk/decompiled/sources/X6/S.java#L23-L33) |
| `0x77` (119) | **App-Controlled Workout (Sport)** | `[action, sportType]`<br>`action`: `1=Start, 2=Pause, 3=Resume, 4=Stop` (e.g. `sportType`: `7`=Running, `10`=Workout, `24`=Indoor Cycling, `26`=Elliptical, `27`=Rowing) | Ack (`X6/C0385b.java`); triggers continuous live `0x78` workout telemetry pushes | [`V6/a.java`](../src_apk/decompiled/sources/V6/a.java#L10-L13), [`SportRunningActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/sport/SportRunningActivity.java#L319-L471) |
| `0x78` (120) | **Live Workout Telemetry Push** *(watch → phone)* | *(Unsolicited notification while `0x77` workout is active)* | 14-byte payload (`b[0..13]`, multi-byte ints are **big-endian** via `AbstractC0408a.b`):<br>• `b[0]`: `sportType` (`u8`)<br>• `b[1]`: `status` (`1`=Running, `2`=Paused, `3`=Rejected/Ended, `4`=Stop Req, `5`=Resumed)<br>• `b[2..3]`: `duration_sec` (`u16 BE`)<br>• `b[4]`: `heart_rate_bpm` (`u8`)<br>• `b[5..7]`: `steps` (`u24 BE`)<br>• `b[8..10]`: `distance_m` (`u24 BE`)<br>• `b[11..13]`: `calories_cal` (`u24 BE`, divide by `1000` for `kcal`) | [`Ea/i.java`](../src_apk/decompiled/sources/Ea/i.java#L23-L36), [`A0/U.java`](../src_apk/decompiled/sources/A0/U.java#L416-L496), [`AbstractC0408a.java`](../src_apk/decompiled/sources/a/AbstractC0408a.java#L79-L86) |

### 4.3 Real-Time Measurement `type` Codes (`0x69` / `0x6A`)

| `type` | Metric | `param` (`byte[2]`) | Notes | Source Reference |
| --- | --- | --- | --- | --- |
| `1` (`0x01`) | **Heart Rate** | `0x00` | Watch streams BPM in `b[2]` | [`HeartActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/heart/HeartActivity.java#L586) |
| `2` (`0x02`) | **Blood Pressure** | `0x00` | Watch returns SBP/DBP in `b[3]` / `b[4]` | [`BloodPressureActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/bp/BloodPressureActivity.java#L335) |
| `3` (`0x03`) | **Blood Oxygen (SpO2)** | `0x25` | Real watch SpO2 % in `b[2]` | [`BloodOxygenActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/bloodoxgen/BloodOxygenActivity.java#L509) |
| `5` (`0x05`) | **One-Key Measurement** | `0x25` | **Watch only returns HR (`b[2]`) + SBP/DBP (`b[3..4]`).** QWatch Pro randomly fabricates SpO2 (`{96..99}`) and Fatigue in software! | [`ma/C1506a.java`](../src_apk/decompiled/sources/ma/C1506a.java#L133-L315) |
| `8` (`0x08`) | **Stress (`Pressure`)** | `0x25` | Watch streams Stress (`0–100`) in `b[2]` | [`qa/d.java`](../src_apk/decompiled/sources/qa/d.java#L615) |
| `9` (`0x09`) | **Blood Sugar** | `0x25` | Watch streams estimated value | [`BloodSugarActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/bloodsugar/BloodSugarActivity.java#L379) |
| `10` (`0x0A`) | **HRV** | `0x25` | Watch streams HRV (ms) in `b[2]` | [`HrvActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/heart/HrvActivity.java#L388) |
| `11` (`0x0B`) | **Temperature** | `0x25` | Watch streams skin temperature | [`TemperatureActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/temperature/TemperatureActivity.java#L442) |

---

## 5. Device Capability Bitmask (`0x3C`)

Send `build_16b_cmd(0x3C)` to discover what `HK13_XXXX` supports. Parsed by [`X6/C0396m.java`](../src_apk/decompiled/sources/X6/C0396m.java#L131-L207) and logged in [`db/C0783g.java`](../src_apk/decompiled/sources/db/C0783g.java#L288-L297) (offsets below are relative to payload `bArr = packet[1..14]`):

| Payload Byte | Bit Mask | Capability Flag |
| --- | --- | --- |
| `b[1]` | `0x02` | `f8374b` (overridden by `b[5] & 0x80` if `b[5] != 0`) |
| `b[1]` | `0x10` | `f8375c` |
| `b[1]` | `0x40` | `deviceNoScreen` (screenless band/ring mode) |
| `b[3]` | `0x04` | `supportLongSit` (sedentary reminder) |
| `b[3]` | `0x08` | `supportDrink` (drink water reminder) |
| `b[3]` | `0x20` | `supportNotification` |
| `b[6]` | `0x04` | `notSupportTakePhoto` |
| `b[6]` | `0x40` | `supportAlarm` |
| `b[6]` | `0x80` | `supportDoNotDisturb` |
| `b[7]` | `0x02` | `supportCallReminder` |
| `b[8]` | `0x10` | `hideMessageNotification` |
| `b[10]` | `0x10` | `earStud` |
| `b[11]` | `0x0E >> 1` | `f8360C` (3-bit device type/sub-capability) |

---

## 6. BigData (`0xBC`) Channel Command Reference

All commands use the `de5bf728` service (`de5bf72a` write, `de5bf729` notify) and `0xBC` framing (`O6/n.java`).

| BigData Cmd (Hex / Dec) | Feature | Request Payload | Response Payload Format | Source Reference |
| --- | --- | --- | --- | --- |
| `0x27` (39) | **New Sleep Protocol** | `[dayFlag, 0x01]` (`dayFlag`: `0x00`=today, `0xFF`=all days) | Concatenated day blocks; each block has header (`dayOffset`, `len`, `startMin`, `endMin`) followed by `(stage, durationMin)` pairs. Raw wire stage codes (`e8/H1.java:m9651f`): `0`/`1`=gap, `2`=Light, `3`=Deep, `4`=REM, `5`=Awake. | [`e8/H1.java`](../src_apk/decompiled/sources/e8/H1.java#L597-L618), [`O6/n.java`](../src_apk/decompiled/sources/O6/n.java#L128-L168) |
| `0x3E` (62) | **Nap Sleep Data** | Triggered alongside `0x27` | Same block format as `0x27`, with stage `0` = awake gap, non-zero = nap segment duration (min). | [`O6/n.java`](../src_apk/decompiled/sources/O6/n.java#L170-L250) |
| `0x28` (40) | **Manual Heart Rate Sync** | `[0x00]` (today) or `[0xFF]` (all days) | List of manual HR measurements `(timestamp, bpm)`. | [`e8/S0.java`](../src_apk/decompiled/sources/e8/S0.java#L252-L264) |
| `0x75` (117) | **Interval Heart Rate Sync** | `[dayOffset, subIndex]` | High-res / configurable interval HR array for `dayOffset`. | [`O6/n.java`](../src_apk/decompiled/sources/O6/n.java#L371-L375), [`e8/S0.java`](../src_apk/decompiled/sources/e8/S0.java#L280-L283) |
| `0x2A` (42) | **Hourly Blood Oxygen (SpO2)** | `[dayOffset]` (`0x00`=today, `0xFF`=all) | `N × 49`-byte day records: `rec[0] = dayOffset`, followed by 24 hourly pairs `(maxSpO2, minSpO2)` (`odd index = max`, `even index = min`). | [`e8/B.java`](../src_apk/decompiled/sources/e8/B.java#L202-L315) |
| `0x49` (73) | **Manual Blood Oxygen History** | `[0x00]` (today) or `[0xFF]` (all) | Timestamped manual SpO2 readings. | [`e8/C0875w.java`](../src_apk/decompiled/sources/e8/C0875w.java#L65-L73) |
| `0x47` (71) | **Continuous Blood Sugar** | `[dayOffset]` | Hourly min/max values (scaled ×10, divide by `10.0`). | [`e8/Y.java`](../src_apk/decompiled/sources/e8/Y.java#L97-L120) |
| `0x29` (41) / `0x2D` (45) | **Contacts Sync** | Length-prefixed UTF-8 name (≤32B) + phone (≤18B) | Ack (`0x2D` for ≤20 contacts; `0x29` chunked for >20) | [`G8/b.java`](../src_apk/decompiled/sources/G8/b.java#L166-L207) |
| `0x2F` (47) | **E-Card / QR Code** | `[1, index]` read / `[2, index, len, utf8...]` write | Card content | [`CardActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/more/ecard/CardActivity.java#L92) |
| `0x4C` (76) | **Quick SMS Replies** | `[1]` read / write UTF-16LE strings | 4 quick-reply strings | [`QuickSmsActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/quicksms/QuickSmsActivity.java#L93), [`O6/n.java`](../src_apk/decompiled/sources/O6/n.java#L252-L275) |
| `0x78` (120) | **ECG Streaming** | `[1, mode, duration_u16_LE]` | Real-time ECG waveform packets | [`O6/n.java`](../src_apk/decompiled/sources/O6/n.java#L363-L369), [`EcgActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/ecg/EcgActivity.java#L3375) |
| `0x91` (-111) | **Wi-Fi Voice Recording Transfer** | `[subCmd]` | File count or SoftAP SSID/IP/port for HTTP transfer | [`O6/n.java`](../src_apk/decompiled/sources/O6/n.java#L333-L342), [`O6/k.java`](../src_apk/decompiled/sources/O6/k.java#L81-L218) |
| `0x02` / `0x03` | **OTA / DFU Firmware Update** | `0x02`: `[1, u32_LE(size), u16_LE(crc16), u16_LE(sum16)]`<br>`0x03`: `[u16_LE(seq+1), chunk...]` | Chunk acks | [`O6/d.java`](../src_apk/decompiled/sources/O6/d.java#L172-L220) |

---

## 7. Quick-Start Hex Examples (Ready to Send to `HK13_XXXX`)

All 16-byte examples below are written to `6e400002-b5a3-f393-e0a9-e50e24dcca9e` with notifications enabled on `6e400003-b5a3-f393-e0a9-e50e24dcca9e`:

| Action | Exact 16-Byte Hex Packet |
| --- | --- |
| **Read Battery (`0x03`)** | `03 00 00 00 00 00 00 00 00 00 00 00 00 00 00 03` |
| **Find Device / Long Continuous Vibrate (`0x50`)** | `50 55 AA 00 00 00 00 00 00 00 00 00 00 00 00 4F` |
| **Notification Push / Brief Single Vibrate (`0x72`, `"Test"`)** | `72 05 01 01 54 65 73 74 00 00 00 00 00 00 00 19` |
| **Query Watch Capabilities (`0x3C`)** | `3C 00 00 00 00 00 00 00 00 00 00 00 00 00 00 3C` |
| **Read Today's Total Steps (`0x48`)** | `48 00 00 00 00 00 00 00 00 00 00 00 00 00 00 48` |
| **Read Today's 15-min Step Details (`0x43`)** | `43 00 0F 00 5F 01 00 00 00 00 00 00 00 00 00 B2` |
| **Read Today's Stress History (`0x37`, day 0)** | `37 00 00 00 00 00 00 00 00 00 00 00 00 00 00 37` |
| **Read Today's HRV History (`0x39`, day 0)** | `39 00 00 00 00 00 00 00 00 00 00 00 00 00 00 39` |
| **Start Live Heart Rate (`0x69`, type=1)** | `69 01 00 00 00 00 00 00 00 00 00 00 00 00 00 6A` |
| **Stop Live Heart Rate (`0x6A`, type=1)** | `6A 01 00 00 00 00 00 00 00 00 00 00 00 00 00 6B` |
| **Start Live SpO2 (`0x69`, type=3)** | `69 03 25 00 00 00 00 00 00 00 00 00 00 00 00 91` |
| **Stop Live SpO2 (`0x6A`, type=3)** | `6A 03 00 00 00 00 00 00 00 00 00 00 00 00 00 6D` |
| **Start Live Stress (`0x69`, type=8)** | `69 08 25 00 00 00 00 00 00 00 00 00 00 00 00 96` |
| **Start Live HRV (`0x69`, type=10)** | `69 0A 25 00 00 00 00 00 00 00 00 00 00 00 00 98` |

BigData examples written to `de5bf72a-d711-4e47-af26-65e3012a5dc7` (notifications on `de5bf729-d711-4e47-af26-65e3012a5dc7`):

| Action | Exact `0xBC` Hex Packet |
| --- | --- |
| **Read All Sleep (`0x27`, payload `FF 01`)** | `BC 27 02 00 81 80 FF 01` |
| **Read Today Hourly SpO2 (`0x2A`, payload `00`)** | `BC 2A 01 00 BF 40 00` |
| **Read All Manual SpO2 (`0x49`, payload `FF`)** | `BC 49 01 00 FF 00 FF` |

---

## 8. Phone-Side Computed Metrics (Not Sent by Watch)

1. **Energy Score (`BodyBattery`, `1–100`):** Computed entirely on the phone in [`D9/J.java`](../src_apk/decompiled/sources/D9/J.java) and [`D9/C0116l.java`](../src_apk/decompiled/sources/D9/C0116l.java) across 288 five-minute buckets/day by combining Sleep, HR, HRV, Stress, Steps, Calories, Sport, SpO2, and Temperature.
2. **One-Key Measurement SpO2 & Fatigue:** Computed/fabricated on the phone in [`ma/C1506a.java`](../src_apk/decompiled/sources/ma/C1506a.java#L268-L315) using `Random()` — do **not** use `0x69(type=5)` if you want real SpO2; use standalone `0x69(type=3)` or BigData `0x2A`/`0x49` instead.
