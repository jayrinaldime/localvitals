package com.watchcompanion.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.BuildConfig
import com.watchcompanion.app.ui.components.EmptyMetricValue
import com.watchcompanion.app.ui.components.MetricPill
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme

private val NavBarClearance = 104.dp

@Composable
fun TodayPlaceholderScreen(modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_today"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = NavBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            WatchCard {
                Text(
                    text = "Ready when you are",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "No watch telemetry or logs recorded for today yet. Connect a home server or pair your " +
                        "watch to populate live health metrics.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }
        item {
            SectionHeader(title = "Vitals Overview")
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WatchCard(modifier = Modifier.weight(1f)) {
                    MetricPill(label = "Energy", accentColor = colors.metricEnergy)
                    Spacer(modifier = Modifier.height(10.dp))
                    EmptyMetricValue()
                }
                WatchCard(modifier = Modifier.weight(1f)) {
                    MetricPill(label = "Resting HR", accentColor = colors.metricHr)
                    Spacer(modifier = Modifier.height(10.dp))
                    EmptyMetricValue(unit = "bpm")
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WatchCard(modifier = Modifier.weight(1f)) {
                    MetricPill(label = "SpO2", accentColor = colors.metricSpo2)
                    Spacer(modifier = Modifier.height(10.dp))
                    EmptyMetricValue(unit = "%")
                }
                WatchCard(modifier = Modifier.weight(1f)) {
                    MetricPill(label = "HRV", accentColor = colors.metricHrv)
                    Spacer(modifier = Modifier.height(10.dp))
                    EmptyMetricValue(unit = "ms")
                }
            }
        }
    }
}

@Composable
fun LogsPlaceholderScreen(modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_logs"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = NavBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(title = "Offline Logs")
        }
        item {
            WatchCard {
                Text(
                    text = "Daily Notes & Sleep Ground-Truth",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Offline daily journaling, bedtime/wake overrides, and body weight/height tracking " +
                        "will be enabled in Epic 4.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }
    }
}

@Composable
fun WatchPlaceholderScreen(modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_watch"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = NavBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(title = "Watch & BLE Handoff")
        }
        item {
            WatchCard {
                Text(
                    text = "No Watch Connected",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Direct BLE pairing, incremental sync, Find Watch, live measurements, and Home Wi-Fi " +
                        "handoff will be wired in Epic 5.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPlaceholderScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_settings"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = NavBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(title = "Theme & About")
        }
        item {
            WatchCard {
                Text(
                    text = "Theme",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val modes = listOf(
                        ThemeMode.SYSTEM to "System",
                        ThemeMode.LIGHT to "Light",
                        ThemeMode.DARK to "Dark"
                    )
                    modes.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size)
                        ) {
                            Text(text = label)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                    Text(
                        text = "Server setup, profile switching, retention, and open-source licenses will be wired " +
                            "in Epic 3.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textMuted
                    )
                }
            }
        }
    }
}
