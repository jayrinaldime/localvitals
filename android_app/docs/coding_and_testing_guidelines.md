# Coding, Linting & Testing Guidelines: Android Companion App (`android_app/`)

> **Status:** Active Engineering Standard  
> **Date:** 2026-12-05  
> **Companion Docs:** [`prd.md`](./prd.md) · [`architectural_design.md`](./architectural_design.md) · [`tech_stack.md`](./tech_stack.md) · [`ui_design.md`](./ui_design.md)

---

## 1. Linting & Automatic Formatting Toolchain

Every Kotlin file (`.kt` and `.kts`) in `android_app/` is enforced by **three complementary tools** configured in Gradle and enforced in CI ([`.github/workflows/android.yml`](../.github/workflows/android.yml)):

| Tool | Gradle Plugin / Artifact | Auto-Fixes Code? | What It Enforces |
| --- | --- | --- | --- |
| **ktlint + Compose Rules** | `org.jlleitschuh.gradle.ktlint` + `io.nlopez.compose.rules:ktlint` | **Yes (`./gradlew ktlintFormat`)** | Official Kotlin style (4-space indent, trailing commas, import sorting, line length `120`, blank lines) **plus** Jetpack Compose rules (`Modifier` parameter order, stateless composables, naming, no unstable mutable collections in params). |
| **Detekt** | `io.gitlab.arturbosch.detekt` | Optional (`autoCorrect = true` for style rules) | Static code-smell & bug detection: complex/long functions, swallowed exceptions, unused locals, coroutine anti-patterns (`GlobalScope`, blocking calls on main), magic numbers, and potential bugs. |
| **Android Lint** | Built-in AGP (`./gradlew lintDebug`) | No (reports warnings/errors) | Android SDK misuse, missing `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT` permission checks, resource leaks, Compose/accessibility checks, and deprecated API usage. |

### Auto-Format & Lint Workflow (Run Before Every Commit)

```bash
# 1. Auto-format all Kotlin & Gradle Kotlin DSL files in place
./gradlew ktlintFormat

# 2. Verify zero lint, style, or static-analysis violations (exact CI checks)
./gradlew ktlintCheck detekt lintDebug
```

> **Rule:** Always run `./gradlew ktlintFormat` after editing Kotlin code so formatting is fixed automatically instead of manually. Never disable a ktlint or Detekt rule globally without a clear rationale; prefer fixing the underlying code.

---

## 2. Coding Guidelines (What to Do When Coding)

### 2.1 Architecture & Layering
- **Unidirectional Data Flow (UDF):**
  - **UI (`ui/`):** Pure Jetpack Compose screens & components. Observe immutable `StateFlow<UiState>` from a `ViewModel` and emit user intents (lambdas/events) upward. **Never** call Room DAOs, Retrofit, or `BluetoothGatt` directly from a Composable.
  - **ViewModels:** Hold `StateFlow` UI state, validate inputs, and delegate work to repositories / coordinators injected via `AppContainer`.
  - **Data (`data/`):** Repositories own the single source of truth (**Room**). Network (`data/remote/`) and BLE (`ble/`) write into Room; UI observes Room via `Flow<T>`.
- **Manual DI (`AppContainer`):** Wire all singletons (`WatchDatabase`, `Retrofit`, `SyncCoordinator`, `WatchBleManager`, `PreferencesRepository`) in one `AppContainer.kt` owned by `WatchCompanionApp`. Avoid hidden global singletons (`object` with mutable state) so every class stays trivially testable.

### 2.2 Offline-First & Room Persistence Rules
- **Write to Room First, Never Block UI on Network:** Every user mutation (`daily_notes`, `body_weight_logs`, `body_height_logs`, `desired_device_configs`) must:
  1. Write immediately to Room with `syncState = "PENDING_PUSH"` and `updatedUtc = clock.nowEpochSeconds()`.
  2. Trigger a non-blocking foreground sync (`SyncCoordinator.triggerForegroundSync()`) when the app is open and reachable (no background `WorkManager` jobs in MVP v1 per `AD-005`).
- **Soft-Delete Tombstones:** Never hard-delete synced user-editable rows locally; set `deletedUtc = clock.nowEpochSeconds()` and `syncState = "PENDING_PUSH"` so deletes propagate to the server. All normal UI `SELECT` queries **must** filter `WHERE deleted_utc IS NULL`.
- **Natural Keys & `client_uuid`:** Generate `UUID.randomUUID().toString()` on creation for `body_weight_logs` and `body_height_logs` so offline creates never collide with server integer IDs.
- **Keep SQL Strictly Inside `@Dao`:** Use `@Upsert`/`@Insert`/`@Update`/`@Delete` for writes and compile-time checked `@Query` methods inside `data/local/dao/*Dao.kt`. Export Room schemas (`exportSchema = true`) into `app/schemas/` and write explicit `Migration` objects for every schema version bump.
- **No BLOBs in SQLite:** Store profile avatars only as `256×256` EXIF-stripped WebP files under `context.filesDir/avatars/`, storing only the relative path and `avatarUpdatedUtc` in Room.

### 2.3 Coroutines, Concurrency & Time
- **Inject `CoroutineDispatcher` and `Clock`:** Never hardcode `Dispatchers.IO`, `System.currentTimeMillis()`, or `Instant.now()` inside testable logic (sync merge, retention pruning, BLE timeouts). Inject a `Clock` / time provider and dispatchers so tests are 100% deterministic.
- **No `GlobalScope` or `runBlocking` in Production Code:** Use `viewModelScope` or `applicationScope` (with `SupervisorJob`).
- **Structured Cancellation:** Always rethrow `CancellationException` when catching `Exception` inside `suspend` functions.

### 2.4 Jetpack Compose & UI Conventions
- **Follow [`ui_design.md`](./ui_design.md) Tokens:** Use semantic theme tokens (`WatchTheme.colors.*`) — never hardcode raw hex colors inside feature screens. Keep Material You `dynamicColor` disabled so Dark/Light metric colors match `web_dashboard/`.
- **Tabular Numerals:** Apply `fontFeatureSettings = "tnum"` on all live or changing numeric readouts (Energy Score, HR, Steps, Weight, timestamps) so digits do not jitter.
- **Zero Fabricated Metrics:** Never display `0 bpm`, `0%`, or fake placeholder numbers when telemetry is missing; render explicit empty states or `—`.
- **Stateless Reusable Components:** Hoist state out of reusable cards/charts; accept `modifier: Modifier = Modifier` as the first optional parameter (enforced by Compose ktlint rules).

### 2.5 BLE & Hardware Safety (`HK13_XXXX`)
- **Strict Layer Split:** Keep `ble/protocol/` **100% pure Kotlin** (zero `android.*` imports) so packet framing, CRC-16/MODBUS, `0xBC` BigData reassembly, and parsers run as fast JVM unit tests.
- **Serialized GATT Queue & Android BLE Hygiene:** Route every `BluetoothGatt` operation (`discoverServices`, `requestMtu`, `readCharacteristic`, `writeCharacteristic`, `writeDescriptor`) through a single `Mutex`-guarded `CompletableDeferred` queue. Always pass `BluetoothDevice.TRANSPORT_LE` to `connectGatt(...)` (avoids `status = 133` on dual-mode watches), and wait for `STATE_DISCONNECTED` (with a short fallback timeout) before calling `gatt.close()` to avoid leaking system GATT client slots.
- **Always Stop Live Measurements (`0x6A`):** When leaving the Live Measurement sheet, backgrounding the app, or disconnecting, always send `0x6A` in a `finally` / `DisposableEffect.onDispose` cleanup path.
- **Always-Available Watch Controls & Server Sync Routing (`AD-014`):** `Find Watch`, `Sensor Settings`, and in-detail `Measure Live` must remain available regardless of `BleHandoffState`, and pull-to-refresh on `Today` / `Logs` runs Watch BLE sync (`forceOverride = true`) first before Server sync. `BleHandoffController` governs **server sync** routing (Home LAN vs. Remote/VPN vs. Offline).

### 2.6 Security & Public-Repo Privacy (`AGENTS.md` Rule 7)
- **Encrypted Secrets & Backup Safety:** Store `WATCH_API_TOKEN` exclusively via the Android Keystore AES-GCM wrapper — never in plaintext `DataStore`, `SharedPreferences`, or logcat (`HttpLoggingInterceptor` must redact `Authorization` headers). Exclude the token DataStore from Android Auto Backup (`data_extraction_rules.xml` / `backup_rules.xml`) and catch `GeneralSecurityException` on decrypt to clear unreadable ciphertext gracefully after a device restore.
- **No Real Private Data in Code or Tests:** Use dummy placeholders (`AA:BB:CC:DD:EE:FF`, `HK13_XXXX`, `http://192.0.2.10:8765`, `https://watch.vpn.example`) in all tracked files, tests, and fixtures.

---

## 3. Testing Frameworks & Testing Guidelines

### 3.1 Testing Stack

| Layer | Framework / Library | Runs On | Purpose |
| --- | --- | --- | --- |
| **Pure Unit Tests** | **JUnit 5** (`junit-jupiter`) + **`kotlinx-coroutines-test`** | Host JVM (fast, `< 5s`) | BLE protocol framing/CRC/parsers, LWW + `daily_notes` field merge, `RetentionPruner`, `BleHandoffController`, body/unit math, ViewModels. |
| **HTTP Contract Tests** | **OkHttp `MockWebServer`** | Host JVM | `/api/v1/sync/mobile/{push,pull}` JSON serialization, Bearer token header, pagination (`cursor`/`has_more`), and LAN → VPN fallback. |
| **Database / DAO Tests** | **`room-testing`** + **Robolectric** | Host JVM | Real SQLite execution of Room DAOs, composite key upserts, `deleted_utc IS NULL` filtering, `PENDING_PUSH` queries, and schema migrations. Include `junit-vintage-engine` alongside JUnit 5 and pin `sdk=35` in `app/src/test/resources/robolectric.properties`. |
| **Compose UI Tests** | **`compose-ui-test-junit4`** + **Robolectric** (JVM) / Instrumented (optional) | Host JVM (CI) | Critical screen states: empty state (no fake zeros), offline pending badge, Daily Notes / Body form validation, and error/retry states. |

### 3.2 What Must Be Tested (Coverage Expectations)

Every new feature or bug fix **must** include tests covering the relevant layers below:

1. **BLE Protocol (`ble/protocol/`):**
   - Verify 16-byte checksum (`sum(bytes[0..14]) & 0xFF`), error bit (`0x80`), and `0xBC` BigData CRC-16/MODBUS multi-packet reassembly.
   - Cross-check parsers against **golden hex test vectors** matching `core/tests/` and [`docs/bluetooth_spec.md`](../../docs/bluetooth_spec.md).
2. **Bidirectional Sync & Conflict Resolution (`data/sync/`):**
   - `daily_notes` non-destructive field-level merge (e.g., server updated sleep times while phone updated tags/notes → both preserved).
   - `updated_utc` LWW resolution and `deleted_utc` tombstone precedence.
   - `RetentionPruner` deletes old `SYNCED` intraday telemetry beyond `retentionDays` while **never** pruning `PENDING_PUSH` rows.
   - `MockWebServer` tests for HTTP 401/500 retries, offline queuing, and LAN → VPN fallback.
3. **Room DAOs (`data/local/dao/`):**
   - Natural-key upsert deduplication (re-syncing overlapping watch windows produces zero duplicates).
   - Soft-deleted rows are hidden from UI `Flow` queries but still returned by `getPendingPush()`.
4. **Handoff & Utilities:**
   - `BleHandoffController` state table (Home Wi-Fi / LAN reachable → Paused; Away + VPN → Phone BLE + Sync; Away + Offline → Phone BLE + Queue; Location permission denied → LAN probe fallback).
   - Unit conversions (`kg`/`lb`, `cm`/`ft'in"`), BMI calculation, and `ThemeMode` (`SYSTEM`/`LIGHT`/`DARK`) resolution.

### 3.3 Testing Rules (What to Do & Avoid)
- **No Real Network, Real BLE, or Wall-Clock Sleeps in Unit Tests:** Never hit a live server, real Bluetooth adapter, or `Thread.sleep(...)`. Use `MockWebServer`, fake `GattTransport`, and `runTest` with `StandardTestDispatcher` / `advanceTimeBy(...)`.
- **Given / When / Then Naming & Structure:** Name tests clearly by behavior (e.g., `mergeDailyNote_preservesPhoneTagsWhenServerUpdatesSleepTimes`) so failures explain what broke immediately.
- **Test Edge Cases Explicitly:** Empty datasets, midnight-crossing sleep, partial sleep overrides, malformed/truncated BLE packets, bad CRC-16, network timeouts, and missing optional fields.
- **Regression Test Every Bug Fix:** When fixing a bug, write a failing unit test reproducing it first, then verify the test passes with the fix.

---

## 4. Pre-Commit & CI Verification Checklist

Before committing any change under `android_app/`:

```bash
cd android_app
./gradlew ktlintFormat        # Auto-format Kotlin & Compose code
./gradlew ktlintCheck         # Verify formatting & Compose rules
./gradlew detekt              # Static code-smell & bug checks
./gradlew testDebugUnitTest   # Run all JVM unit, DAO, and MockWebServer tests
./gradlew lintDebug           # Run Android Lint
./gradlew assembleDebug       # Verify APK compiles cleanly
```

CI ([`.github/workflows/android.yml`](../.github/workflows/android.yml)) automatically runs `ktlintCheck detekt testDebugUnitTest lintDebug` before building and publishing the APK.
