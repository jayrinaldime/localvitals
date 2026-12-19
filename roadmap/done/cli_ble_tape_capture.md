# CLI: Direct BLE Smart Tape Capture (`Renpho R-Y002`)

**Status:** Completed (`D-032`)  
**Scope:** `core/`, `cli/`, `scripts/renpho_tape_proto.py`

---

## Problem Statement

Direct zero-pairing BLE support for the Renpho `R-Y002` Smart Body Tape Measure is currently implemented in `android_app/` (`TapeCaptureScreen`) and prototyped in `scripts/renpho_tape_proto.py` (`scan`, `inspect`, `listen`, `cmd`), while `cli/` (`watchctl body tape <add|list|delete>`) only supports manual database entry and querying.

Unlike smart scales (`watchctl scale ...`), users cannot scan, listen, or capture live tape measurements directly from the CLI into `body_measurements`.

---

## Proposed Future Enhancements

- **Promote BLE Driver to `core/`:** Extract the `55 AA` notification decoder and command encoder from `scripts/renpho_tape_proto.py` into a reusable `core/` driver (aligned with the `BleScaleDriver` / Device Digital Twin pattern).
- **CLI Subcommands:** Add BLE tape commands under `tape` (or `body tape`) in `cli/`:
  - `scan`: Discover nearby `R-Y002` / `ES-Tape` devices.
  - `listen`: Stream live tape pulls (`cm` / `in`, circumference vs. linear mode) in the terminal.
  - `capture`: Interactive or guided 11-part session capture directly into `body_measurements` for the selected `--user` profile.
- **Keep Prototype Script Thin:** Optionally delegate `scripts/renpho_tape_proto.py` to the shared `core/` codec to avoid duplicate protocol parsing.
