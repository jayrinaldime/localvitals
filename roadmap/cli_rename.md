# Rename CLI (`watchctl` → Multi-Domain LocalVitals CLI)

**Status:** Planned  
**Scope:** `cli/`, `pyproject.toml`, `README.md`, docs & scripts

---

## Problem Statement

The CLI binary is currently named `watchctl`, which reflects the project's original smartwatch-only scope. Today, the CLI manages the full **LocalVitals** personal health platform—far beyond smartwatch telemetry—including:

- **Database & Profiles:** `db migrate`, `profile <create|list|edit|use|delete>`, `device <list|add|remove>`
- **Smart Scales:** `scale <scan|pair|list|sync|inspect|map-slot|settings|push>` (Omron `KRD-703T` / `HBF-702T`)
- **Body & Measurements:** `body <weight|height|tape> <add|list|delete>`
- **Diet & Nutrition:** `diet <summary|log|goals|foods>`
- **Analytics & Exports:** `energy`, `summary`, `history`, `verify`, `export`
- **Watch BLE Operations:** `sync`, `info`, `battery`, `sync-time`, `find`, `worn`, `config`, `live`

Keeping `watchctl` as the primary command name obscures these multi-device and multi-domain capabilities (just as `watch-health` was recently renamed to `health-coach` under `D-031`).

---

## Proposed Future Enhancements

- **New Primary Command Name:** Rename `watchctl` to a platform-aligned name (e.g., `vitalsctl` or `lvctl` — exact name to be finalized before implementation).
- **Backward-Compatible Alias:** Keep `watchctl` as a deprecated alias in `cli/pyproject.toml` (`[project.scripts]`) during a transition period, printing a deprecation notice pointing to the new command.
- **Optional Subcommand Grouping:** Consider grouping watch-specific BLE commands (`sync`, `info`, `battery`, `sync-time`, `find`, `worn`, `config`, `live`) under a `watch` subcommand while keeping top-level `profile`, `device`, `scale`, `body`, `diet`, `db`, `summary`, `verify`, and `export` commands.
- **Docs & Tests Update:** Update `README.md`, `cli/` help text/tests, `roadmap/README.md`, and `decisions.md` once renamed.
