# Story 1.4: `watchctl scale` Onboarding, Re-pair/Troubleshooting CLI & Protocol Spec

**Epic:** [Epic 1 — Bluetooth Smart Scale Integration](./README.md)  
**Phase:** Phase 4  
**Status:** `Completed`

## Scope
Add the `watchctl scale` command group in `cli/` for scanning, pairing/re-pairing, manual syncing, slot mapping, settings tuning, and low-level troubleshooting diagnostics (`inspect` GATT/battery/EEPROM header & raw records), and document the verified clean-room `KRD-703T` WLP protocol in `docs/omron_krd703t_spec.md`.

## Tasks
- [x] Add `watchctl scale` subcommands in `cli/`:
  - `watchctl scale scan` — scan on `BLE_ADAPTER` and list matched scale drivers/models.
  - `watchctl scale pair` / `watchctl scale repair` — guided BlueZ bond + 16-byte WLP key programming into `<data_dir>/secrets/` (`chmod 600`) + register in `devices` (`device_type='ble_scale'`).
  - `watchctl scale sync` — trigger manual readout + battery check + DB upsert.
  - `watchctl scale inspect` — troubleshooting diagnostics (GATT services, `0x2A19` battery `%`, WLP unlock check, `0x01A0` index block, `0x01D0` per-slot profiles, and optional raw 48-byte records).
  - `watchctl scale map-slot <slot> --user <slug> [--since YYYY-MM-DD]` — bind/unbind slot `1..4` and watermark.
  - `watchctl scale settings [--interval 30] [--cooldown 240] [--max-attempts 8]` — view/update battery-saving policy.
- [x] Write `docs/omron_krd703t_spec.md` documenting the clean-room `KRD-703T` / `HBF-702T` WLP framing, unlock opcodes, EEPROM layout, 48-byte record bitfields, and `0x2A19` battery service using **anonymized example vectors only** (`AGENTS.md` Rule 7).
- [x] Add CLI unit tests in `cli/tests/test_scale_cli.py`.

## Acceptance Criteria
- All `watchctl scale` commands work cleanly with `--help` and pass mocked CLI unit tests.
- `docs/omron_krd703t_spec.md` contains zero real MACs, real device names, or personal health measurements.
- `uv run pytest cli/`, `uv run ruff check cli/`, `uv run black --check cli/`, and `uv run mypy cli/` pass.

## Evidence & Artifacts
- [`story-1.4-tests.txt`](./artifacts/story-1.4-tests.txt) — `uv run black --check`, `uv run ruff check`, `uv run mypy`, and `uv run pytest cli/tests/test_scale_cli.py -v` (`2 passed`).
- [`docs/omron_krd703t_spec.md`](../../docs/omron_krd703t_spec.md) — Clean-room protocol specification.
