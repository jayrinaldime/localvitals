package com.watchcompanion.app.core

import android.content.Context
import android.os.Build
import com.watchcompanion.app.ble.AndroidWifiSsidProvider
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.WatchBleManager
import com.watchcompanion.app.ble.WatchBleManagerDependencies
import com.watchcompanion.app.ble.WifiSsidProvider
import com.watchcompanion.app.ble.WorkoutBleForegroundService
import com.watchcompanion.app.ble.WorkoutBleSessionController
import com.watchcompanion.app.ble.WorkoutBleSessionDependencies
import com.watchcompanion.app.ble.tape.RenphoTapeBleClient
import com.watchcompanion.app.ble.tape.RenphoTapeClient
import com.watchcompanion.app.ble.transport.AndroidGattTransport
import com.watchcompanion.app.ble.transport.BleScanner
import com.watchcompanion.app.ble.transport.GattTransportFactory
import com.watchcompanion.app.ble.transport.WatchScanner
import com.watchcompanion.app.data.diet.BarcodeLookupRepository
import com.watchcompanion.app.data.diet.HttpOpenFoodFactsClient
import com.watchcompanion.app.data.diet.MealPhotoImporter
import com.watchcompanion.app.data.diet.MealPhotoStorage
import com.watchcompanion.app.data.diet.OpenFoodFactsClient
import com.watchcompanion.app.data.diet.PhotoEstimateRepository
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.prefs.SecureTokenStore
import com.watchcompanion.app.data.remote.BearerTokenProvider
import com.watchcompanion.app.data.remote.SecureTokenProvider
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.data.remote.discovery.AndroidLanServerDiscovery
import com.watchcompanion.app.data.remote.discovery.LanServerDiscovery
import com.watchcompanion.app.data.sync.RetentionPruner
import com.watchcompanion.app.data.sync.SyncCoordinator
import com.watchcompanion.app.data.sync.SyncCoordinatorDependencies
import com.watchcompanion.app.data.workout.BeginnerExerciseSeeder
import com.watchcompanion.app.notifications.BatteryAlertNotifier
import com.watchcompanion.app.notifications.WatchBatteryNotifier
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Manual dependency injection container owned by [com.watchcompanion.app.WatchCompanionApp].
 * Singletons for Room, DataStore, Keystore, Avatars, Retention, Retrofit, SyncCoordinator,
 * and BLE are wired here across Epics 2-5.
 */
interface AppContainer {
    val appContext: Context
    val clock: Clock
    val dispatchers: CoroutineDispatchers
    val applicationScope: CoroutineScope
    val database: WatchDatabase
    val preferencesRepository: PreferencesRepository
    val secureTokenStore: SecureTokenStore
    val tokenProvider: BearerTokenProvider
    val avatarStorage: AvatarStorage
    val mealPhotoStorage: MealPhotoStorage
    val mealPhotoImporter: MealPhotoImporter
    val retentionPruner: RetentionPruner
    val apiClientFactory: WatchApiClientFactory
    val endpointResolver: ServerEndpointResolver
    val lanServerDiscovery: LanServerDiscovery
    val wifiSsidProvider: WifiSsidProvider
    val bleHandoffController: BleHandoffController
    val syncCoordinator: SyncCoordinator
    val watchScanner: WatchScanner
    val watchBleManager: WatchBleManager
    val workoutBleSessionController: WorkoutBleSessionController
    val renphoTapeClient: RenphoTapeClient
    val batteryAlertNotifier: BatteryAlertNotifier
    val openFoodFactsClient: OpenFoodFactsClient
    val barcodeLookupRepository: BarcodeLookupRepository
    val photoEstimateRepository: PhotoEstimateRepository
    val beginnerExerciseSeeder: BeginnerExerciseSeeder
    val sharedSelectedDate: MutableStateFlow<LocalDate>
}

class DefaultAppContainer(
    context: Context,
    override val clock: Clock = SystemClock(),
    override val dispatchers: CoroutineDispatchers = DefaultCoroutineDispatchers()
) : AppContainer {
    override val appContext: Context = context.applicationContext
    override val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatchers.default)
    override val sharedSelectedDate: MutableStateFlow<LocalDate> by lazy {
        MutableStateFlow(
            Instant.ofEpochSecond(clock.nowEpochSeconds()).atZone(ZoneId.systemDefault()).toLocalDate()
        )
    }

    override val database: WatchDatabase by lazy {
        WatchDatabase.create(appContext)
    }

    override val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(appContext)
    }

    override val secureTokenStore: SecureTokenStore by lazy {
        SecureTokenStore(appContext)
    }

    override val tokenProvider: BearerTokenProvider by lazy {
        SecureTokenProvider(secureTokenStore)
    }

    override val avatarStorage: AvatarStorage by lazy {
        AvatarStorage(appContext, dispatchers)
    }

    override val mealPhotoStorage: MealPhotoStorage by lazy {
        MealPhotoStorage(appContext, dispatchers)
    }

    override val mealPhotoImporter: MealPhotoImporter by lazy {
        MealPhotoImporter(
            context = appContext,
            storage = mealPhotoStorage,
            dietDao = database.dietDao(),
            clock = clock,
            dispatchers = dispatchers
        )
    }

    override val retentionPruner: RetentionPruner by lazy {
        RetentionPruner(
            context = appContext,
            retentionDao = database.retentionDao(),
            clock = clock,
            dispatchers = dispatchers
        )
    }

    override val apiClientFactory: WatchApiClientFactory by lazy {
        WatchApiClientFactory(tokenProvider = tokenProvider)
    }

    override val endpointResolver: ServerEndpointResolver by lazy {
        ServerEndpointResolver(
            preferencesRepository = preferencesRepository,
            tokenProvider = tokenProvider,
            apiClientFactory = apiClientFactory,
            dispatchers = dispatchers
        )
    }

    override val wifiSsidProvider: WifiSsidProvider by lazy {
        AndroidWifiSsidProvider(appContext)
    }

    override val bleHandoffController: BleHandoffController by lazy {
        BleHandoffController(
            preferencesRepository = preferencesRepository,
            endpointResolver = endpointResolver,
            wifiSsidProvider = wifiSsidProvider
        )
    }

    override val batteryAlertNotifier: BatteryAlertNotifier by lazy {
        WatchBatteryNotifier(
            context = appContext,
            preferencesRepository = preferencesRepository,
            clock = clock
        )
    }

    override val openFoodFactsClient: OpenFoodFactsClient by lazy {
        HttpOpenFoodFactsClient(dispatchers = dispatchers)
    }

    override val barcodeLookupRepository: BarcodeLookupRepository by lazy {
        BarcodeLookupRepository(
            dietDao = database.dietDao(),
            endpointResolver = endpointResolver,
            apiClientFactory = apiClientFactory,
            clock = clock,
            preferencesRepository = preferencesRepository,
            openFoodFactsClient = openFoodFactsClient,
            bleHandoffController = bleHandoffController
        )
    }

    override val lanServerDiscovery: LanServerDiscovery by lazy {
        AndroidLanServerDiscovery(
            context = appContext,
            dispatchers = dispatchers
        )
    }

    override val photoEstimateRepository: PhotoEstimateRepository by lazy {
        PhotoEstimateRepository(
            endpointResolver = endpointResolver,
            apiClientFactory = apiClientFactory
        )
    }

    override val beginnerExerciseSeeder: BeginnerExerciseSeeder by lazy {
        BeginnerExerciseSeeder(
            context = appContext,
            workoutDao = database.workoutDao(),
            clock = clock
        )
    }

    override val syncCoordinator: SyncCoordinator by lazy {
        SyncCoordinator(
            SyncCoordinatorDependencies(
                database = database,
                preferencesRepository = preferencesRepository,
                endpointResolver = endpointResolver,
                apiClientFactory = apiClientFactory,
                avatarStorage = avatarStorage,
                mealPhotoStorage = mealPhotoStorage,
                retentionPruner = retentionPruner,
                bleHandoffController = bleHandoffController,
                applicationScope = applicationScope,
                clock = clock,
                dispatchers = dispatchers,
                deviceLabelProvider = { "${Build.MANUFACTURER} ${Build.MODEL}".trim() },
                batteryAlertNotifier = batteryAlertNotifier,
                secureTokenStore = secureTokenStore
            )
        )
    }

    override val watchScanner: WatchScanner by lazy {
        BleScanner(appContext)
    }

    override val renphoTapeClient: RenphoTapeClient by lazy {
        RenphoTapeBleClient(
            context = appContext,
            clock = clock,
            dispatchers = dispatchers,
            onSeenTimestamp = { ts ->
                applicationScope.launch {
                    preferencesRepository.setTapeLastSeenEpochSec(ts)
                }
            }
        )
    }

    override val watchBleManager: WatchBleManager by lazy {
        WatchBleManager(
            WatchBleManagerDependencies(
                database = database,
                preferencesRepository = preferencesRepository,
                syncCoordinator = syncCoordinator,
                bleHandoffController = bleHandoffController,
                transportFactory = GattTransportFactory { AndroidGattTransport(appContext) },
                applicationScope = applicationScope,
                clock = clock,
                dispatchers = dispatchers,
                batteryAlertNotifier = batteryAlertNotifier,
                secureTokenStore = secureTokenStore
            )
        )
    }

    override val workoutBleSessionController: WorkoutBleSessionController by lazy {
        WorkoutBleSessionController(
            WorkoutBleSessionDependencies(
                profileDao = database.profileDao(),
                bleSyncQueryDao = database.bleSyncQueryDao(),
                workoutDao = database.workoutDao(),
                bleHandoffController = bleHandoffController,
                transportFactory = GattTransportFactory { AndroidGattTransport(appContext) },
                clock = clock,
                dispatchers = dispatchers,
                scope = applicationScope,
                onServiceStateChange = { active ->
                    if (active) {
                        WorkoutBleForegroundService.start(appContext)
                    } else {
                        WorkoutBleForegroundService.stop(appContext)
                    }
                }
            )
        )
    }
}
