# Epic 1: Bluetooth Smart Scale Integration (Omron `KRD-703T` / `HBF-702T`)

**Status:** `Ongoing` *(Stories 1.1–1.5 completed; Story 1.6 software implementation complete including bonded `0x181C` UDS `push_profile` & `ScaleSyncScheduler` auto-push, awaiting live `KRD-703T` hardware verification gate)*

## Goal
Integrate the Omron `KRD-703T` / `HBF-702T` 8-electrode smart body composition scale into LocalVitals end-to-end — using an extensible `BleScaleDriver` registry in `core/`, strictly read-only WLP sync after unlock (matching `openScale`), standard BLE Battery (`0x180F`/`0x2A19`) readout, strictly sequential shared-adapter scheduling in `sync_server` with configurable battery-saving rate limits (`30 min` check / `4 h`–`24 h` post-new-data cooldown / daily cap), source-aware database storage (`manual` = Weight + BMI only; `ble_scale` = 14 hardware + 9 derived metrics), range-aware statistics (`1D`, `30D`, `90D`, `1Y` deltas + Min/Max/Mean/Median), **Settings → Smart Scales** Web UI, Android mobile-pull viewer, `watchctl scale` / `watch-health` troubleshooting & pairing support, and gated Phase 6 profile write-back.

## Phase Dependency Flow

```mermaid
flowchart LR
    S1["Story 1.1 (Phase 1)<br/>Core WLP Driver &amp; Secret Store"] --> S2["Story 1.2 (Phase 2)<br/>v003_ble_scale DB &amp; Analytics"]
    S2 --> S3["Story 1.3 (Phase 3)<br/>Sequential sync_server &amp; MQTT"]
    S2 --> S4["Story 1.4 (Phase 4)<br/>watchctl scale CLI &amp; Spec"]
    S3 --> S5["Story 1.5 (Phase 5)<br/>Web Settings/Body, Android &amp; Skill"]
    S4 --> S5
    S5 --> S6["Story 1.6 (Phase 6)<br/>Scale Profile Write-Back"]
```

## Stories

| Story | Phase | Title | Status |
| --- | --- | --- | --- |
| [Story 1.1](./story-1.1-core-wlp-driver-and-secret-store.md) | Phase 1 | Core Scale Driver Registry, Omron WLP Driver, Battery Readout &amp; Secret Store | `[x]` Completed |
| [Story 1.2](./story-1.2-database-schema-and-body-analytics.md) | Phase 2 | `v003_ble_scale` Database Migration, Source-Aware Storage &amp; Range Analytics | `[x]` Completed |
| [Story 1.3](./story-1.3-sync-server-sequential-scheduler-and-mqtt.md) | Phase 3 | Sequential Shared-Adapter `ScaleSyncScheduler`, Rate Limiting &amp; Home Assistant MQTT | `[x]` Completed |
| [Story 1.4](./story-1.4-cli-onboarding-troubleshooting-and-spec.md) | Phase 4 | `watchctl scale` Onboarding, Re-pair/Troubleshooting CLI &amp; Protocol Spec | `[x]` Completed |
| [Story 1.5](./story-1.5-web-settings-body-ui-android-pull-and-skill.md) | Phase 5 | Web Settings → Smart Scales, `/body` Range Stats, Android Viewer &amp; `watch-health` Skill | `[x]` Completed |
| [Story 1.6](./story-1.6-scale-profile-writeback.md) | Phase 6 | Scale Profile Write-Back Verification &amp; Sync (`birth_date`, `sex`, `height_cm`) | `[~]` Ongoing |

## Automated Verification Gate (CI)
- `uv run pytest` passes across `core/`, `sync_server/`, `cli/`, and `web_dashboard/` with anonymized golden 48-byte WLP fixtures and mock BLE transports.
- `uv run ruff check .`, `uv run black --check .`, and `uv run mypy` pass with 0 errors.
- `web_dashboard/frontend` builds cleanly (`npm run build`) and Android Gradle tests pass inside `android_app/Dockerfile.builder` when Android files change in Story 1.5.

## Hardware Acceptance Criteria (Live `KRD-703T`)
- [x] Scale pairs/unlocks cleanly on the shared Linux BlueZ adapter with the 16-byte WLP key stored in `<data_dir>/secrets/` (`chmod 600`).
- [ ] Watch sync and scale sync execute strictly sequentially (never concurrently) with zero BlueZ contention.
- [ ] Battery `%` (`0x2A19`) is logged to `battery_readings` and published to Home Assistant MQTT (`device_class: battery`).
- [x] Scale weigh-ins persist all 14 hardware + 9 derived metrics under the mapped user slot; manual entries store Weight + BMI only.
- [ ] Post-new-data cooldown (`4 h`–`24 h`) and daily attempt cap suppress redundant standby wake connections; **"Sync Scale Now"** overrides on demand.
