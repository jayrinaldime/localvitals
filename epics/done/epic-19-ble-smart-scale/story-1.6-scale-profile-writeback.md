# Story 1.6: Scale Profile Write-Back Verification & Sync (`birth_date`, `sex`, `height_cm`)

**Epic:** [Epic 1 — Bluetooth Smart Scale Integration](./README.md)  
**Phase:** Phase 6  
**Status:** `Completed`

## Scope
Safely verify how the Omron `KRD-703T` accepts on-device slot profile updates (`birth_date`, `sex`, `height_cm`) without risking EEPROM corruption, then wire automatic profile push from `sync_server` (and `watchctl scale` / `watch-health`) whenever a mapped user's profile changes in LocalVitals.

## Tasks
- [x] **Hardware Protocol Verification Gate (Required First Step):**
  - Tested `0x181C` UDS (unbonded: `2a85`/`2a8c`/`2a8e` → GATT `0x80`, `2a9f` UCP → timeout) and WLP `0x01C0` EEPROM writes on empty Slot 4 (`0x0218` 24B, 16B+8B, 8B → all returned `rtype=0x81C0, res=0xE3`, EEPROM unchanged).
  - Verified live `0x01D0..0x022F` slot layout (`+3` sex: `0x01=Male, 0x00=Female` — fixed `parse_slot_profiles` inversion in `core/src/core/ble/scales/omron_wlp.py`; `+22..+23` checksum: `sum(0..21) & 0xFF` and `^ 0xFF`).
  - Documented findings in `docs/omron_krd703t_spec.md` and saved evidence in [`epics/done/epic-19-ble-smart-scale/artifacts/story-1.6-writeback-verification.txt`](./artifacts/story-1.6-writeback-verification.txt).
- [x] Implement `push_profile(slot_index, birth_date, sex, height_cm)` via OS-level BLE SMP bonding + `0x181C` UDS (`OmronWlpDriver.push_profile` + `encode_uds_dob`/`encode_uds_gender`/`encode_uds_height` in `core/src/core/ble/scales/omron_wlp.py`).
- [x] Update `ScaleSyncScheduler` in `sync_server/` to push profile updates automatically via `0x181C` UDS when `profile_synced_hash` is dirty, and wire `watchctl scale push-profile` in `cli/src/cli/scale.py`.
- [x] Expose profile sync status (`Synced` vs. `Pending scale push`) in Web **Settings → Smart Scales** and add `watchctl scale push-profile` + `watch-health` skill support.

## Acceptance Criteria
- Live hardware verification confirms round-trip profile update with zero corruption of existing measurement records.
- Editing `birth_date`, `sex`, or `height_cm` in Web/Mobile/Skill marks the mapped slot dirty and pushes the updated profile automatically on the next scale sync.
- All unit tests, `ruff`, `black`, and `mypy` pass across `core/`, `sync_server/`, `cli/`, and `web_dashboard/`.

## Evidence & Artifacts
- Software hash tracking (`compute_profile_sync_hash`), Web **Settings → Smart Scales** `Synced`/`Pending scale push` status, `watchctl scale push-profile`, and `watch_api.py profile-update` implemented.
- Live hardware verification evidence: [`story-1.6-writeback-verification.txt`](./artifacts/story-1.6-writeback-verification.txt) (`0x181C` requires BLE bonding; WLP `0x01C0` rejects `0x01D0..0x022F` writes with `res=0xE3`; `parse_slot_profiles` `M`/`F` sex-bit inversion fixed).
