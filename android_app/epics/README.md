# Android Companion App — Master Epics & Implementation Plan

> **Target Component:** `android_app/` (Offline-First Native Kotlin + Jetpack Compose + Room Companion App)  
> **Reference Specs:** [`android_app/prd.md`](../docs/prd.md) · [`android_app/architectural_design.md`](../docs/architectural_design.md) · [`android_app/tech_stack.md`](../docs/tech_stack.md) · [`android_app/ui_design.md`](../docs/ui_design.md) · [`android_app/coding_and_testing_guidelines.md`](../docs/coding_and_testing_guidelines.md)  
> **Decisions:** `D-020`, `D-021` ([`decisions.md`](../../decisions.md))

---

## Completed Prerequisite (Phase 1 — Done on `feature/android-companion-app`)

The following server and CI/CD foundation is **already implemented and verified** (`uv run pytest`, `ruff`, `black`, `mypy`):
- Additive `client_uuid` and `deleted_utc` tombstone columns + `mobile_sync_clients` table in `core/`.
- Bidirectional mobile sync API (`POST /api/v1/sync/mobile/push` and `GET /api/v1/sync/mobile/pull`) in `web_dashboard/`.
- Path-filtered `.github/workflows/deploy.yml`, `.github/workflows/docker-publish.yml` (GHCR), `android_app/Dockerfile.builder`, and `.github/workflows/android.yml` (Obtainium GitHub Releases).

---

## Epic Dependency Flow

```mermaid
flowchart LR
    P1["Phase 1: Backend Sync API & CI/CD<br/>(Completed)"] --> E1["Epic 1: Scaffold,<br/>Toolchain & Design System"]
    E1 --> E2["Epic 2: Local Persistence,<br/>Prefs & Offline Data"]
    E2 --> E3["Epic 3: Bidirectional Sync,<br/>Handoff, Onboarding & Settings"]
    E3 --> E4["Epic 4: Offline Logs<br/>(Notes & Body)"]
    E3 --> E5["Epic 5: Direct BLE (HK13_XXXX)<br/>& Watch Controls"]
    E4 --> E6["Epic 6: Today Dashboard,<br/>Charts & v1.0 Release"]
    E5 --> E6
    E6 --> E7["Epic 7: UI Polish, Watch Controls<br/>& Battery Insights"]
    E7 --> E8["Epic 8: Diet Core Schema,<br/>Sync API & Room Layer"]
    E8 --> E9["Epic 9: Android Logs→Diet UI,<br/>Goal Modes & Smart Picker"]
    E9 --> E10["Epic 10: CameraX Barcode,<br/>EN/JP OCR & Vision AI"]
    E8 --> E11["Epic 11: Web /diet, 24h Meal<br/>Markers & watch-health Skill"]
    E7 --> E12["Epic 12: Workout Core Schema,<br/>0x77/0x78 BLE & Room Sync"]
    E12 --> E13["Epic 13: Android Workout Tab,<br/>Schedule & Active Checklist"]
    E13 --> E14["Epic 14: Strength Per-Set UI<br/>& Cardio 0x77/0x78 Live HR"]
    E12 --> E15["Epic 15: Web /workouts, 24h<br/>Overlays & AI Plan Builder"]
    E7 --> E16["Epic 16: Top-Right Profile Header<br/>& Watch-in-Settings"]
    E10 --> E17["Epic 17: Unified Snap/Scan<br/>& Meal Photo Inbox"]
    E11 --> E17
    E10 --> E18["Epic 18: Direct Mobile<br/>Open Food Facts (Per-Profile)"]
```

---

## Epic Review, Automated Unit Tests & On-Device Testing Gate

Every epic enforces two complementary verification gates before moving on:
1. **Automated Unit Test Gate (JVM / CI):** Every epic defines explicit **Automated Unit Test Criteria** run via `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug` (JUnit 5, `kotlinx-coroutines-test`, `MockWebServer`, `room-testing` + Robolectric, `compose-ui-test-junit4`) — including a reusable **`FakeWatchSimulator` + `FakeGattTransport`** mock Bluetooth generator that synthesizes valid `HK13_XXXX` 16-byte & `0xBC` BigData packets (and fault scenarios) so BLE sync, live measurements, Room ingestion, and UI rendering are 100% automatically verifiable without physical hardware.
2. **On-Device APK Testing Gate:** Every epic produces a buildable APK (GitHub Actions artifact / rolling `android-latest` Obtainium pre-release) with a **User Acceptance Criteria (On-Device APK Testing)** checklist inside that epic's `README.md` so you can test on your Android 15–17 phone and report feedback immediately.

---

## Master Epic Index (Planned / Active)

> **Completed / Archived Epics (Phase 1 & Epics 1–16):** All prior epics (50 stories across Epics 1–16) are completed and archived in [`done/README.md`](./done/README.md).

| Epic | Title | Stories | Status |
| --- | --- | --- | --- |
| [Epic 17](./epic-17-meal-photo-inbox-and-unified-snap/README.md) | Unified Snap / Scan & Meal Photo Inbox (Multi-Angle + GPS + AI Skill) | 5 | `[x]` Completed |
| [Epic 18](./epic-18-direct-mobile-open-food-facts/README.md) | Direct Mobile Open Food Facts Barcode Lookup (Per-Profile Setting) | 3 | `[x]` Completed |
