# Epic 3: Bidirectional Server Sync, Onboarding & Settings

**Status:** `Completed`

## Goal
Implement the HTTP sync client (Retrofit + OkHttp + `kotlinx-serialization-json`) with Local LAN → Remote/VPN automatic fallback and `BleHandoffController`, the foreground-triggered bidirectional `SyncCoordinator` (LWW + `daily_notes` field-level merge, tombstones, avatar sync, and `RetentionPruner` hook — no background `WorkManager` per `AD-005`), the complete Flow A First-Launch Onboarding Wizard, and the Settings tab (including Profile/Avatar editing, Server/Token config, Home Wi-Fi, Retention, Theme, Version, and `AboutLibraries` Open-Source Licenses).

## Storyboard — Flow A Onboarding & Sync Loop

```mermaid
flowchart TD
    A["Welcome Screen"] -->|"Connect to Home Server"| B["Server Setup (1/3)<br/>LAN URL · Optional VPN · Token<br/>Live Test Connection Card"]
    B -->|"GET /api/v1/users OK"| C["Profile, Home Wi-Fi & Retention (2–3/3)<br/>Pick Profile · Use Current SSID · 1M..3Y"]
    C --> D["Initial Sync Overlay<br/>Paginated GET /api/v1/sync/mobile/pull"]
    D --> E["Today Dashboard<br/>(Populated or Empty State)"]

    A -->|"Start Offline on This Phone"| F["Create Local Profile<br/>Name · Units · Timezone"]
    F --> E
```

- **Seamless Dual-Endpoint Routing:** Automatically prefers Local Home LAN URL when reachable, falling back to optional Remote/VPN URL when away from home.
- **Zero-Modal Conflict Resolution:** `daily_notes` merges non-destructively at the field level; all other mutable tables use `updated_utc` LWW + `deleted_utc` tombstones.
- **Instant Settings Feedback:** Theme changes, retention changes, and profile photo updates (via Android Photo Picker) reflect immediately and queue sync safely.

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 3.1](./story-3.1-retrofit-api-client-and-lan-vpn-routing.md) | Retrofit API Client, Bearer Auth & LAN/VPN Routing | `[x]` Completed |
| [Story 3.2](./story-3.2-sync-coordinator-conflict-merge-and-lifecycle.md) | SyncCoordinator, Conflict Merger & Foreground Sync Lifecycle | `[x]` Completed |
| [Story 3.3](./story-3.3-onboarding-wizard-and-initial-sync-ui.md) | First-Launch Onboarding Wizard & Initial Sync Overlay | `[x]` Completed |
| [Story 3.4](./story-3.4-settings-screen-profiles-and-diagnostics.md) | Settings Tab, Profile/Avatar Editor & Open-Source Licenses | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)

Run via `./gradlew testDebugUnitTest` (JUnit 5 + `kotlinx-coroutines-test` + OkHttp `MockWebServer` + Robolectric):
- [x] **HTTP Contract & LAN → VPN Fallback:** `MockWebServer` tests verify push/pull JSON serialization, Bearer `Authorization` header injection (and log redaction), `401`/`500` error handling without corrupting Room, paginated pull (`cursor`/`has_more`), and automatic LAN timeout → Remote/VPN fallback.
- [x] **Conflict Merge & Tombstones:** Pure JUnit 5 tests verify `daily_notes` non-destructive field-level merge (phone tags + server sleep timestamps both preserved), `updated_utc` LWW on same-field collisions, and `deleted_utc` tombstone precedence.
- [x] **Sync Lifecycle & Avatar Sync:** `SyncCoordinator` tests verify `PENDING_PUSH` → push → `SYNCED` → pull → `RetentionPruner` ordering, offline queuing on network failure, and bidirectional avatar upload/download/delete based on `avatar_updated_utc`.
- [x] **Onboarding & Settings UI Tests:** ViewModel & Robolectric Compose UI tests verify invalid URL/token error state, valid LAN server profile listing, offline-only local profile path, Theme/Retention updates, and `PENDING_UPLOAD` avatar state.

## User Acceptance Criteria (On-Device APK Testing)

Install the Epic 3 APK on your Android 15–17 phone (fresh install or cleared app data) and verify:
- [ ] **Onboarding — Validation:** Enter an intentionally wrong URL or bad API token on Step 1 → tap `Test Connection` → confirm a clear, actionable error message appears and blocks accidental misconfiguration.
- [ ] **Onboarding — Live Home Server Connect:** Enter your real Local Home Server URL (and optional VPN URL + Bearer token) → confirm live card shows `✓ Connected (LAN · v2 schema)` and lists your server profiles.
- [ ] **Profile, Home Wi-Fi & Initial Sync:** Select your profile, set Home Wi-Fi SSID (`Use as Home Wi-Fi`), choose retention (`1M`), and tap `Sync & Open Dashboard` → confirm the Initial Sync overlay completes and the top pill shows `● Home · Synced`.
- [ ] **Offline-Only Onboarding Path:** (Optional secondary check or after clearing data) Turn on Airplane Mode → tap `Start Offline on This Phone` → create a local profile → confirm app opens cleanly with `○ Local Only` status pill.
- [ ] **Settings Tab & Avatar Sync:** In `Settings`, test switching Theme (`System` / `Light` / `Dark`) for instant visual change, change Retention window and check `Local DB` size, update your profile photo via Photo Picker and confirm it syncs to `web_dashboard`, open `Open-Source Licenses` offline, and tap `Sync with Server`.
- [ ] **LAN → VPN / Offline Fallback:** Turn off Wi-Fi → verify app automatically falls back to your Remote/VPN URL (`● Away · VPN Synced`) if configured, or displays `● Offline` cleanly without crashes when unreachable.

## Out of Scope
- Daily Notes & Body Weight/Height full CRUD screens (Epic 4).
- Direct Bluetooth LE `HK13_XXXX` communication (Epic 5).
- Populated Today dashboard charts (Epic 6).
