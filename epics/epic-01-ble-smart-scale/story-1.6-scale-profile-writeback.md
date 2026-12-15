# Story 1.6: Scale Profile Write-Back Verification & Sync (`birth_date`, `sex`, `height_cm`)

**Epic:** [Epic 1 — Bluetooth Smart Scale Integration](./README.md)  
**Phase:** Phase 6  
**Status:** `Ongoing`

## Scope
Safely verify how the Omron `KRD-703T` accepts on-device slot profile updates (`birth_date`, `sex`, `height_cm`) without risking EEPROM corruption, then wire automatic profile push from `sync_server` (and `watchctl scale` / `watch-health`) whenever a mapped user's profile changes in LocalVitals.

## Tasks
- [ ] **Hardware Protocol Verification Gate (Required First Step):**
  - Test profile write-back on a single test slot on the live `KRD-703T` using `scripts/omron_scale_proto.py` (evaluating standard BLE User Data Service `0x181C` `0x2A85`/`0x2A8C`/`0x2A8E` + `0x2A9F` UCP vs. WLP EEPROM settings block + checksum/mirror).
  - Verify clean round-trip readback of DOB, sex, and height while confirming all stored 48-byte measurement records remain intact.
  - Document the verified write protocol in `docs/omron_krd703t_spec.md` (anonymized vectors only) and save evidence in `epics/epic-01-ble-smart-scale/artifacts/story-1.6-writeback-verification.txt`.
- [ ] Implement `push_profile(slot_index, birth_date, sex, height_cm)` on `OmronWlpDriver` in `core/src/core/ble/scales/omron_wlp.py` with golden unit tests.
- [ ] Update `ScaleSyncScheduler` in `sync_server/` to compare each mapped user's current `sha256(birth_date|sex|height_cm)` against `scale_slot_mappings.profile_synced_hash` and automatically push updates on the next scale connection, updating `profile_synced_hash` and `profile_synced_utc` on success.
- [x] Expose profile sync status (`Synced` vs. `Pending scale push`) in Web **Settings → Smart Scales** and add `watchctl scale push-profile` + `watch-health` skill support.

## Acceptance Criteria
- Live hardware verification confirms round-trip profile update with zero corruption of existing measurement records.
- Editing `birth_date`, `sex`, or `height_cm` in Web/Mobile/Skill marks the mapped slot dirty and pushes the updated profile automatically on the next scale sync.
- All unit tests, `ruff`, `black`, and `mypy` pass across `core/`, `sync_server/`, `cli/`, and `web_dashboard/`.

## Evidence & Artifacts
- Software hash tracking (`compute_profile_sync_hash`), Web **Settings → Smart Scales** `Synced`/`Pending scale push` status, `watchctl scale push-profile`, and `watch_api.py profile-update` implemented.
- **Blocked / Pending Live Hardware:** `KRD-703T` live write-back protocol verification (`0x181C` vs. WLP EEPROM settings block) awaits physical scale connection.
