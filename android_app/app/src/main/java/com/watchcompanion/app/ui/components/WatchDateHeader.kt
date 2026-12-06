package com.watchcompanion.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun WatchDateHeader(
    selectedDate: LocalDate,
    todayDate: LocalDate,
    onStepDate: (Long) -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    allowFutureDates: Boolean = false,
    prevButtonTag: String = "date_prev",
    labelTag: String = "date_label",
    nextButtonTag: String = "date_next"
) {
    val colors = WatchTheme.colors
    var showDatePicker by remember { mutableStateOf(false) }
    val nextEnabled = allowFutureDates || selectedDate < todayDate
    val dateLabel = formatWatchDateLabel(selectedDate, todayDate)

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = { onStepDate(-1L) },
            modifier = Modifier.testTag(prevButtonTag)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.notes_prev_day_cd),
                tint = colors.textPrimary
            )
        }

        Surface(
            onClick = { showDatePicker = true },
            shape = RoundedCornerShape(999.dp),
            color = colors.bgSurface,
            border = BorderStroke(1.dp, colors.borderSubtle),
            modifier = Modifier.testTag(labelTag)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CalendarToday,
                    contentDescription = stringResource(R.string.notes_pick_date_cd),
                    tint = colors.metricEnergy,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.titleSmall.tabularNumerals(),
                    color = colors.textPrimary
                )
            }
        }

        IconButton(
            onClick = { onStepDate(1L) },
            enabled = nextEnabled,
            modifier = Modifier.testTag(nextButtonTag)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(R.string.notes_next_day_cd),
                tint = if (nextEnabled) colors.textPrimary else colors.textMuted
            )
        }
    }

    if (showDatePicker) {
        WatchDatePickerDialog(
            selectedDate = selectedDate,
            todayDate = todayDate,
            allowFutureDates = allowFutureDates,
            onSelectDate = onSelectDate,
            onDismiss = { showDatePicker = false }
        )
    }
}

@Composable
fun formatWatchDateLabel(selectedDate: LocalDate, todayDate: LocalDate): String {
    val monthDay = remember(selectedDate) {
        selectedDate.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
    }
    val dayMonthDay = remember(selectedDate) {
        selectedDate.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
    }
    return when (selectedDate) {
        todayDate -> stringResource(R.string.date_header_today_format, monthDay)
        todayDate.minusDays(1) -> stringResource(R.string.date_header_yesterday_format, monthDay)
        else -> dayMonthDay
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchDatePickerDialog(
    selectedDate: LocalDate,
    todayDate: LocalDate,
    allowFutureDates: Boolean,
    onSelectDate: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val initialMillis = remember(selectedDate) {
        selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val maxMillis = remember(todayDate) {
        todayDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val selectableDates = remember(allowFutureDates, maxMillis, todayDate) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = allowFutureDates || utcTimeMillis <= maxMillis

            override fun isSelectableYear(year: Int): Boolean = allowFutureDates || year <= todayDate.year
        }
    }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        selectableDates = selectableDates
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        onSelectDate(todayDate)
                        onDismiss()
                    },
                    modifier = Modifier.testTag("date_picker_today_btn")
                ) {
                    Text(text = stringResource(R.string.date_header_today_action))
                }
                TextButton(
                    onClick = {
                        val millis = datePickerState.selectedDateMillis
                        if (millis != null) {
                            val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                            onSelectDate(picked)
                        }
                        onDismiss()
                    },
                    modifier = Modifier.testTag("date_picker_confirm_btn")
                ) {
                    Text(text = stringResource(R.string.action_done))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}
