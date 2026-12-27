# Story 23.3: Clean-Room Protocol Spec, Anonymized Golden Fixtures &amp; Plan Refinement

**Status:** `[x]` Completed  
**Scope:** `docs/amazfit_helio_strap_spec.md`, `core/tests/fixtures/zepp/`, `epics/epic-24..27/`

## Goal
Consolidate all verified Helio Strap protocol findings into a permanent, public-repo-safe clean-room specification (`docs/amazfit_helio_strap_spec.md`), create anonymized binary golden fixtures for hardware-free CI testing, and update Epics 24–27 with any schema or protocol adjustments uncovered in Stories 23.1–23.2.

## Implementation Tasks
1. **Write `docs/amazfit_helio_strap_spec.md`:**
   - Document GATT UUIDs, Channel V2 framing, NIST B-163 ECDH + AES-128-ECB + `o4g` encryption, GDSP Module `75` state machine + pagination, all verified binary stream decoders, and Mod `10`/`15`/`22`/`23`/`24`/`67`/`73` control formats.
   - Link from `docs/notes.md`.
2. **Create Anonymized Golden Fixtures (`core/tests/fixtures/zepp/`):**
   - Save compact, scrubbed binary/hex fixtures for Channel V2 auth/encryption test vectors, `0x01`, `0x13`, `0x25`, `0x2E`, `0x3D`, `0x48`, `0x49`/`0x4E`, `0x55`/`0x57`, `0x05`/`0x06`/`0x3B`, Mod `10` settings, Mod `15` alarms, and Mod `22` realtime steps.
3. **Update Epics 24–27:**
   - Incorporate any confirmed field names, edge cases, or storage sizing findings into the story tasks for Epics 24–27.

## Automated Unit Test &amp; Lint Criteria
- Privacy audit confirms zero real MAC addresses, serial numbers, Zepp UIDs, or `authKey`s anywhere in `docs/`, `core/tests/fixtures/zepp/`, or `epics/`.
- Existing `uv run pytest` suite remains 100% green.

## User Acceptance Criteria
- Review `docs/amazfit_helio_strap_spec.md` and refined Epics 24–27 before starting Milestone 1 implementation (Epic 24).

## Evidence &amp; Artifacts
- [`docs/amazfit_helio_strap_spec.md`](../../docs/amazfit_helio_strap_spec.md) — Clean-room BLE protocol specification (linked from [`docs/notes.md`](../../docs/notes.md)).
- [`core/tests/fixtures/zepp/channel_v2_and_crypto.json`](../../core/tests/fixtures/zepp/channel_v2_and_crypto.json), [`gdsp_streams.json`](../../core/tests/fixtures/zepp/gdsp_streams.json), [`control_modules.json`](../../core/tests/fixtures/zepp/control_modules.json) — Anonymized golden fixtures for hardware-free CI testing (`PRIVACY_AUDIT_CLEAN`, `146 passed` in `uv run pytest`).
