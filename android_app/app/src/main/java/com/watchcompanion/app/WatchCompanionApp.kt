package com.watchcompanion.app

import android.app.Application
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.core.DefaultAppContainer

class WatchCompanionApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
    }
}
