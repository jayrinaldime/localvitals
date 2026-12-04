package com.watchcompanion.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.watchcompanion.app.ui.navigation.WatchAppShell
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val preferencesRepository = (application as WatchCompanionApp).container.preferencesRepository
        setContent {
            val themeMode by preferencesRepository.themeModeFlow
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val coroutineScope = rememberCoroutineScope()
            WatchTheme(themeMode = themeMode) {
                WatchAppShell(
                    themeMode = themeMode,
                    onThemeModeChange = { nextMode ->
                        coroutineScope.launch {
                            preferencesRepository.setThemeMode(nextMode)
                        }
                    }
                )
            }
        }
    }
}
