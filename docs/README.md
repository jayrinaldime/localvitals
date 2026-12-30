# Documentation Index (`docs/`)

This directory contains the specifications, reverse-engineering investigations, architectural designs, and feature plans for **LocalVitals** (the local-first HK13 / QWatch Pro companion platform).

Use the **Recommended Reading Order** below to read the docs sequentially, or jump straight to a topic using the **Complete Document Directory**.

---

## Recommended Reading Order

```mermaid
flowchart LR
    S1["1. Project Context & Architecture"] --> S2["2. Reverse Engineering & Research"]
    S2 --> S3["3. BLE Protocol Specs"]
    S3 --> S4["4. Feature Designs"]
    S4 --> S5["5. Infra, Extensions & R&D"]
```

### Stage 1: Project Context & Core Architecture
Start here to understand what the project is, key decisions made so far, and how the monorepo fits together.

1. [`notes.md`](./notes.md) — Concise working summary of the target APK, watch hardware, GATT services, key commands, and health metric findings.
2. [`decisions.md`](./decisions.md) — Chronological decision log (`D-001`–`D-031`) explaining *why* major technical, architectural, and scope choices were made.
3. [`prd.md`](./prd.md) — Product Requirements Document defining goals, non-goals, functional/non-functional requirements, and acceptance criteria for the local-first companion.
4. [`architectural_design.md`](./architectural_design.md) — Unified system architecture across `core/`, `cli/`, `web_dashboard/`, `sync_server/`, database concurrency/safety, and Docker Compose deployment.

### Stage 2: Reverse Engineering & Watch Research
Read these next to understand the official QWatch Pro APK behavior, real vs. fabricated watch metrics, privacy concerns, and BLE discovery characteristics.

5. [`feature_analysis_via_sourcecode.md`](./feature_analysis_via_sourcecode.md) — How alerts, monitoring intervals, reminders, and core health metrics are implemented in the decompiled APK.
6. [`watch_capability_investigation.md`](./watch_capability_investigation.md) — Live BLE probe results, `0x3C` capability bitmask decoding, and verified sensor/workout support on `HK13_XXXX`.
7. [`security_analysis.md`](./security_analysis.md) — Audit of cloud telemetry, location tracking, third-party SDKs, permissions, crypto weaknesses, and hardening recommendations.
8. [`app_data_sync.md`](./app_data_sync.md) — How the official Android app handles background keep-alive, BLE auto-reconnect, and background vs. foreground data syncing.
9. [`device_discovery.md`](./device_discovery.md) — How the official app discovers/filters watches, what `HK13_XXXX` actually advertises, and the recommended discovery strategy.
10. [`broadcast_interval.md`](./broadcast_interval.md) — Measured BLE advertising intervals from windowed and 10-minute continuous scans (explains connection timeout tuning).

### Stage 3: BLE Protocol Specifications
Wire-level references for each supported BLE peripheral. Read in order of priority or jump directly to the device you are working on.

11. [`bluetooth_spec.md`](./bluetooth_spec.md) — Full `HK13_XXXX` / QWatch Pro BLE protocol spec: GATT services, framing, checksums, 16-byte & BigData (`0xBC`) commands, and phone-side metrics.
12. [`amazfit_helio_strap_spec.md`](./amazfit_helio_strap_spec.md) — Clean-room protocol spec for the Amazfit Helio Strap (`stuttgartw`): Channel V2 framing, B-163 ECDH / `o4g`, GDSP Mod `75` streams, and binary decoders.
13. [`omron_krd703t_spec.md`](./omron_krd703t_spec.md) — Clean-room protocol spec for the Omron `KRD-703T` / `HBF-702T` smart body composition scale (WLP framing, EEPROM map, 48-byte record bitfields).
14. [`renpho_ry002_spec.md`](./renpho_ry002_spec.md) — Clean-room protocol spec for the Renpho `R-Y002` smart tape measure (framing, body part wire mapping, notifications, offline/online semantics).
15. [`supported_watches.md`](./supported_watches.md) — Side-by-side capability comparison matrix across all supported watches and wearable bands.

### Stage 4: Platform Feature Designs
Read the multi-user foundation first (`db_design` → `ux_design` → `implementation_plan`), then domain-specific feature specs.

14. [`multi_user_profiles/db_design.md`](./multi_user_profiles/db_design.md) — Database schema redesign (`v2`) for multi-user profiles, user-owned health data, and the migration plan from single-user SQLite.
15. [`multi_user_profiles/ux_design.md`](./multi_user_profiles/ux_design.md) — Web dashboard UI/UX flows for profile switching, adding/editing profiles, multi-watch management, and empty-DB onboarding.
16. [`multi_user_profiles/implementation_plan.md`](./multi_user_profiles/implementation_plan.md) — Pre-implementation edge-case review and file-by-file change blueprint across the monorepo packages.
17. [`diet_and_calorie_tracking/ui_design.md`](./diet_and_calorie_tracking/ui_design.md) — Visual design system and UI/UX specs for diet and calorie tracking across Android and the web dashboard.
18. [`gym_workout_tracking/design.md`](./gym_workout_tracking/design.md) — End-to-end design for gym/workout tracking, scheduled splits, Room/server schemas, `0x77`/`0x78` live HR protocol, and calorie reconciliation.

### Stage 5: Infrastructure, Extensions & R&D
Deployment notes, planned BLE range-extension architecture, and exploratory investigations.

19. [`remote_server_ble_setup.md`](./remote_server_ble_setup.md) — Hardware Bluetooth adapter inventory and dedicated adapter split plan for a Linux home server.
20. [`ble_satellite/prd.md`](./ble_satellite/prd.md) — Product requirements for remote BLE satellite scanners to extend watch sync coverage beyond a single host adapter.
21. [`ble_satellite/architectural_design.md`](./ble_satellite/architectural_design.md) — Detailed architecture for `ble_satellite`: MQTT control plane, HTTP ingest data plane, deduplication, and deployment.
22. [`ble_satellite/esp32_esphome_plan.md`](./ble_satellite/esp32_esphome_plan.md) — Primary Phase 1 implementation plan using ESP32 + stock ESPHome active Bluetooth Proxy.
23. [`clothing_3d_pipeline_investigation.md`](./clothing_3d_pipeline_investigation.md) — Exploratory investigation into retail size-chart parsing, headless Blender `.glb` garment generation, and Three.js fit heatmaps.

---

## Quick Reading Tracks by Goal

| Goal | Recommended Sequence |
| --- | --- |
| **New contributor (overview)** | [`notes.md`](./notes.md) → [`decisions.md`](./decisions.md) → [`prd.md`](./prd.md) → [`architectural_design.md`](./architectural_design.md) |
| **BLE / firmware / device driver work** | [`watch_capability_investigation.md`](./watch_capability_investigation.md) → [`device_discovery.md`](./device_discovery.md) → [`broadcast_interval.md`](./broadcast_interval.md) → [`bluetooth_spec.md`](./bluetooth_spec.md) (plus [`omron_krd703t_spec.md`](./omron_krd703t_spec.md) or [`renpho_ry002_spec.md`](./renpho_ry002_spec.md)) |
| **Multi-user, Diet, or Workout features** | [`architectural_design.md`](./architectural_design.md) → [`multi_user_profiles/db_design.md`](./multi_user_profiles/db_design.md) → [`diet_and_calorie_tracking/ui_design.md`](./diet_and_calorie_tracking/ui_design.md) / [`gym_workout_tracking/design.md`](./gym_workout_tracking/design.md) |
| **Home server & BLE range extension** | [`architectural_design.md`](./architectural_design.md) → [`remote_server_ble_setup.md`](./remote_server_ble_setup.md) → [`ble_satellite/prd.md`](./ble_satellite/prd.md) → [`ble_satellite/architectural_design.md`](./ble_satellite/architectural_design.md) → [`ble_satellite/esp32_esphome_plan.md`](./ble_satellite/esp32_esphome_plan.md) |

---

## Complete Document Directory

### Core Reference & Architecture
| Document | Purpose | Status |
| --- | --- | --- |
| [`notes.md`](./notes.md) | Working summary of APK, device, GATT architecture, commands, and health findings | Living |
| [`decisions.md`](./decisions.md) | Numbered decision log (`D-001`–`D-031`) with rationale | Living |
| [`prd.md`](./prd.md) | Product requirements for the offline Python companion (`watch-ble-tools` / `core`) | Implemented v1.0 |
| [`architectural_design.md`](./architectural_design.md) | Unified monorepo, shared `core` library, DB concurrency, and deployment architecture | Implemented v2.0 |

### Reverse Engineering & Investigations
| Document | Purpose |
| --- | --- |
| [`feature_analysis_via_sourcecode.md`](./feature_analysis_via_sourcecode.md) | Alerts, intervals, reminders, and metric computation logic from decompiled APK |
| [`watch_capability_investigation.md`](./watch_capability_investigation.md) | Verified live capabilities, `0x3C` bitmask decoding, and sensors on `HK13_XXXX` |
| [`security_analysis.md`](./security_analysis.md) | Privacy, telemetry, permissions, and security audit of QWatch Pro APK |
| [`app_data_sync.md`](./app_data_sync.md) | Official app background execution, auto-reconnect, and sync matrix |
| [`device_discovery.md`](./device_discovery.md) | BLE advertisement structure, filtering rules, and discovery strategy |
| [`broadcast_interval.md`](./broadcast_interval.md) | Empirical BLE advertising interval measurements |
| [`clothing_3d_pipeline_investigation.md`](./clothing_3d_pipeline_investigation.md) | Retail clothing size parsing, Blender `.glb` pipeline, and Three.js fit visualization R&D |

### BLE Protocol Specifications
| Document | Device | Scope |
| --- | --- | --- |
| [`bluetooth_spec.md`](./bluetooth_spec.md) | `HK13_XXXX` (QWatch Pro) | GATT services, 16-byte & BigData (`0xBC`) commands, checksums, hex examples |
| [`omron_krd703t_spec.md`](./omron_krd703t_spec.md) | Omron `KRD-703T` / `HBF-702T` | Wellness Link Protocol (WLP), EEPROM layout, 48-byte measurement record decoding |
| [`renpho_ry002_spec.md`](./renpho_ry002_spec.md) | Renpho `R-Y002` | Packet framing, body-part wire codes, notifications, control commands, sync notes |

### Feature Designs
| Document | Feature | Status |
| --- | --- | --- |
| [`multi_user_profiles/db_design.md`](./multi_user_profiles/db_design.md) | Multi-user `v2` schema & single-to-multi-user migration | Implemented |
| [`multi_user_profiles/ux_design.md`](./multi_user_profiles/ux_design.md) | Web dashboard profile switcher, device management & onboarding UX | Implemented |
| [`multi_user_profiles/implementation_plan.md`](./multi_user_profiles/implementation_plan.md) | Edge-case review & package-by-package change blueprint | Implemented |
| [`diet_and_calorie_tracking/ui_design.md`](./diet_and_calorie_tracking/ui_design.md) | Diet & calorie tracking visual system and Android/Web UI | Design approved / integrated |
| [`gym_workout_tracking/design.md`](./gym_workout_tracking/design.md) | Gym/workout tracking, splits, live HR (`0x77`/`0x78`), and sync | Design / integrated |

### Infrastructure & Satellite BLE Scanners
| Document | Purpose | Status |
| --- | --- | --- |
| [`remote_server_ble_setup.md`](./remote_server_ble_setup.md) | Linux home server Bluetooth adapter inventory & split plan | Reference |
| [`ble_satellite/prd.md`](./ble_satellite/prd.md) | Requirements for remote BLE satellite scanners | Draft v1.1 |
| [`ble_satellite/architectural_design.md`](./ble_satellite/architectural_design.md) | MQTT control plane, HTTP ingest plane, deduplication & deployment | Draft v1.1 |
| [`ble_satellite/esp32_esphome_plan.md`](./ble_satellite/esp32_esphome_plan.md) | Phase 1 ESP32 + ESPHome active Bluetooth Proxy plan | Planned |

---

## Related Documentation Outside `docs/`

- **Repository Overview:** [`../README.md`](../README.md)
- **Web Dashboard (`web_dashboard/`):** [`prd.md`](../web_dashboard/prd.md) · [`architectural_design.md`](../web_dashboard/architectural_design.md) · [`design.md`](../web_dashboard/design.md) · [`technology_stack.md`](../web_dashboard/technology_stack.md)
- **Home Sync Server (`sync_server/`):** [`README.md`](../sync_server/README.md) · [`prd.md`](../sync_server/prd.md) · [`architectural_design.md`](../sync_server/architectural_design.md)
- **Android Companion App (`android_app/docs/`):** [`prd.md`](../android_app/docs/prd.md) · [`architectural_design.md`](../android_app/docs/architectural_design.md) · [`tech_stack.md`](../android_app/docs/tech_stack.md) · [`ui_design.md`](../android_app/docs/ui_design.md) · [`coding_and_testing_guidelines.md`](../android_app/docs/coding_and_testing_guidelines.md) · [`notes.md`](../android_app/docs/notes.md) · [`decisions.md`](../android_app/docs/decisions.md)
- **Roadmap & Epics:** [`../roadmap/README.md`](../roadmap/README.md) · [`../epics/README.md`](../epics/README.md)
