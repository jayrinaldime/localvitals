package com.watchcompanion.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.BuildConfig
import com.watchcompanion.app.R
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
                    text = stringResource(R.string.today_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.today_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }
        item {
            SectionHeader(title = stringResource(R.string.today_section_vitals))
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WatchCard(modifier = Modifier.weight(1f)) {
                    MetricPill(
                        label = stringResource(R.string.metric_energy),
                        accentColor = colors.metricEnergy
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    EmptyMetricValue()
                }
                WatchCard(modifier = Modifier.weight(1f)) {
                    MetricPill(
                        label = stringResource(R.string.metric_resting_hr),
                        accentColor = colors.metricHr
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    EmptyMetricValue(unit = stringResource(R.string.unit_bpm))
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WatchCard(modifier = Modifier.weight(1f)) {
                    MetricPill(
                        label = stringResource(R.string.metric_spo2),
                        accentColor = colors.metricSpo2
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    EmptyMetricValue(unit = stringResource(R.string.unit_percent))
                }
                WatchCard(modifier = Modifier.weight(1f)) {
                    MetricPill(
                        label = stringResource(R.string.metric_hrv),
                        accentColor = colors.metricHrv
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    EmptyMetricValue(unit = stringResource(R.string.unit_ms))
                }
            }
        }
    }
}

@Composable
fun WorkoutPlaceholderScreen(modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_workout"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = NavBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            WatchCard {
                Text(
                    text = stringResource(R.string.nav_workout),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.workout_placeholder_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }
    }
}

@Composable
fun DietPlaceholderScreen(modifier: Modifier = Modifier) {
    SimpleTabPlaceholder(
        titleRes = R.string.nav_diet,
        tag = "screen_diet",
        modifier = modifier
    )
}

@Composable
fun NotesPlaceholderScreen(modifier: Modifier = Modifier) {
    SimpleTabPlaceholder(
        titleRes = R.string.nav_notes,
        tag = "screen_notes",
        modifier = modifier
    )
}

@Composable
fun BodyPlaceholderScreen(modifier: Modifier = Modifier) {
    SimpleTabPlaceholder(
        titleRes = R.string.nav_body,
        tag = "screen_body",
        modifier = modifier
    )
}

@Composable
private fun SimpleTabPlaceholder(titleRes: Int, tag: String, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag(tag),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = NavBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            WatchCard {
                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.logs_placeholder_body),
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
    modifier: Modifier = Modifier,
    onBackClick: (() -> Unit)? = null
) {
    val colors = WatchTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .then(if (onBackClick != null) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier)
            .testTag("screen_settings")
    ) {
        if (onBackClick != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.testTag("settings_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = colors.textPrimary
                    )
                }
                Text(
                    text = stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    modifier = Modifier.testTag("settings_top_bar_title")
                )
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionHeader(title = stringResource(R.string.settings_section_theme_about))
            }
            item {
                WatchCard {
                    Text(
                        text = stringResource(R.string.settings_theme_label),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val modes = listOf(
                            ThemeMode.SYSTEM to R.string.theme_mode_system,
                            ThemeMode.LIGHT to R.string.theme_mode_light,
                            ThemeMode.DARK to R.string.theme_mode_dark
                        )
                        modes.forEachIndexed { index, (mode, labelRes) ->
                            SegmentedButton(
                                selected = themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size)
                            ) {
                                Text(text = stringResource(labelRes))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(
                                R.string.settings_version_format,
                                BuildConfig.VERSION_NAME,
                                BuildConfig.VERSION_CODE
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                        Text(
                            text = stringResource(R.string.settings_placeholder_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textMuted
                        )
                    }
                }
            }
        }
    }
}
