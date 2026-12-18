# Feature: Device Digital Twin & Hexagonal Multi-Device Architecture

> **Status:** Planned (Foundational Prerequisite for all multi-device & multi-wearable roadmap features)  
> **Target Components:** `core/` (Domain, Ports, BLE Drivers, DB) + `sync_server/` + `web_dashboard/` + `android_app/` + `cli/` (`watchctl`) + `watch-health` skill  
> **Related Roadmap:** [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md) · [`ble_body_weight_scale.md`](./done/ble_body_weight_scale.md) · [`ble_body_tape_measure.md`](./done/ble_body_tape_measure.md) · [`ble_spo2_sensor.md`](./ble_spo2_sensor.md) · [`ble_blood_glucose_monitor.md`](./ble_blood_glucose_monitor.md) · [`ble_body_temperature_monitor.md`](./ble_body_temperature_monitor.md) · [`satellite_ble_scanners.md`](./satellite_ble_scanners.md) · [`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md)

---

## 1. Problem Statement

Today, the platform is implicitly coupled to a single device model and protocol (`HK13_XXXX` QCWireless/Oudmon wearable over unencrypted BLE GATT):
- **Data Model ([`core/src/core/db/models.py`](../core/src/core/db/models.py)):** `Device` has no `device_type`, `driver_id`, `transport_kind`, or `ownership_mode`. `DeviceAssignment` strictly enforces *at most one active owner per `device_mac`*, which fits personal wearables (`exclusive`), whereas shared household devices (smart scale, blood pressure cuff, smart tape measure) are registered once and **activated on-demand per account/profile** during an explicit measurement session.
- **BLE & Sync Layer ([`core/src/core/ble/transport.py`](../core/src/core/ble/transport.py), [`core/src/core/sync/engine.py`](../core/src/core/sync/engine.py), [`sync_server/src/sync_server/daemon.py`](../sync_server/src/sync_server/daemon.py)):** Assumes 30-minute periodic active GATT polling, 16-byte / `0xBC` BigData framing, and `0x3C` capability bitmasks.
- **Upcoming Hardware Diversity:**
  1. **New Device Categories:** Smart scales (passive BLE advertisements), blood pressure cuffs (on-demand GATT `0x1810` indications + user slots), smart body tape measures (interactive live-streaming sessions), pulse oximeters, BGMs, and thermometers.
  2. **New Wearable Vendors:** Second wearables such as an **Amazfit Helio Strap** or other smart bands/watches, integrated **100% locally over direct BLE** (via APK protocol analysis and Android Bluetooth HCI snoop packet captures as needed — **zero Android Health Connect and zero vendor cloud APIs**).

Without a clean abstraction boundary and executable Digital Twins, adding new devices risks breaking `HK13_XXXX` sync reliability, causing BlueZ/Android BLE radio contention, or leaking vendor-specific branches into `web_dashboard`, `android_app`, and analytics.

---

## 2. Architectural Goals & Compatibility Guarantees

1. **Zero-Regression Protection for `HK13_XXXX`:** Existing watch protocol code (`core/protocol/*`, `WatchBLEClient`) is wrapped behind a driver port without altering wire behavior, guarded by a golden BLE replay test suite.
2. **Clean Architecture + Hexagonal (Ports & Adapters):** Inner domain models and use cases have **zero dependencies** on Bleak, BlueZ, Android `BluetoothGatt`, SQLAlchemy, FastAPI, or MQTT.
3. **True Digital Twin Separation:** Every physical or virtual device has a normalized **Device Twin** (identity, capabilities, reported state, desired state, config schema, health/connectivity status) decoupled from **Canonical Health Telemetry** tables.
4. **Multi-Device & Multi-Wearable Coexistence:** Supports wearing multiple wearables simultaneously (`HK13_XXXX` + Amazfit Helio Strap + Fitbit) and mixing `exclusive` personal devices with `shared_household` devices.
5. **Executable Virtual Twins:** Every driver ships with an in-memory virtual device twin so full sync, multi-device radio contention, and cross-device coexistence can be tested in CI without physical hardware.

---

## 3. Clean + Hexagonal Architecture Overview

```mermaid
flowchart LR
    subgraph Driving["Inbound / Driving Adapters"]
        SS["sync_server Daemon<br/>(Scheduler, Arbiter & HA MQTT)"]
        WEB["web_dashboard<br/>(FastAPI REST + React UI)"]
        AND["android_app<br/>(Kotlin Compose + Room)"]
        CLI["cli (watchctl)<br/>& watch-health Skill"]
    end

    subgraph Core["Hexagonal Core (Pure Domain & Use Cases)"]
        direction TB
        UC["Application Use Cases<br/>SyncDevice · RunCaptureSession · ReconcileConfig<br/>ExecuteCommand · QueryTwin"]
        DOM["Domain Entities<br/>DeviceTwin · Capabilities · ConfigSchema<br/>CanonicalMeasurement · CaptureSession"]
        UC --> DOM
    end

    subgraph Ports["Outbound / Driven Ports (Interfaces)"]
        P_DRV["DeviceDriverPort"]
        P_BLE["BleRadioPort /<br/>BleConnectionPort"]
        P_TWIN["DeviceTwinRepositoryPort"]
        P_DATA["HealthTelemetryRepositoryPort"]
        P_SEC["DeviceSecretStorePort"]
        P_EVT["EventPublisherPort"]
    end

    subgraph Driven["Outbound / Driven Adapters"]
        D_HK13["qcwireless_hk13 Driver"]
        D_SCALE["ble_scale_adv Driver"]
        D_BP["gatt_bp_1810 Driver"]
        D_TAPE["ble_tape_stream Driver"]
        D_ZEPP["zepp_helio_strap Driver"]
        D_WEAR["other_ble_wearable Driver"]
        A_BLEAK["Bleak / BlueZ Adapter<br/>(+ Android BluetoothGatt)"]
        A_TWIN["Virtual Digital Twin<br/>Simulators (Tests / CI)"]
        A_DB["SQLAlchemy 2.x Repo<br/>(SQLite / PostgreSQL)"]
        A_MQTT["Home Assistant MQTT<br/>& Live Event Bus"]
    end

    SS --> UC
    WEB --> UC
    AND --> UC
    CLI --> UC

    UC --> P_DRV
    UC --> P_TWIN
    UC --> P_DATA
    UC --> P_SEC
    UC --> P_EVT

    P_DRV -.-> D_HK13
    P_DRV -.-> D_SCALE
    P_DRV -.-> D_BP
    P_DRV -.-> D_TAPE
    P_DRV -.-> D_ZEPP
    P_DRV -.-> D_WEAR

    D_HK13 --> P_BLE
    D_SCALE --> P_BLE
    D_BP --> P_BLE
    D_TAPE --> P_BLE
    D_ZEPP --> P_BLE
    D_WEAR --> P_BLE

    P_BLE -.-> A_BLEAK
    P_BLE -.-> A_TWIN
    P_TWIN -.-> A_DB
    P_DATA -.-> A_DB
    P_EVT -.-> A_MQTT
```

---

## 4. Layer-by-Layer Design

### 4.1 Abstraction Layer (Inner Domain & Ports — `core/src/core/domain/` & `core/src/core/ports/`)

Pure Python dataclasses / Pydantic models and `typing.Protocol` interfaces with **no I/O, BLE, or SQLAlchemy imports**:

#### Core Domain Types (`core/domain/twin.py`)
- **`DeviceCategory` (Enum):** `wearable`, `scale`, `bp_monitor`, `tape_measure`, `pulse_oximeter`, `bgm`, `thermometer`
- **`TransportKind` (Enum):** `ble_gatt` (unencrypted GATT), `ble_gatt_encrypted` (BLE bonding/pairing or app-layer AES/auth-key GATT), `ble_passive_adv` (connectionless BLE advertisements) — **strictly local BLE only; no Health Connect or vendor cloud pulls**.
- **`InteractionMode` (Enum):**
  - `periodic_poll` (e.g., `HK13_XXXX`, Amazfit Helio Strap)
  - `passive_broadcast` (e.g., Smart Scale, broadcast Thermometer)
  - `on_demand_indication` (e.g., Blood Pressure Cuff, Pulse Oximeter, BGM)
  - `interactive_session` (e.g., Smart Body Tape Measure guided capture)
- **`OwnershipMode` (Enum):** `exclusive` (personal wearable owned by 1 active user via `device_assignments`) | `shared_session` (shared household device such as scale, BP cuff, or tape measure — registered once in `devices` and activated on-demand under the active user's account/profile during a capture session).
- **`Capability` (Enum):** Normalized feature flags (`hr_history`, `sleep_stages`, `steps_activity`, `spo2`, `stress`, `hrv`, `skin_temp`, `weight`, `body_composition`, `blood_pressure`, `body_circumference`, `glucose`, `temperature`, `battery`, `live_measure`, `live_workout`, `find_device`, `config_sync`, `clock_sync`).
- **`ConfigFieldDescriptor`:** Declarative schema per configurable key (`key`, `label`, `type` [`bool`/`int`/`enum`], `options`, `min`, `max`, `unit`) so UIs render settings dynamically without hardcoding `HK13` registers.
- **`DeviceTwin`:**
  - Identity: `device_mac` (physical BLE MAC address), `name`, `category`, `driver_id`, `transport_kind`, `interaction_mode`, `ownership_mode`
  - Shadow State: `capabilities: frozenset[Capability]`, `reported_state: dict` (battery, firmware, online, last_seen, actual configs), `desired_state: dict` (pending configs/commands), `config_schema: list[ConfigFieldDescriptor]`
  - Health: `connection_status`, `last_sync_utc`, `last_error`, `consecutive_failures`
- **`CaptureSession`:** Represents an explicit, user-triggered measurement session (`session_id`, `user_id`, `device_mac`, `driver_id`, `started_utc`, `timeout_sec`, `status`). Guarantees deterministic per-account attribution for shared devices (e.g., user taps **"Weigh Myself"**, **"Measure BP"**, or **"Start Body Measurement"** under their profile, and only then does the client listen/connect for that device).
- **`CanonicalMeasurementBatch`:** Typed container of normalized domain records (HR 5m/raw, Sleep sessions, Activity, SpO2, Stress, HRV, Weight/BodyFat, BloodPressure, BodyCircumference, Battery, etc.) tagged with `user_id`, `source_device_mac`, and `driver_id`.

#### Outbound Ports (`core/ports/`)
1. **`DeviceDriverPort` (`ports/driver.py`):**
   - Metadata properties: `driver_id`, `category`, `transport_kind`, `interaction_mode`, `supported_capabilities`, `config_schema()`.
   - `match_advertisement(adv: BleAdvertisement) -> bool`
   - `parse_advertisement(adv: BleAdvertisement) -> CanonicalMeasurementBatch | None` (for `passive_broadcast` devices)
   - `sync(conn: BleConnectionPort, twin: DeviceTwin, since_utc: int | None) -> DriverSyncOutput`
   - `reconcile_config(conn: BleConnectionPort, desired: dict, reported: dict) -> ConfigReconcileResult`
   - `execute_command(conn: BleConnectionPort, command: DeviceCommand) -> CommandResult`
2. **`BleRadioPort` & `BleConnectionPort` (`ports/ble.py`):**
   - Low-level, vendor-agnostic GATT & scan primitives (`start_passive_scan`, `connect`, `disconnect`, `read_char`, `write_char`, `subscribe`, `read_device_info`).
   - Implemented by `BleakRadioAdapter` (Linux/macOS), `AndroidBleRadioAdapter` (Kotlin), and `VirtualBleRadio` (tests).
3. **`DeviceTwinRepositoryPort` & `HealthTelemetryRepositoryPort` (`ports/repository.py`):**
   - Twin CRUD, desired/reported state updates, active-owner lookup (for `exclusive` devices), and idempotent natural-key upserts into canonical health tables.
4. **`DeviceSecretStorePort` (`ports/secrets.py`):**
   - Stores and retrieves per-device BLE auth keys / pairing material strictly outside the health database, DB backups, exports, and API payloads.
   - Implemented by `FileSecretStoreAdapter` (`chmod 600` server keyfile / Docker secret on `sync_server`), `AndroidKeystoreSecretStoreAdapter` (hardware-backed Android Keystore AES-256-GCM on `android_app`, consistent with `D-021`), and `InMemorySecretStore` in tests.
5. **`EventPublisherPort` (`ports/events.py`):**
   - Emits normalized domain events (`TwinUpdated`, `MeasurementIngested`, `CommandAcked`, `CaptureSessionCompleted`, `DeviceAlertRaised`) to MQTT / WebSockets / notifications.

---

### 4.2 Bluetooth Layer (`core/src/core/ble/` + `sync_server/` + `android_app/`)

1. **`BleRadioArbiter` (Single-Adapter Concurrency & Fault Isolation):**
   - Owns the single `asyncio.Lock` (Python) / `Mutex` (Kotlin) per physical BLE adapter so two drivers never fight over BlueZ or Android `BluetoothGatt`.
   - **Priority Queue:** `user_capture_session` / `user_command` (e.g., user tapped "Weigh Myself", "Measure BP", or "Start Tape") > `periodic_poll` (background 30-min watch sync).
   - **Scoped Passive Listening:**
     - Background passive scanning on `sync_server` tracks presence for `exclusive` `periodic_poll` wearables.
     - Shared `passive_broadcast` / `on_demand_indication` / `interactive_session` devices (scale, BP cuff, tape measure) are **only listened to when an explicit `CaptureSession` is active for a specific `user_id`**. A `CaptureSession` can be triggered from:
       1. **`android_app`** (runs directly on the phone's BLE radio and syncs canonical readings to the server),
       2. **`web_dashboard`** (`POST /api/v1/devices/{mac}/capture-sessions` writes a pending session row picked up by `sync_server` — keeping `web_dashboard` 100% decoupled from BLE hardware, consistent with `D-013`), or
       3. **Home Assistant / Voice Assistants (Google Home / Alexa via HA MQTT)** (e.g., *"I'm going to weigh myself now"* → HA publishes an MQTT capture command scoped to `user_slug` + `device_type`/`device_mac` → `sync_server` activates the listening window and publishes a completion ack for optional HA TTS confirmation).
     - Zero unsolicited household cross-talk and zero ambiguous readings.
   - **Per-Device Circuit Breaker:** Each device sync runs in an isolated task with strict timeout and exponential backoff. A failing scale, BP cuff, or second wearable can **never** starve or crash `HK13_XXXX` syncs.
2. **Driver Registry (`DriverRegistry`):**
   - Maps `driver_id -> DeviceDriverPort`.
   - **`qcwireless_hk13` Driver:** Wraps existing `core/protocol/*`, `WatchBLEClient` framing, and `SyncEngine` domain logic behind `DeviceDriverPort` with **zero protocol changes**.
   - **Encrypted / Proprietary BLE Drivers:**
     - Supports BLE bonding/pairing and app-layer auth keys (e.g., `zepp_helio_strap` or other wearables reverse-engineered via APK analysis + Android HCI snoop captures), retrieved strictly via `DeviceSecretStorePort` (`chmod 600` server keyfile / Docker secret on `sync_server`; hardware-backed Android Keystore AES-256-GCM on `android_app` — never stored in SQLite/PostgreSQL, DB backups, exports, or git).
     - All future wearables and medical devices follow the same clean-room local BLE workflow as `HK13_XXXX` — no vendor cloud apps and no Android Health Connect dependency.

---

### 4.3 Data Layer (`core/src/core/db/`)

All schema changes are **strictly additive** with safe defaults so existing `v2` databases and `HK13_XXXX` rows migrate seamlessly:

1. **Extend `devices` Table (Digital Twin Shadow):**
   - `device_type` (`String(32)`, default `'wearable'`)
   - `driver_id` (`String(64)`, default `'qcwireless_hk13'`)
   - `transport_kind` (`String(32)`, default `'ble_gatt'`)
   - `ownership_mode` (`String(24)`, default `'exclusive'`)
   - `twin_capabilities_json` (`Text`, nullable — normalized capability list)
   - `reported_state_json` (`Text`, nullable — battery, online, firmware, last_error, actual configs)
   - `config_schema_json` (`Text`, nullable — driver-declared UI config descriptors)
   - *Note:* `device_mac` remains the PK for all physical BLE devices (zero synthetic IDs needed since every device is direct local BLE).
2. **Discovery, Access Scoping & Per-Account Shared Activation:**
   - During BLE discovery/registration, the user explicitly marks the device as **Personal (`exclusive`)** or **Shared (`shared_session`)** (with sensible defaults by category: `exclusive` for wearables, `shared_session` for scales/BP cuffs/tape measures, overridable by the user).
   - **Personal (`exclusive`):** Enforces strict 1-active-owner via `device_assignments` (`uq_device_assignments_one_active`) and is **only visible/accessible to that owning profile**.
   - **Shared (`shared_session`):** Registered once in `devices` (no exclusive owner row in `device_assignments`), synced to all clients via the server directory, and **accessible to every profile on the system** without re-scanning. Add a lightweight **`capture_sessions`** table (`session_id`, `user_id`, `device_mac`, `trigger_source` [`android`/`web`/`mqtt_ha`/`cli`], `status` [`pending`/`listening`/`completed`/`expired`/`cancelled`], `timeout_sec`, `created_utc`, `completed_utc`) so `web_dashboard` and Home Assistant MQTT can hand off timed capture requests to `sync_server` cleanly without touching BLE directly. Whenever any user activates a `CaptureSession` under their active profile, the reading is saved directly with that `user_id` and `source_device_mac` — no guessing rules or unassigned staging queue needed.
3. **Canonical Health Tables (Unchanged Core Contract):**
   - Existing watch tables (`heart_rate_5m`, `sleep_sessions`, `activity_15m`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `body_weight_logs`, etc.) stay user-owned and keyed by `(user_id, source_device_mac, ...)`.
   - New wearable drivers normalize vendor data into these canonical tables (e.g., vendor sleep enums mapped to canonical stages). Higher-resolution tables (such as `heart_rate_1m`) will only be added additively **when a device that actually produces 1-minute HR arrives** (while continuing to populate `heart_rate_5m` rollups for Energy Score and multi-watch merge parity).
   - Multi-wearable merging (`core/queries/merge.py`) uses `DeviceAssignment.priority` and `preferred_roles_json` so wearing `HK13_XXXX` + another wearable simultaneously works without double-counting.

---

### 4.4 Application, Web, Sync & Mobile Interfaces

| Surface | How It Interacts with the Digital Twin | What Never Breaks |
| :--- | :--- | :--- |
| **`sync_server/`** | Loads all active `exclusive` BLE `DeviceTwin`s for periodic background sync and watches for `CaptureSession` requests (from `web_dashboard` DB handoff or Home Assistant / Google Home / Alexa MQTT commands). Routes BLE access through `BleRadioArbiter` → `SyncDeviceUseCase` / `RunCaptureSessionUseCase`. Publishes Home Assistant MQTT entities & capture-completion acks dynamically from each twin's `capabilities`. | Existing `HK13_XXXX` 10-min presence + 30-min sync + MQTT discovery topics remain identical. |
| **`web_dashboard/`** | Exposes capability-driven endpoints: `GET /api/v1/devices` (returns `DeviceTwinDTO`s), `GET/PUT /api/v1/devices/{mac}/config` (validated against `config_schema`), `POST /api/v1/devices/{mac}/commands` (validated against `capabilities`), `POST/GET/DELETE /api/v1/devices/{mac}/capture-sessions` (starts/polls/cancels timed server-side capture sessions). UI renders device cards, shared-device registry, capture triggers, and Sensor Settings dynamically from `capabilities` + `config_schema`. | Existing `/api/v1/device/config`, `/api/v1/device/find`, and `/device` page keep working via compatibility shims for `HK13_XXXX`. |
| **`android_app/`** | Mirrors the same Hexagonal split in Kotlin (`domain/twin`, `ble/arbiter`, `ble/drivers/Hk13Driver`, future `BleScaleDriver` / `BleBpDriver` / `BleTapeDriver` / `ZeppHelioDriver`). Runs local per-account `CaptureSession`s directly on the phone's BLE radio (e.g., tap **"Weigh Myself"** → listen for scale → save under active profile → push via `/api/v1/sync/mobile/push`). | Offline-first Room DB, Home Wi-Fi BLE handoff (`BleHandoffController`), and `HK13_XXXX` workout/sync flows stay untouched. |
| **`cli/` (`watchctl`) & `watch-health`** | `watchctl device list/sync/command` operates on any registered `DeviceTwin` via `DriverRegistry`. `watch-health` queries `/api/v1/health-report` (which stays device-agnostic and includes source provenance). | All existing `watchctl` flags and `watch-health` scripts keep working unchanged. |

---

## 5. Executable Digital Twins & Regression Testing Strategy

Every driver must ship with a **Virtual Digital Twin** under `core/tests/twins/`:
- **`HK13VirtualTwin`:** Replays recorded real `HK13_XXXX` 16-byte + `0xBC` BigData frames through `BleConnectionPort`.
- **`SmartScaleVirtualTwin` / `BloodPressureVirtualTwin` / `SmartTapeVirtualTwin`:** Simulates standard SIG GATT (`0x181D`, `0x1810`, etc.) and passive advertisements, including disconnects, corrupt checksums, and multi-user payloads.
- **`HelioStrapVirtualTwin` (and future BLE Wearable Twins):** Simulates encrypted BLE GATT handshakes + high-res wearable payloads (e.g., 1-min HR, REM sleep, skin temp), seeded directly from anonymized Android Bluetooth HCI snoop (`btsnoop_hci.log`) captures when onboarding a new device.

### Mandatory CI Contract Suites
1. **Golden `HK13_XXXX` Replay Gate:** Runs `HK13VirtualTwin` through the full stack and asserts identical DB rows, Energy Score, and config reconciliation before and after every architectural change.
2. **Wearable Contract Suite (Parameterized across all wearable drivers):** Verifies idempotent deduplication, canonical stage/unit normalization, and multi-wearable merge parity when worn alongside `HK13_XXXX`.
3. **Multi-Device Coexistence & Fault Isolation Suite:** Runs Watch + Scale + BP + Tape twins concurrently through `BleRadioArbiter`, injecting timeouts/errors in non-watch drivers and asserting **zero** watch sync failures or lock starvation.

---

## 6. Phased Implementation Plan

| Phase | Scope | Deliverables | Verification Gate |
| :--- | :--- | :--- | :--- |
| **Phase 0: Golden Baseline** | Freeze current `HK13_XXXX` behavior | Capture/fixture `HK13VirtualTwin` packets & end-to-end `SyncEngine` + `EnergyScore` golden assertions | `pytest` golden suite passes on current `main` before refactoring |
| **Phase 1: Core Domain, Ports & Additive DB** | Inner Hexagonal Core + DB Twin columns | `core/domain/twin.py`, `core/ports/{driver,ble,repository,events}.py`, additive `devices` twin columns (`device_type`, `driver_id`, `transport_kind`, `ownership_mode`, shadow/schema JSON) | Existing DB auto-upgrades cleanly; all existing `core` tests pass |
| **Phase 2: BLE Layer, Arbiter & `HK13` Driver** | Wrap `HK13_XXXX` behind `DeviceDriverPort` | `BleRadioArbiter`, `DriverRegistry`, `BleakRadioAdapter`, `QcWirelessHk13Driver` wrapping existing `core/protocol/*` | Phase 0 Golden `HK13` suite passes with zero diff; mock multi-device contention tests pass |
| **Phase 3: `sync_server` Multi-Device Daemon** | Port `WatchSyncDaemon` to `BleRadioArbiter` + Use Cases | Per-device fault-isolated sync tasks for `exclusive` wearables, `RunCaptureSessionUseCase` hook, capability-driven HA MQTT discovery | `sync_server` test suite + simulated multi-device coexistence test |
| **Phase 4: Web Dashboard, API & CLI Twin UI** | Capability-driven device management | `/api/v1/devices/*` twin endpoints (with legacy shims), dynamic Sensor Settings renderer, shared-device registry UI, `watchctl device` updates | Backend `pytest`/`mypy`/`ruff` + Frontend `biome`/`tsc`/`vitest` |
| **Phase 5: Android Hexagonal Mirror** | Mirror twin/driver boundary in Kotlin | `domain/twin`, `BleRadioArbiter`, `Hk13Driver`, capability-driven Settings UI, `source_device_mac`/`driver_id` in mobile sync | JUnit 5 + `MockWebServer` + `ktlint` + Gradle CI build |
| **Phase 6: Hardware Rollout Vertical Slices** | Prove the architecture end-to-end | Roll out owned shared devices in order: **1. Smart Scale** (reusing existing `body_weight_logs` from `D-019`) → **2. Smart Body Tape Measure** → **3. Blood Pressure Monitor**, each with its own driver + Virtual Twin, without touching `QcWirelessHk13Driver` | Full CI contract suite + live hardware verification per device |

---

## 7. Resolved Design Decisions

1. **100% Local Direct BLE Only (No Health Connect / Cloud Pull):** Every device—including future wearables—integrates directly over local BLE (`ble_gatt`, `ble_gatt_encrypted`, `ble_passive_adv`) using clean-room APK protocol analysis and Android Bluetooth HCI snoop (`btsnoop_hci.log`) captures as needed.
2. **Personal vs. Shared Device Scoping:** During BLE discovery, each device is marked **Personal (`exclusive`)** (accessible only to its owning profile via `device_assignments`) or **Shared (`shared_session`)** (registered once, synced across clients, and accessible to every profile on the system).
3. **Multi-Surface Per-Account `CaptureSession`:** Shared devices are listened to only during an explicit, user-scoped `CaptureSession` triggerable from **`android_app`** (local phone BLE), **`web_dashboard`** (`capture_sessions` DB handoff to `sync_server`), and **Home Assistant / Google Home / Alexa via MQTT** (voice-triggered capture + optional TTS ack).
4. **Encrypted BLE Key Security (`DeviceSecretStorePort`):** Per-device auth keys live strictly outside SQLite/PostgreSQL, DB backups, exports, and git (`chmod 600` keyfile / Docker secret on `sync_server`; hardware-backed Android Keystore AES-256-GCM on `android_app`).
5. **High-Resolution Wearable Data (YAGNI):** Keep `heart_rate_5m` as the canonical baseline today; add `heart_rate_1m` additively only when an actual 1-minute HR wearable arrives (while still populating `heart_rate_5m` rollups).
6. **Phase 6 Hardware Rollout Order:** **Smart Scale** → **Smart Body Tape Measure** → **Blood Pressure Monitor**.
