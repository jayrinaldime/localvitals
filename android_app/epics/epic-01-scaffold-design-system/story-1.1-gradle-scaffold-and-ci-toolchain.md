# Story 1.1: Gradle Project Scaffold, CI Toolchain & AppContainer

**Epic:** [Epic 1 — Project Scaffold, Quality Toolchain & Design System](./README.md)  
**Status:** `Completed`

## Scope
Bootstrap the Gradle Kotlin DSL project in `android_app/` targeting `minSdk = 35`, `compileSdk = 37`, `targetSdk = 37`, with a centralized `gradle/libs.versions.toml` version catalog, KSP, `ktlint` (+ Compose rules), `detekt`, Android Lint, `AboutLibraries`, CI-injected versioning/signing, and the `WatchCompanionApp` + `AppContainer` manual DI skeleton.

## Tasks
- [x] Create Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/`), `settings.gradle.kts`, and root `build.gradle.kts` in `android_app/`.
- [x] Author `android_app/gradle/libs.versions.toml` pinning all approved libraries from `android_app/tech_stack.md` (Kotlin, AGP, KSP, Compose BOM, Material 3, Navigation Compose, Haze, Coil 3, Vico, Room, DataStore, Retrofit, OkHttp, `kotlinx-serialization-json`, `AboutLibraries`, JUnit 5, `junit-vintage-engine` for Robolectric/Compose JUnit 4 tests, `kotlinx-coroutines-test`, `MockWebServer`, `room-testing`, Robolectric, `ktlint`, `compose-rules`, `detekt`).
- [x] Configure `android_app/app/build.gradle.kts` with:
  - `minSdk = 35`, `compileSdk = 37`, `targetSdk = 37`, JDK 21 toolchain.
  - `APP_VERSION_CODE` and `APP_VERSION_NAME` environment/property injection exposed via `BuildConfig`.
  - Optional release signing config reading `ANDROID_KEYSTORE_FILE`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` when present (matching `.github/workflows/android.yml`), with `isMinifyEnabled = false` on release builds (avoids R8 stripping Retrofit / `kotlinx-serialization` / Room metadata on this private companion app). Note: configure the 4 signing secrets in GitHub before installing Epic 1's APK via Obtainium so rolling builds upgrade in place without signature mismatch.
  - `AboutLibraries` plugin for offline license metadata generation.
  - JUnit 5 (`useJUnitPlatform()`) + `junit-vintage-engine` (so JUnit 4 Robolectric & Compose UI tests execute alongside JUnit 5 tests) and `app/src/test/resources/robolectric.properties` pinning `sdk=35` (preventing Robolectric `Unsupported SDK: 37` failures).
- [x] Configure `.editorconfig`, `detekt.yml`, and `ktlint` (with `io.nlopez.compose.rules:ktlint`, 4-space indent, 120-char max line length).
- [x] Create `AndroidManifest.xml` (internet, network state, Wi-Fi state, `ACCESS_FINE_LOCATION` for optional API 35+ Home Wi-Fi SSID detection with graceful LAN-probe fallback, Android 12+/15+ `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` permissions, `usesCleartextTraffic="true"` for dynamic RFC1918 LAN HTTP, and `data_extraction_rules.xml` / `backup_rules.xml` excluding the encrypted token DataStore from Android Auto Backup), `WatchCompanionApp.kt`, `AppContainer.kt` (injectable `Clock` and `CoroutineDispatchers`), and `MainActivity.kt` (`enableEdgeToEdge()`).
- [x] Verify the full Gradle verification suite inside `android_app/Dockerfile.builder`: `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` exits `0` inside the `watch-android-builder:sdk37` Docker container.
- `BuildConfig.VERSION_NAME` and `BuildConfig.VERSION_CODE` reflect injected CI overrides with sensible local defaults.
- Zero hardcoded secrets or personal device/server values exist anywhere in `android_app/` (`AGENTS.md` Rule 7).

## Evidence & Artifacts
- [`artifacts/story-1.1-docker-gradle-gate.txt`](./artifacts/story-1.1-docker-gradle-gate.txt) — Full `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug --no-daemon` run inside `watch-android-builder:sdk37` (`BUILD SUCCESSFUL`, 69 tasks).
