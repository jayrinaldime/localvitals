# Epic 2: Omron Smart Scale UI Redesign, Independent Profile Units & Rating Badges

**Status:** `Completed`

## Goal
Overhaul the Omron `KRD-703T` / `HBF-702T` user experience across **Core/Backend**, **Android (`android_app/`)**, and **Web (`web_dashboard/`)** so every one of the **14 decoded hardware metrics** (`D-029`), **9 derived metrics**, and **4-bit hardware rating badges** (`Low / Normal / High / Very High`) is surfaced cleanly, each user profile can independently choose **Weight (`kg | lb`)**, **Height (`cm | ft/in`)**, and **Body Tape (`cm | in`)** units, mixed `Scale + Manual` weigh-ins behave seamlessly, and Web `/body` + `/device` achieve first-class **Dark & Light Mode** semantic theme parity.

> **Finalized Specs:** [`roadmap/done/ble_body_weight_scale.md`](../../roadmap/done/ble_body_weight_scale.md) (Phase 5B) · [`docs/omron_krd703t_spec.md`](../../docs/omron_krd703t_spec.md)

## Story Dependency Flow

```mermaid
flowchart LR
    S1["Story 2.1<br/>Profile Units &amp; Omron Rating Codes"] --> S2["Story 2.2<br/>Android Body &amp; Scale Settings Redesign"]
    S1 --> S3["Story 2.3<br/>Web /body, /device &amp; Light/Dark Parity"]
```

## Stories

| Story | Scope | Title | Status |
| --- | --- | --- | --- |
| [Story 2.1](./story-2.1-profile-units-and-omron-rating-codes.md) | `core/`, `web_dashboard/backend/` | Independent Per-Profile Units (`weight_unit`, `height_unit`, `tape_unit`), 4-Bit Omron Rating Codes &amp; Mixed-Mode Queries | `[x]` Completed |
| [Story 2.2](./story-2.2-android-body-scale-redesign-and-settings.md) | `android_app/` | Android Body Tab Redesign, 3-Tab Scale Detail Sheet, Weigh-In Detail Sheet, Profile Units &amp; Settings → Smart Scale | `[x]` Completed |
| [Story 2.3](./story-2.3-web-body-scale-redesign-and-theme-parity.md) | `web_dashboard/frontend/` | Web `/body` `Weight &amp; Scale` Redesign, `/device` `SmartScalesCard` Upgrade &amp; Dark/Light Mode Theme Parity | `[x]` Completed |

## Automated Verification Gate
- **Backend/Core:** `uv run pytest core/ web_dashboard/backend/`, `uv run ruff check .`, `uv run black --check .`, `uv run mypy`.
- **Web Frontend:** `npm run build` (`tsc --noEmit && vite build`), Biome lint, and visual verification in **both Dark Mode and Light Mode** on `/body` and `/device`.
- **Android:** Local JDK 21 + Android SDK `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.
