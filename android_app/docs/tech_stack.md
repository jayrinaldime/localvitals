# Technology Stack & Library Guide: Android Companion App (`android_app/`)

> **Status:** Approved Stack (Ready for Phase 2 Implementation)  
> **Date:** 2026-12-05  
> **Companion Docs:** [`prd.md`](./prd.md) · [`architectural_design.md`](./architectural_design.md) · [`coding_and_testing_guidelines.md`](./coding_and_testing_guidelines.md) · [`ui_design.md`](./ui_design.md) · [`Dockerfile.builder`](./Dockerfile.builder)  
> **Decisions Reference:** [`../decisions.md`](../../decisions.md) (`D-020`, `D-021`)

---

## 1. Guiding Constraints

Every library choice in `android_app/` follows five project constraints:
1. **Offline-First & Zero Telemetry:** No Firebase, no Google Play Services dependencies, no third-party analytics, and zero cloud lock-in.
2. **Modern Android Only (`minSdk = 35` / Android 15+):** Targeting Android 15–17 (`compileSdk = 37`, `targetSdk = 37`) eliminates legacy pre-Android 13 BLE, storage, and UI compatibility bloat.
3. **Lean & Fast Dockerized Builds:** Minimize unnecessary annotation processors and heavy dependencies so self-hosted Docker CI builds ([`Dockerfile.builder`](./Dockerfile.builder)) stay fast and reproducible.
4. **Compile-Time Safety:** Prefer compile-time checked schemas, routes, and serialization (Room KSP, Navigation Compose `@Serializable` routes, `kotlinx-serialization`) over runtime reflection.
5. **1:1 Visual Parity with `web_dashboard/`:** Native 60/120 fps Jetpack Compose UI with custom Dark/Light palettes matching `web_dashboard/frontend/src/index.css` (no WebViews).

---

## 2. Platform, SDK & Build Toolchain

| Layer | Technology | Notes |
| --- | --- | --- |
| **Language** | **Kotlin** | Native Android, coroutines-first, null-safe. |
| **Build System** | **Gradle (Kotlin DSL)** + **Version Catalog** (`gradle/libs.versions.toml`) | Centralized dependency & plugin version pinning. |
| **Code Generation** | **KSP (Kotlin Symbol Processing)** | Used by Room (`room-compiler`); avoids legacy `kapt` overhead. |
| **Android SDK** | `minSdk = 35`, `compileSdk = 37`, `targetSdk = 37` | Built with **JDK 21** inside [`Dockerfile.builder`](./Dockerfile.builder). |

---

## 3. Core Application Libraries

| Layer | Library / Approach | Why We Chose It | Alternatives Considered |
| --- | --- | --- | --- |
| **UI Framework** | **Jetpack Compose (BOM)** + **Material 3** | Declarative UI with built-in `PullToRefreshBox`, `SingleChoiceSegmentedButtonRow`, `FilterChip`, `TimePicker`, `ModalBottomSheet`, edge-to-edge `WindowInsets`, and tabular numerals (`tnum`). | XML Views (legacy boilerplate). |
| **Navigation** | **Navigation Compose** (type-safe `@Serializable` routes) | Compile-time safe arguments between 4 bottom-bar tabs (`Today`, `Logs`, `Watch`, `Settings`), onboarding flow, and metric detail screens. | String-based routes (error-prone). |
| **Frosted Nav Pill** | **Haze (`dev.chrisbanes.haze`)** | Lightweight Compose-native live backdrop blur for the floating translucent bottom navigation pill described in [`ui_design.md`](./ui_design.md). | Plain semi-transparent `Surface` (fallback if blur is ever toggled off). |
| **Avatars & Media** | **Coil 3 (`coil-compose`)** + Native Android **Photo Picker** (`PickVisualMedia`) + `ImageDecoder` / `WEBP_LOSSY` | Loads offline `256×256` WebP profile avatars from `context.filesDir/avatars/` with zero storage permissions and zero image-processing library bloat. | Glide (heavier, XML-era). |
| **Charting** | **Vico (`vico-compose-m3`)** + **Compose `Canvas`** | Hybrid fit for [`ui_design.md`](./ui_design.md#L573-L590): **Vico** powers interactive `1D`/`7D`/`30D` vitals and `30D`/`90D`/`1Y` Body Weight line, area, bar, and stacked charts with dashed baselines and touch-scrub callbacks for the fixed top readout pill; **Compose `Canvas`** draws the Energy Score radial arc + glow, Sleep hypnogram blocks, SpO2 min–max range bars, and compact card sparklines. | Pure Compose `Canvas` only (hand-rolling axes/scrubbing); WebView + ECharts (memory/startup overhead). |
| **Local Database (ORM)** | **Room** (`room-runtime`, `room-ktx`, `room-compiler` via KSP) | Android's official SQLite ORM. `@Entity` data classes model tables, `@Insert`/`@Upsert`/`@Update`/`@Delete` require zero SQL, `@Query` SQL is isolated in `@Dao` interfaces and **verified at compile time** against the schema, and `Flow<T>` streams auto-update Compose UI on every local write or sync pull. | Raw `SQLiteOpenHelper` (no ORM/compile-time checks); SQLDelight (SQL-first rather than Kotlin `@Entity`-first). |
| **Preferences** | **Jetpack DataStore (Preferences)** | Async, coroutine-safe storage for server URLs, Home Wi-Fi SSIDs, retention window (`1M`–`3Y`), active profile, daily steps goal, and `System`/`Light`/`Dark` theme settings. | `SharedPreferences` (blocking I/O, legacy). |
| **Encrypted Token Storage** | **Android Keystore (AES-GCM)** + **DataStore** | Hardware-backed encryption for `WATCH_API_TOKEN` in a small (~40-line) wrapper with zero deprecated APIs. | `EncryptedSharedPreferences` (`security-crypto`, deprecated by Google). |
| **HTTP Client** | **Retrofit** + **OkHttp** | Clean declarative `@GET`/`@POST` API interfaces (parallel to Room DAOs), straightforward dynamic switching between Local LAN and Remote/VPN base URLs, and first-class JVM testing via `MockWebServer`. | Ktor Client (more setup boilerplate for Android-only). |
| **JSON Serialization** | **`kotlinx-serialization-json`** | Compile-time generated, zero-reflection JSON encoding/decoding for `/api/v1/sync/mobile/{push,pull}` DTOs. | Gson / Moshi (reflection overhead or extra codegen). |
| **Concurrency & Foreground Sync** | **Kotlin Coroutines / Flow** (`applicationScope` + `viewModelScope`) | Structured concurrency across UI, foreground sync (`AD-005`), `RetentionPruner`, and BLE. No background `WorkManager` / Foreground Service daemons in MVP v1 (eliminates Doze/FGS complexity and battery drain). | Jetpack `WorkManager` (deferred to post-MVP if background sync is ever wanted). |
| **Bluetooth (BLE)** | **Native `android.bluetooth.BluetoothGatt`** + thin coroutine queue (`Mutex` + `CompletableDeferred` + `SharedFlow`) | On `minSdk = 35`, Android's modern API 33+ `BluetoothGatt` methods pass immutable `ByteArray` payloads cleanly without legacy race conditions. Gives full control over `HK13_XXXX` 16-byte / `0xBC` BigData framing, MTU, `20s` connect timeouts (`D-012`), and `0x69`/`0x6A` live measurements with zero third-party BLE dependencies. | Nordic Kotlin BLE Library (good fallback if multi-vendor BLE devices are added later); RxAndroidBle (RxJava-based). |
| **Dependency Injection** | **Manual `AppContainer`** | A single plain Kotlin container in `WatchCompanionApp` wiring Room, Retrofit, `SyncCoordinator`, `BleHandoffController`, and `WatchBleManager`. Zero extra annotation processors, faster builds, and completely transparent wiring. | Hilt (`dagger-hilt` — more KSP/Gradle overhead). |

---

## 4. Testing & Code Quality Toolchain

| Target | Tool | Role |
| --- | --- | --- |
| **Unit Tests (JVM)** | **JUnit 5** + **`kotlinx-coroutines-test`** | Pure JVM tests for `ble/protocol/` (16B framing, CRC-16, `0xBC` BigData parsers against `core/tests/` golden hex vectors), LWW + `daily_notes` field-level merge, `RetentionPruner`, body/unit math, and `BleHandoffController`. |
| **HTTP Contract Tests** | **OkHttp `MockWebServer`** | Verifies `/api/v1/sync/mobile/{push,pull}`, Bearer auth headers, and LAN → VPN fallback behavior without a live server. |
| **Room DAO Tests** | **`room-testing`** + **Robolectric** | In-memory SQLite verification of Room schemas, DAOs, tombstone filtering (`deleted_utc IS NULL`), and migrations on the JVM. |
| **Formatting & Linting** | **`ktlint`** (`org.jlleitschuh.gradle.ktlint` + `io.nlopez.compose.rules:ktlint`) + **Detekt** + **Android Lint (`lintDebug`)** | Auto-formats Kotlin & Compose code (`./gradlew ktlintFormat`), enforces style/Compose rules (`ktlintCheck`), catches static code smells (`detekt`), and checks Android SDK/BLE/a11y issues (`lintDebug`) in CI ([`.github/workflows/android.yml`](../.github/workflows/android.yml)). See [`coding_and_testing_guidelines.md`](./coding_and_testing_guidelines.md). |

---

## 5. Verification Commands

Run inside `android_app/` (or via [`Dockerfile.builder`](./Dockerfile.builder) in CI):

```bash
./gradlew ktlintFormat        # Auto-format Kotlin & Compose code in place
./gradlew ktlintCheck         # Verify Kotlin & Compose style rules
./gradlew detekt              # Static code-smell & bug analysis
./gradlew testDebugUnitTest   # Pure JVM unit tests (protocol, sync merge, DAO, HTTP)
./gradlew lintDebug           # Android static analysis
./gradlew assembleDebug       # Debug APK build (or assembleRelease when signing secrets are set)
```
