# Android Companion App Rules (`android_app/AGENTS.md`)

These rules extend the repository root [`AGENTS.md`](../AGENTS.md) whenever you are implementing or modifying anything under `android_app/` or executing Android epics/stories in [`epics/`](./epics/README.md).

---

## 1. Mandatory Pre-Flight Reading (Every New Session)
Before writing any code or making design choices for an Android epic or story, read:
1. **Working Context:** [`android_app/docs/notes.md`](./docs/notes.md) and [`android_app/docs/decisions.md`](./docs/decisions.md) (plus root [`notes.md`](../notes.md) and [`decisions.md`](../decisions.md)).
2. **Local Environment (gitignored, if present):** [`android_app/LOCAL_ENV.md`](./LOCAL_ENV.md) (copied from [`LOCAL_ENV.md.template`](./LOCAL_ENV.md.template)) for machine-specific Android Studio, Android SDK, JDK, and wireless `adb` install settings.
3. **Product & Architecture Specs:** [`android_app/docs/prd.md`](./docs/prd.md), [`android_app/docs/architectural_design.md`](./docs/architectural_design.md), and [`android_app/docs/tech_stack.md`](./docs/tech_stack.md).
4. **UI & Engineering Standards:** [`android_app/docs/ui_design.md`](./docs/ui_design.md) and [`android_app/docs/coding_and_testing_guidelines.md`](./docs/coding_and_testing_guidelines.md).
5. **Active Scope:** The active epic [`epics/<epic>/README.md`](./epics/README.md) and story file `android_app/epics/<epic>/story-X.Y-*.md`.
6. **Cross-Boundary Contracts (when relevant):**
   - Server sync contract: [`core/src/core/sync/mobile.py`](../core/src/core/sync/mobile.py) and [`web_dashboard/backend/src/web_dashboard/routers/mobile_sync.py`](../web_dashboard/backend/src/web_dashboard/routers/mobile_sync.py).
   - Watch BLE protocol: [`docs/bluetooth_spec.md`](../docs/bluetooth_spec.md) and `core/src/core/protocol/`.

---

## 2. Non-Negotiable Architecture & UI Guardrails
- **Platform & Stack (`tech_stack.md` / `AD-002`):**
  - Target `minSdk = 35`, `compileSdk = 37`, `targetSdk = 37`, JDK 21, Gradle Kotlin DSL + `gradle/libs.versions.toml`.
  - Use **Room + KSP** (with `exportSchema = true`), **Jetpack DataStore**, **Android Keystore AES-GCM** (never deprecated `EncryptedSharedPreferences`), **Retrofit + OkHttp + `kotlinx-serialization-json`**, **Vico + Compose `Canvas`**, **Coil 3**, **Haze**, **Native `BluetoothGatt`**, and **Manual `AppContainer` DI** (no `WorkManager` background sync in MVP v1 per `AD-005`, no Hilt, no Firebase, no Google Play Services, no WebViews).
- **Offline-First & Sync Integrity (Foreground-Only per `AD-005`):**
  - Every UI mutation writes immediately to Room with `syncState = "PENDING_PUSH"` and `updatedUtc = clock.nowEpochSeconds()`, then triggers a non-blocking foreground `SyncCoordinator.triggerForegroundSync()` when the app is open and reachable. Never block UI on network, and do not schedule periodic background sync jobs.
  - Never hard-delete synced user-editable rows locally; set `deletedUtc` + `PENDING_PUSH`. All UI `SELECT` queries **must** filter `WHERE deleted_utc IS NULL`.
  - Generate `UUID` `clientUuid` on create for `body_weight_logs` and `body_height_logs`.
  - Store profile avatars only as `256×256` EXIF-stripped WebP files under `context.filesDir/avatars/` (never SQLite BLOBs, never `cacheDir`).
  - `RetentionPruner` must **never** delete rows with `syncState = "PENDING_PUSH"`.
- **UI & Visual Parity (`ui_design.md`):**
  - Keep Material You `dynamicColor = false` so Dark (`#090C12`) and Light (`#F8FAFC`) palettes match `web_dashboard/frontend/src/index.css` 1:1 via `WatchTheme.colors.*` (no raw hex colors in feature screens).
  - Apply `fontFeatureSettings = "tnum"` to all changing numeric readouts.
  - **Zero Fabricated Metrics:** Never display `0 bpm`, `0%`, or fake placeholders when telemetry is missing; render explicit empty states or `—`.
  - **Localization-Ready String Resources (`AD-007`):** Put all user-facing UI strings and plurals in `app/src/main/res/values/strings.xml` and reference them via `stringResource(R.string.*)` / `pluralStringResource(R.plurals.*)` — never hardcode user-visible prose in Kotlin/Compose files.
- **BLE Hardware Safety (`HK13_XXXX`):**
  - Keep `ble/protocol/` **100% pure Kotlin** (zero `android.*` imports) and cross-check against `core/tests/` golden hex vectors.
  - Serialize all `BluetoothGatt` calls through a single `Mutex` + `CompletableDeferred` queue with `20s` connect timeout + 1 retry (`D-012`).
  - Always send `0x6A` stop in `finally` / `DisposableEffect.onDispose` / `ON_STOP` when exiting or backgrounding Live Measurements.
  - Respect `BleHandoffController` (pause automatic foreground Phone BLE on Home Wi-Fi / LAN; allow manual `Force Phone BLE Sync` override).
- **Testability & Privacy:**
  - Inject `Clock` and `CoroutineDispatchers` everywhere testable; never use `GlobalScope`, `runBlocking`, real network, real BLE, or `Thread.sleep(...)` in unit tests.
  - Use `FakeWatchSimulator` + `FakeGattTransport` to generate synthetic `HK13_XXXX` Bluetooth frames for automated JVM testing, and `MockWebServer` for HTTP contract tests.
  - Redact `Authorization` headers in HTTP logging and never commit real MACs, device names, IPs, URLs, or tokens (root `AGENTS.md` Rule 7).

---

## 3. Local-First Build & Pre-Commit Verification Gate
- **Prefer Local Android SDK & JDK 21:** Run Gradle build, lint, and unit-test tasks **directly on the local host** using the already-installed Android SDK (`ANDROID_HOME` / `local.properties`) and JDK 21 (`JAVA_HOME`). Read [`android_app/LOCAL_ENV.md`](./LOCAL_ENV.md) (gitignored, if present) for local Android Studio / SDK / `adb` paths and wireless phone installation instructions.
- **Direct On-Device Wireless Install:** When building for on-device testing, follow [`android_app/LOCAL_ENV.md`](./LOCAL_ENV.md) (if present) to build and install directly to the user's phone over Wireless Debugging (`./gradlew installDebug` or `adb install -r`).
- **Do Not Remote-SSH / Remote-Docker Directly:** Never SSH into a remote machine or run remote Docker builds during local development; `android_app/Dockerfile.builder` is reserved for CI/CD (`.github/workflows/android.yml`) or explicit local Docker requests.
- Per root `AGENTS.md` Rule 5, never install new host packages (`brew install`, etc.) — use only already-installed local SDK/JDK tools.

```bash
# Auto-format Kotlin & Compose files in place
./gradlew ktlintFormat

# Full mandatory verification gate (must pass before completing any story)
./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug
```

---

## 4. Story & Epic Completion Checklist
1. **Keep Docs & Decisions Updated:** Update [`android_app/docs/notes.md`](./docs/notes.md) with new implementation notes and append Android technical/architectural decisions (`AD-XXX`) to [`android_app/docs/decisions.md`](./docs/decisions.md).
2. **Preserve Evidence:** Save command/test logs in `android_app/epics/<epic>/artifacts/story-X.Y-<desc>.<ext>` and link them in the story's `## Evidence & Artifacts` section (root Rule 2).
3. **Sync Status in All 3 Places:** Update `Todo` (`[ ]`) / `Ongoing` (`[~]`) / `Completed` (`[x]`) in the story file, epic `README.md`, and [`epics/README.md`](./epics/README.md) (root Rule 4).
4. **Epic On-Device Testing Gate:** At the end of each epic, verify all **Automated Unit Test Criteria** pass, confirm the APK builds cleanly, and present the epic's **User Acceptance Criteria (On-Device APK Testing)** checklist so the user can test on their Android phone and give feedback before starting the next epic.
