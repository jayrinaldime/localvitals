# Story 6.3: End-to-End Verification, Signed v1.0.0 Obtainium Release & Docs

**Epic:** [Epic 6 — Today Dashboard, Interactive Charts & v1.0 Release](./README.md)  
**Status:** `Ongoing`

## Scope
Run the full automated CI/CD verification gate, perform end-to-end offline/online bidirectional sync & live `HK13_XXXX` Home/Away hardware verification, publish the signed `android-v1.0.0` GitHub Release for Obtainium OTA distribution, and update repository documentation (`roadmap/`, `notes.md`, `decisions.md`).

## Tasks
- [ ] Run full local & Dockerized CI verification suite inside `android_app/Dockerfile.builder`:
  - `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`
  - Verify `.github/workflows/android.yml` passes cleanly on the self-hosted Linux runner with signing secrets configured.
- [ ] Execute End-to-End Verification Matrix (saving redacted evidence logs to `android_app/epics/done/epic-06-dashboard-charts-release/artifacts/`):
  1. **Fresh Onboarding (Existing Server):** Connect via LAN → pick profile → pull 30d history → verify Today KPIs & avatar match `web_dashboard`.
  2. **Offline Concurrent Edit Merge:** Turn on Airplane Mode → edit `daily_notes` tags/notes + log weight on phone → edit `daily_notes` sleep times on `web_dashboard` → reconnect phone → verify both edits merged cleanly with zero loss and weight appeared on web.
  3. **Home vs Away BLE Handoff:** Verify Phone BLE is paused on Home Wi-Fi; disconnect from Home Wi-Fi → verify Phone BLE syncs `HK13_XXXX`, Find Watch vibrates, Live HR/SpO2 starts & stops cleanly (`0x6A`), and away telemetry uploads to server & recomputes Energy Score.
  4. **Retention Pruning & Theme:** Switch retention (`1M` ↔ `3M`) and Theme (`System` / `Light` / `Dark`) → verify `PENDING_PUSH` rows are never pruned.
- [ ] Tag and publish `android-v1.0.0` GitHub Release (`watch-companion.apk`) and verify automatic install/update detection in **Obtainium**.
- [ ] Update repository documentation per `AGENTS.md`:
  - Move `roadmap/android_mobile_app.md` to `roadmap/done/android_mobile_app.md` and update `roadmap/README.md` (`AGENTS.md` Rule 8).
  - Update `notes.md` and `android_app/architectural_design.md` Phase status table.
  - Record any final release decisions in `decisions.md` (`AGENTS.md` Rule 3).
  - Run a final privacy scan across all tracked files (`AGENTS.md` Rule 7).

## Acceptance Criteria
- Signed `android-v1.0.0` release APK is live on GitHub Releases and installs/updates cleanly via Obtainium.
- All E2E verification scenarios pass with zero data loss or leaked private identifiers.
- All Epic & Story statuses are synchronized across story files, epic READMEs, and `epics/README.md`.

## Evidence & Artifacts
- `BleToDashboardEndToEndTest` (`FakeWatchSimulator` → `WatchBleManager` → Room → `TodayViewModel` & `MetricChartBuilder`, 1/1 passed): [`story-6.3-ble-to-dashboard-e2e-tests.xml`](./artifacts/story-6.3-ble-to-dashboard-e2e-tests.xml)
- Full local Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`, 129/129 passed): [`story-6.1-6.2-gradle-verification-gate.txt`](./artifacts/story-6.1-6.2-gradle-verification-gate.txt)
- *(Live-hardware E2E matrix, CI `Dockerfile.builder` run, and Obtainium `android-v1.0.0` release verification remain user-run.)*
