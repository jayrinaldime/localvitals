package com.watchcompanion.app.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency injection container owned by [com.watchcompanion.app.WatchCompanionApp].
 * Singletons for Room, DataStore, Retrofit, SyncCoordinator, and BLE are wired here across Epics 2-5.
 */
interface AppContainer {
    val appContext: Context
    val clock: Clock
    val dispatchers: CoroutineDispatchers
    val applicationScope: CoroutineScope
}

class DefaultAppContainer(
    context: Context,
    override val clock: Clock = SystemClock(),
    override val dispatchers: CoroutineDispatchers = DefaultCoroutineDispatchers()
) : AppContainer {
    override val appContext: Context = context.applicationContext
    override val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatchers.default)
}
