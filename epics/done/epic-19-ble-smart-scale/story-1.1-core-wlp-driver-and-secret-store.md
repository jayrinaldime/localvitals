# Story 1.1: Core Scale Driver Registry, Omron WLP Driver, Battery Readout & Secret Store

**Epic:** [Epic 1 — Bluetooth Smart Scale Integration](./README.md)  
**Phase:** Phase 1  
**Status:** `Completed`

## Scope
Build the extensible `BleScaleDriver` protocol and registry in `core/src/core/ble/scales/`, implement the clean-room, strictly read-only-after-unlock Omron `KRD-703T` / `HBF-702T` WLP driver (`omron_wlp.py`) with standard BLE Battery (`0x180F`/`0x2A19`) readout, add a `chmod 600` filesystem secret store under `<data_dir>/secrets/` (outside SQLite/PostgreSQL and git, aligned with `D-022`), and cover all framing, decoding, and error paths with anonymized golden unit tests.

## Tasks
- [x] Create `core/src/core/ble/scales/__init__.py` and `core/src/core/ble/scales/base.py` defining:
  - Canonical DTOs: `ScaleRecord` (14 hardware fields + slot index + timestamp + raw 48B hex), `ScaleSlotProfile` (slot index, DOB, sex, height cm), `ScaleDeviceInfo`, and `ScaleSyncResult` (`records`, `slot_profiles`, `battery_pct`, `device_info`).
  - `BleScaleDriver` protocol (`driver_id`, `display_name`, `matches_advertisement()`, `pair()`, `sync()`) and a simple driver registry (`register_scale_driver`, `match_scale_driver`, `get_scale_driver`).
- [x] Create `core/src/core/ble/scales/secret_store.py` storing per-device 16-byte pairing keys at `<data_dir>/secrets/scale_<sanitized_mac>.key` with `0o600` file permissions and `0o700` directory permissions (never inside DB or logs).
- [x] Create `core/src/core/ble/scales/omron_wlp.py` implementing:
  - WLP frame sealing/validation (XOR BCC), 4-channel `CHR_TX` chunking & `CHR_RX` notification reassembly.
  - Unlock handshake (`0x02` enter key programming → `0x00` + key → `0x8000` ack; `0x01` + key → `0x8100` ack).
  - Strictly read-only session (`startTransmission`, `readEeprom` in `<= 0x20`-byte blocks, `endTransmission` guaranteed in `finally`).
  - 48-byte `KRD-703T` / `HBF-702T` decoder for all 14 hardware metrics (6 whole-body + 8 segmental) + timestamp, plus blank/erased record detection (`0x00`/`0xFF`).
  - EEPROM header (`0x01D0`–`0x02BF`) per-slot profile parser (DOB, sex, height cm) and index block (`0x01A0`) reader.
  - Standard BLE Battery Service (`0x180F` / `0x2A19`) and Device Information Service (`0x180A`) readout.
- [x] Add `core/tests/test_omron_wlp.py` with **anonymized** golden 48-byte fixtures verifying whole-body decoding, segmental decoding, blank/erased slots, corrupted XOR BCC rejection, multi-channel reassembly, EEPROM slot profile parsing, `chmod 600` secret store round-trip, and driver registry matching.
- [x] Save test & lint outputs in `epics/done/epic-19-ble-smart-scale/artifacts/story-1.1-tests.txt`.

## Acceptance Criteria
- `uv run pytest core/tests/test_omron_wlp.py`, `uv run ruff check core/`, `uv run black --check core/`, and `uv run mypy core/` all exit `0`.
- `omron_wlp.py` performs zero EEPROM writes after unlock.
- Zero real MAC addresses, device names, or personal measurement vectors appear in code or tests (`AGENTS.md` Rule 7).

## Evidence & Artifacts
- [`story-1.1-tests.txt`](./artifacts/story-1.1-tests.txt) — `uv run black --check`, `uv run ruff check`, `uv run mypy`, and `uv run pytest core/tests/test_omron_wlp.py -v` (`7 passed`).
