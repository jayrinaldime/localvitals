package com.watchcompanion.app.ui.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.protocol.ConfigSyncStatus
import com.watchcompanion.app.ble.protocol.SensorConfigCodecs
import com.watchcompanion.app.domain.HelioConfigField
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals

/**
 * Dynamic driver-aware sensor settings card for Amazfit Helio Strap (`zepp_helio_strap`).
 * Preserves the exact existing `HK13_XXXX` [WatchSensorSettingsCard] untouched.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HelioSensorSettingsCard(
    fields: List<HelioFieldUiModel>,
    onUpdateField: (HelioConfigField, Any) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    WatchCard(modifier = modifier.testTag("helio_sensor_settings_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            fields.forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(color = colors.borderSubtle)
                }
                if (item.field.type == "enum") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = item.field.label,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.textPrimary
                            )
                            ConfigStatusBadge(status = item.status, tag = "badge_helio_${item.field.key}")
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item.field.options.forEach { opt ->
                                val label = item.field.optionLabels[opt.toString()] ?: opt.toString()
                                FilterChip(
                                    selected = item.enumValue == opt,
                                    onClick = { onUpdateField(item.field, opt) },
                                    modifier = Modifier.testTag("helio_opt_${item.field.key}_$opt"),
                                    label = {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium.tabularNumerals()
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.metricEnergy.copy(alpha = 0.20f),
                                        selectedLabelColor = colors.metricEnergy
                                    )
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = item.field.label,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.textPrimary
                            )
                            ConfigStatusBadge(status = item.status, tag = "badge_helio_${item.field.key}")
                        }
                        Switch(
                            checked = item.boolValue,
                            onCheckedChange = { checked -> onUpdateField(item.field, checked) },
                            modifier = Modifier.testTag("switch_helio_${item.field.key}"),
                            colors = SwitchDefaults.colors(checkedTrackColor = colors.metricEnergy)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Watch Sensor Settings card matching `web_dashboard` / `ui_design.md` Section 5.4:
 * Continuous HR interval (`5..60m`), Auto SpO2, Auto Stress, and Auto HRV toggles with
 * `Synced` / `Pending` / `Drift` status badges.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WatchSensorSettingsCard(
    settings: WatchSensorSettingsUiModel,
    onUpdateHr: (enabled: Boolean, intervalMin: Int) -> Unit,
    onUpdateSimple: (configKey: String, enabled: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    WatchCard(modifier = modifier.testTag("watch_sensor_settings_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HrSensorRow(
                model = settings.hrContinuous,
                onToggle = { enabled ->
                    onUpdateHr(enabled, settings.hrContinuous.intervalMin ?: 10)
                },
                onSelectInterval = { interval ->
                    onUpdateHr(settings.hrContinuous.enabled, interval)
                }
            )
            HorizontalDivider(color = colors.borderSubtle)
            SimpleSensorToggleRow(
                title = stringResource(R.string.watch_sensor_spo2_title),
                model = settings.spo2Timed,
                testTagPrefix = "sensor_spo2",
                onToggle = { enabled -> onUpdateSimple(SensorConfigCodecs.CONFIG_KEY_SPO2, enabled) }
            )
            HorizontalDivider(color = colors.borderSubtle)
            SimpleSensorToggleRow(
                title = stringResource(R.string.watch_sensor_stress_title),
                model = settings.stressContinuous,
                testTagPrefix = "sensor_stress",
                onToggle = { enabled -> onUpdateSimple(SensorConfigCodecs.CONFIG_KEY_STRESS, enabled) }
            )
            HorizontalDivider(color = colors.borderSubtle)
            SimpleSensorToggleRow(
                title = stringResource(R.string.watch_sensor_hrv_title),
                model = settings.hrvContinuous,
                testTagPrefix = "sensor_hrv",
                onToggle = { enabled -> onUpdateSimple(SensorConfigCodecs.CONFIG_KEY_HRV, enabled) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HrSensorRow(model: SensorItemUiModel, onToggle: (Boolean) -> Unit, onSelectInterval: (Int) -> Unit) {
    val colors = WatchTheme.colors
    val currentInterval = model.intervalMin ?: 10
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.watch_sensor_hr_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                ConfigStatusBadge(status = model.status, tag = "badge_config_hr")
            }
            Switch(
                checked = model.enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("switch_sensor_hr"),
                colors = SwitchDefaults.colors(checkedTrackColor = colors.metricEnergy)
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SensorConfigCodecs.VALID_HR_INTERVALS.forEach { interval ->
                FilterChip(
                    selected = currentInterval == interval,
                    onClick = { onSelectInterval(interval) },
                    enabled = model.enabled,
                    modifier = Modifier.testTag("hr_interval_chip_$interval"),
                    label = {
                        Text(
                            text = stringResource(R.string.watch_sensor_hr_interval_format, interval),
                            style = MaterialTheme.typography.labelMedium.tabularNumerals()
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.metricEnergy.copy(alpha = 0.20f),
                        selectedLabelColor = colors.metricEnergy
                    )
                )
            }
        }
    }
}

@Composable
private fun SimpleSensorToggleRow(
    title: String,
    model: SensorItemUiModel,
    testTagPrefix: String,
    onToggle: (Boolean) -> Unit
) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            ConfigStatusBadge(status = model.status, tag = "badge_$testTagPrefix")
        }
        Switch(
            checked = model.enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.testTag("switch_$testTagPrefix"),
            colors = SwitchDefaults.colors(checkedTrackColor = colors.metricEnergy)
        )
    }
}

@Composable
fun ConfigStatusBadge(status: ConfigSyncStatus, tag: String, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    val (labelRes, accent) = when (status) {
        ConfigSyncStatus.SYNCED -> R.string.watch_config_badge_synced to colors.metricHrv
        ConfigSyncStatus.PENDING -> R.string.watch_config_badge_pending to colors.metricSteps
        ConfigSyncStatus.DRIFT -> R.string.watch_config_badge_drift to colors.metricHr
        ConfigSyncStatus.UNCONFIGURED -> R.string.watch_config_badge_unset to colors.textMuted
    }
    Surface(
        modifier = modifier.testTag(tag),
        shape = RoundedCornerShape(999.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = accent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}
