# Epic 27: Amazfit Helio Strap — Android Companion App Support (Milestone 2)

**Status:** `Completed`

## Goal
Bring full local BLE Amazfit Helio Strap support to **`android_app/`** alongside `HK13_XXXX`—implementing a pure-Kotlin `ZeppHelioDriver` (NIST B-163 ECDH, Channel V2, `o4g` AES-128-ECB, GDSP Mod `75`) with Android Keystore `authKey` storage, Room + mobile sync for high-res &amp; new biometric metrics, standard BLE HRS `0x2A37` 1 Hz live cardio HR streaming, and driver-aware Watch Settings, Alarms, and Charts UI.

> **Roadmap Spec:** [`roadmap/ble_amazfit_helio_strap.md`](../../roadmap/ble_amazfit_helio_strap.md)  
> **Depends On:** [Epic 25](../epic-25-helio-strap-high-res-schema-and-analytics/README.md) · [Epic 26](../epic-26-helio-strap-web-dashboard/README.md)  
> **Scope:** `android_app/` + `core/src/core/sync/mobile.py` (additive mobile sync payloads)

---

## Story Dependency Flow

```mermaid
flowchart LR
    S1["Story 27.1<br/>Kotlin ZeppHelioDriver &amp;<br/>Keystore authKey Storage"] --> S2["Story 27.2<br/>Room High-Res Sync &amp;<br/>0x2A37 Live Cardio HR"]
    S2 --> S3["Story 27.3<br/>Helio Pairing, Settings,<br/>Alarms &amp; Charts UI"]
```

## Stories

| Story | Scope | Title | Status |
| --- | --- | --- | --- |
| [Story 27.1](./story-27.1-android-zepp-ble-driver-and-keystore-auth.md) | `android_app/` | Pure-Kotlin `ZeppHelioDriver` (B-163 ECDH, Channel V2, GDSP Mod `75`), `WearableDriverRegistry` &amp; Keystore `authKey` | `[x]` Completed |
| [Story 27.2](./story-27.2-android-room-high-res-sync-and-live-2a37-cardio.md) | `android_app/`, `core/` | Room Migration, Mobile Push/Pull for High-Res &amp; New Metrics &amp; `0x2A37` 1 Hz Live Cardio HR | `[x]` Completed |
| [Story 27.3](./story-27.3-android-helio-pairing-settings-alarms-and-charts.md) | `android_app/` | Settings → Watch Pairing/Key Setup, Dynamic Helio Settings &amp; Alarms UI, and Skin Temp / High-Res Detail Charts | `[x]` Completed |

---

## Automated Verification Gate
- Android: `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`
- Backend sync contract: `uv run pytest core/ web_dashboard/`

## User Acceptance Criteria (On-Device APK)
- [ ] Pair Amazfit Helio Strap in `Settings → Watch` (enter 16-byte `authKey`, stored in Android Keystore) while keeping `HK13_XXXX` working.
- [ ] Away-from-home BLE pull syncs Helio Strap telemetry to Room and pushes cleanly to the home server upon reconnect.
- [ ] Start a Cardio workout in `Workout` tab and verify smooth 1 Hz live HR streaming over standard BLE `0x2A37`.
- [ ] Toggle Helio Strap health settings, manage alarms, trigger Find Device vibration, and inspect 1-min HR, Skin Temp, Respiratory Rate, and BioCharge/PAI on-device.
