package com.watchcompanion.app.core

import android.content.Context
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.prefs.SecureTokenStore
import com.watchcompanion.app.data.sync.RetentionPruner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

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
    val avatarStorage: AvatarStorage
    val retentionPruner: RetentionPruner
}

class DefaultAppContainer(
    context: Context,
    override val clock: Clock = SystemClock(),
    override val dispatchers: CoroutineDispatchers = DefaultCoroutineDispatchers()
) : AppContainer {
    override val appContext: Context = context.applicationContext
    override val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatchers.default)

    override val database: WatchDatabase by lazy {
        WatchDatabase.create(appContext)
    }

    override val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(appContext)
    }

    override val secureTokenStore: SecureTokenStore by lazy {
        SecureTokenStore(appContext)
    }

    override val avatarStorage: AvatarStorage by lazy {
        AvatarStorage(appContext, dispatchers)
    }

    override val retentionPruner: RetentionPruner by lazy {
        RetentionPruner(
            context = appContext,
            retentionDao = database.retentionDao(),
            clock = clock,
            dispatchers = dispatchers
        )
    }
}
