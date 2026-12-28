# LocalVitals — Master Epics & Implementation Index

> **Scope:** Unified epic index spanning cross-component platform epics (`core/`, `sync_server/`, `cli/`, `web_dashboard/`, `android_app/`, `skills/health-coach/`) and `android_app/`-specific epics.  
> **Decisions:** [`docs/decisions.md`](../docs/decisions.md) (`D-020`–`D-022`, `D-027`–`D-031`) · [`android_app/docs/decisions.md`](../android_app/docs/decisions.md)

---

## Active / Planned Epics

> **All completed epics are archived in [`done/`](./done/README.md):**
> - **Android Companion App Epics 1–18 (58 stories):** [`done/README.md`](./done/README.md)
> - **Platform Epics 19–21:** [Epic 19 (BLE Smart Scale)](./done/epic-19-ble-smart-scale/README.md) · [Epic 20 (Omron Scale UI Redesign)](./done/epic-20-omron-scale-ui-redesign/README.md) · [Epic 21 (BLE Body Tape Measure)](./done/epic-21-ble-body-tape-measure/README.md)

| Epic | Title | Stories | Status |
| --- | --- | --- | --- |
| [Epic 22](./epic-22-server-lan-auto-discovery/README.md) | Server LAN Auto-Discovery (mDNS / DNS-SD &amp; UDP Fallback) | 3 | `[~]` Ongoing |
| [Epic 23](./epic-23-helio-strap-protocol-and-decoders/README.md) | Amazfit Helio Strap: Protocol Investigation, Decoders &amp; Clean-Room Spec (Phase 0) | 3 | `[x]` Completed |
| [Epic 24](./epic-24-helio-strap-core-driver-and-sync-server/README.md) | Amazfit Helio Strap: Core Wearable Driver, Multi-Watch `sync_server` &amp; CLI (Milestone 1) | 3 | `[x]` Completed |
| [Epic 25](./epic-25-helio-strap-high-res-schema-and-analytics/README.md) | Amazfit Helio Strap: High-Resolution Schema, Auto-Workouts &amp; Analytics (Milestone 2) | 3 | `[x]` Completed |
| [Epic 26](./epic-26-helio-strap-web-dashboard/README.md) | Amazfit Helio Strap: Web Dashboard Dynamic Controls &amp; High-Res Charts (Milestone 2) | 2 | `[x]` Completed |
| [Epic 27](./epic-27-helio-strap-android-companion/README.md) | Amazfit Helio Strap: Android Companion App Support (Milestone 2) | 3 | `[x]` Completed |
| [Epic 28](./epic-28-helio-strap-android-wiring-and-decoder-fixes/README.md) | Amazfit Helio Strap: Android End-to-End Wiring &amp; Live Overnight Decoder Fixes | 5 | `[~]` Ongoing |
| [Epic 29](./epic-29-helio-strap-web-pairing-and-ble-wiring/README.md) | Amazfit Helio Strap: Web Dashboard Pairing, Auth Key &amp; Backend BLE Driver Wiring | 4 | `[x]` Completed |

<details>
<summary>Amazfit Helio Strap Epic Dependency Flow (Epics 23–29)</summary>

```mermaid
flowchart LR
    E23["Epic 23 (Phase 0)<br/>Protocol Decoders,<br/>Spec &amp; Golden Fixtures"] --> E24["Epic 24 (Milestone 1)<br/>Core Driver, Multi-Watch<br/>sync_server &amp; CLI"]
    E24 --> E25["Epic 25 (Milestone 2)<br/>High-Res Schema,<br/>Auto-Workouts &amp; Coach"]
    E25 --> E26["Epic 26 (Milestone 2)<br/>Web Dashboard Controls<br/>&amp; High-Res Charts"]
    E25 --> E27["Epic 27 (Milestone 2)<br/>Android Zepp Driver,<br/>0x2A37 Cardio &amp; UI"]
    E26 --> E27
    E27 --> E28["Epic 28<br/>Android End-to-End Wiring<br/>&amp; Overnight Decoder Fixes"]
    E26 --> E29["Epic 29<br/>Web Pairing, Auth Key<br/>&amp; Backend BLE Wiring"]
```

</details>

---

## Completed (`done/`)

### Platform Epics (19–21)

| Epic | Title | Stories | Status |
| --- | --- | --- | --- |
| [Epic 19](./done/epic-19-ble-smart-scale/README.md) | Bluetooth Smart Scale Integration (Omron `KRD-703T` / `HBF-702T`) | 6 | `[x]` Completed |
| [Epic 20](./done/epic-20-omron-scale-ui-redesign/README.md) | Omron Smart Scale UI Redesign, Independent Profile Units &amp; Rating Badges | 3 | `[x]` Completed |
| [Epic 21](./done/epic-21-ble-body-tape-measure/README.md) | Bluetooth Smart Body Tape Measure (Renpho `R-Y002`) | 4 | `[x]` Completed |

### Android Companion App Epics (1–18)

> **Target Component:** `android_app/` (Offline-First Native Kotlin + Jetpack Compose + Room Companion App)  
> **Reference Specs:** [`android_app/docs/prd.md`](../android_app/docs/prd.md) · [`android_app/docs/architectural_design.md`](../android_app/docs/architectural_design.md) · [`android_app/docs/tech_stack.md`](../android_app/docs/tech_stack.md) · [`android_app/docs/ui_design.md`](../android_app/docs/ui_design.md) · [`android_app/docs/coding_and_testing_guidelines.md`](../android_app/docs/coding_and_testing_guidelines.md)  
> **Full Index:** [`done/README.md`](./done/README.md) (18 epics, 58 stories, all `[x]` Completed)

<details>
<summary>Android Epic Dependency Flow (Phase 1 &amp; Epics 1–18)</summary>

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

</details>

---

## Epic Review, Automated Tests & Acceptance Gate

Every epic enforces two complementary verification gates before moving on:
1. **Automated Unit Test & Lint Gate:** Every story/epic defines explicit **Automated Unit Test Criteria** verified via the touched component's test/lint suite (`uv run pytest`, `ruff`, `black`, `mypy` for Python; `bun run build` / `tsc` / Biome for Web; `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` for Android, including `FakeWatchSimulator` + `FakeGattTransport` for synthetic BLE verification).
2. **User Acceptance / On-Device Testing Gate:** At the end of each epic, preserve verifiable evidence in `epics/<epic>/artifacts/` (or `epics/done/<epic>/artifacts/`), synchronize statuses across all 3 places (story file, epic `README.md`, and this `epics/README.md`), and present the epic's **User Acceptance Criteria** checklist (including on-device APK testing for Android epics) before starting the next epic.
