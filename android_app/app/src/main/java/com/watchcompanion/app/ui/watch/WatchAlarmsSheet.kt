package com.watchcompanion.app.ui.watch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.DeviceAlarmEntity
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchAlarmsSheet(
    alarms: List<DeviceAlarmEntity>,
    onDismiss: () -> Unit,
    onAddAlarm: (hour: Int, minute: Int, title: String) -> Unit,
    onToggleAlarm: (DeviceAlarmEntity, Boolean) -> Unit,
    onDeleteAlarm: (DeviceAlarmEntity) -> Unit
) {
    val colors = WatchTheme.colors
    var hourText by remember { mutableStateOf("07") }
    var minuteText by remember { mutableStateOf("00") }
    var titleText by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.helio_alarms_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )

            if (alarms.isEmpty()) {
                Text(
                    text = stringResource(R.string.helio_alarms_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(alarms, key = { it.alarmSlot }) { alarm ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = String.format(Locale.US, "%02d:%02d", alarm.hour, alarm.minute),
                                    style = MaterialTheme.typography.titleMedium.tabularNumerals(),
                                    color = colors.textPrimary
                                )
                                if (alarm.title.isNotBlank()) {
                                    Text(
                                        text = alarm.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = alarm.enabled,
                                    onCheckedChange = { onToggleAlarm(alarm, it) },
                                    colors = SwitchDefaults.colors(checkedTrackColor = colors.metricEnergy)
                                )
                                IconButton(onClick = { onDeleteAlarm(alarm) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.helio_alarms_delete_cd),
                                        tint = colors.textSecondary
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = colors.borderSubtle)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = hourText,
                    onValueChange = { if (it.length <= 2) hourText = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.helio_alarms_hour_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(0.25f)
                )
                OutlinedTextField(
                    value = minuteText,
                    onValueChange = { if (it.length <= 2) minuteText = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.helio_alarms_minute_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(0.25f)
                )
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text(stringResource(R.string.helio_alarms_label_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(0.5f)
                )
            }

            Button(
                onClick = {
                    val hr = hourText.toIntOrNull()?.coerceIn(0, 23) ?: 7
                    val mn = minuteText.toIntOrNull()?.coerceIn(0, 59) ?: 0
                    onAddAlarm(hr, mn, titleText.trim())
                    titleText = ""
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text(
                    text = stringResource(R.string.helio_alarms_add_btn),
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
