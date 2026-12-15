# Omron KRD-703T / HBF-702T Clean-Room BLE Protocol Specification

> **Scope:** Clean-room protocol documentation for the Omron `KRD-703T` / `HBF-702T` Wellness Link Protocol (WLP) smart body composition scale, verified via [`scripts/omron_scale_proto.py`](../scripts/omron_scale_proto.py) and implemented in [`core/src/core/ble/scales/omron_wlp.py`](../core/src/core/ble/scales/omron_wlp.py).  
> **Privacy:** All addresses, keys, and measurement vectors in this document are synthetic/anonymized examples.

---

## 1. BLE Advertisement & GATT Services

- **Advertisement Signature:**
  - Local Name pattern: `BLESmart_<group><model><mac>`
  - Bluetooth SIG Company ID: `0x020E` (Omron Healthcare)
  - Advertised Service UUID: `0000181d-0000-1000-8000-00805f9b34fb` (Weight Scale)
  - Standby behavior: The scale continues low-power BLE standby advertisements even when all slot unread counts are `0x00`, and accepts bonded WLP connections while its display is off.

- **Standard Services:**
  - **Battery Service (`0x180F`):** `0x2A19` Battery Level (`uint8`, `0..100%`)
  - **Device Information Service (`0x180A`):** `0x2A29` Manufacturer, `0x2A24` Model, `0x2A26` Firmware Rev, `0x2A27` Hardware Rev, `0x2A28` Software Rev

- **Omron WLP Service (`ecbe3980-c9a2-11e1-b1bd-0002a5d5c51b`):**
  - **Unlock / Key Programming (`CHR_UNLOCK`):** `b305b680-aee7-11e1-a730-0002a5d5c51b` (Write + Notify)
  - **TX Channels (`CHR_TX[0..3]`, 16-byte chunks):**
    - `db5b55e0-aee7-11e1-965e-0002a5d5c51b`
    - `e0b8a060-aee7-11e1-92f4-0002a5d5c51b`
    - `0ae12b00-aee8-11e1-a192-0002a5d5c51b`
    - `10e1ba60-aee8-11e1-89e5-0002a5d5c51b`
  - **RX Channels (`CHR_RX[0..3]`, 16-byte chunks):**
    - `49123040-aee8-11e1-a74d-0002a5d5c51b`
    - `4d0bf320-aee8-11e1-a0d9-0002a5d5c51b`
    - `5128ce60-aee8-11e1-a1e0-0002a5d5c51b`
    - `560f1420-aee8-11e1-8185-0002a5d5c51b`

---

## 2. Unlock & Key Programming Handshake (`CHR_UNLOCK`)

Requires an encrypted BlueZ SMP bond (`Paired` + `Bonded` + `Trusted`).

1. **One-Time Key Programming (scale in `-P-` pairing mode):**
   - Write `[0x02] + 16×0x00` → Expect notify `0x8200`
   - Write `[0x00] + <16-byte random key>` → Expect notify `0x8000`
   - Store key in `<data_dir>/secrets/scale_<mac>.key` with `chmod 600`.
2. **Normal Sync Unlock:**
   - Write `[0x01] + <16-byte stored key>` → Expect notify `0x8100` (any other status = `WlpUnlockError`).

---

## 3. WLP Framing & EEPROM Session

Every WLP request/response is XOR-protected with a trailing Block Check Character (BCC) such that `XOR(entire_frame) == 0x00`. Frames exceeding 16 bytes are split/reassembled sequentially across `CHR_TX[0..3]` / `CHR_RX[0..3]`.

- **Start Transmission:** `08 00 00 00 00 10 00 18` → Expect `resp_type == 0x8000`
- **Read EEPROM (`<= 0x20` bytes/call):** `08 01 00 <addr_hi> <addr_lo> <len> 00 <bcc>` → Expect `resp_type == 0x8100`
- **End Transmission (always in `finally`):** `08 0F 00 00 00 00 00 07` → Expect `resp_type == 0x8F00`

> **Read-Only Policy:** After unlock, LocalVitals performs **zero EEPROM writes** (unread flags at `0x0230` are never cleared; records are deduplicated idempotently in DB).

---

## 4. EEPROM Memory Map (`KRD-703T` / `HBF-702T`)

| Address | Size | Description |
| --- | --- | --- |
| `0x01A0` | `8 B` | Index block: bytes `0..3` = slot write pointers (`& 0x3F`), bytes `4..7` = unread counts (`& 0x3F`) |
| `0x01D0`–`0x02BF` | `240 B` | Per-slot profile settings blocks (DOB `year-1900, month, day`, sex, `height × 0.1 cm`) |
| `0x02C0` | `1440 B` | Slot 1 ring buffer (`30 × 48 B`) |
| `0x0890` | `1440 B` | Slot 2 ring buffer (`30 × 48 B`) |
| `0x0E60` | `1440 B` | Slot 3 ring buffer (`30 × 48 B`) |
| `0x1430` | `1440 B` | Slot 4 ring buffer (`30 × 48 B`) |

---

## 5. 48-Byte Measurement Record Bitfields (Big-Endian)

Erased/unused slots contain all `0xFF` or all `0x00`, or `raw_weight == 0`.

| Field | Byte Offset | Size (B) | Start Bit (LSB=0) | Bit Width | Scale / Unit |
| --- | --- | --- | --- | --- | --- |
| `body_fat_pct` | `2` | `2` | `6` | `10` | `× 0.1` % |
| `visceral_fat_level` | `2` | `2` | `0` | `6` | `× 0.5` level |
| `bmr_kcal` | `4` | `2` | `4` | `12` | `kcal` |
| `skeletal_muscle_pct` | `6` | `2` | `6` | `10` | `× 0.1` % |
| `year` | `7` | `1` | `0` | `6` | `+ 2000` |
| `bmi` | `8` | `2` | `6` | `10` | `× 0.1` |
| `minute` | `9` | `1` | `0` | `6` | `0..59` |
| `body_age_years` | `10` | `1` | `0` | `7` | `years` |
| `month` | `11` | `1` | `0` | `4` | `1..12` |
| `day` | `12` | `1` | `3` | `5` | `1..31` |
| `hour` | `12` | `2` | `6` | `5` | `0..23` |
| `second` | `13` | `1` | `0` | `6` | `0..59` |
| `weight_kg` | `26` | `2` | `4` | `12` | `× 0.05` kg |

*Note:* Segmental fields in bytes `14..25` / `28..47` are preserved verbatim in `body_composition_details.raw_payload_hex` pending bit-offset verification against live hardware dumps.

### Synthetic Example Vector (`Slot 1`, `UTC`)
- Weight `72.50 kg` (`raw=1450`), Body Fat `18.4%` (`raw=184`), Skeletal Muscle `38.2%` (`raw=382`), BMI `23.1` (`raw=231`), BMR `1650 kcal`, Visceral Fat `6.5` (`raw=13`), Body Age `31`, Timestamp `2026-12-01 07:30:15`.

---

## 6. Phase 6 Profile Write-Back Verification (`KRD-703T`)
- **Verified `0x01D0..0x022F` Slot Layout (24 bytes/slot, Slots 1–4):**
  - `+0..+2`: `birth_year - 1900`, `month`, `day`
  - `+3`: Sex (`0x01` = Male, `0x00` = Female)
  - `+4..+5`: `height_cm × 10` (`uint16` big-endian)
  - `+22..+23`: Slot checksum (`byte22 = sum(bytes[0:22]) & 0xFF`, `byte23 = byte22 ^ 0xFF`)
- **Write-Back Gate Findings (`2026-12-16`):**
  - WLP `0x01C0` EEPROM writes to `0x0218` (24B, 16B+8B, and 8B) all return `rtype=0x81C0, res=0xE3` (rejected; EEPROM unchanged).
  - Standard BLE User Data Service (`0x181C`) is present (`0x2A9F`, `0x2A85`, `0x2A8C`, `0x2A8E`, `0x2A99`, `0x2A9A`), but returns GATT `0x80` / UCP timeout without OS-level BLE SMP bonding.
  - Therefore WLP remains strictly read-only; automated profile push is deferred unless OS-level BLE bonding + `0x181C` UDS is added.
