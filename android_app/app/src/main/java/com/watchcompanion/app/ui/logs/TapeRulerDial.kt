package com.watchcompanion.app.ui.logs

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.domain.TapeUnit
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val CM_PER_INCH = 2.54
private const val MIN_CM = 0.0
private const val MAX_CM = 250.0

/**
 * Shared horizontal tape-ruler dial (`0.1 in` / `0.1 cm` ticks, fixed Sky center pointer).
 *
 * - `interactive = true` (Manual Mode): horizontal drag scrolling with subtle haptic detents and
 *   tap-number keyboard fallback so the soft keyboard never covers the upper part grid.
 * - `interactive = false` (Live `R-Y002` Mode): read-only animated ruler gliding smoothly with
 *   incoming `0x14` hardware readings.
 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun TapeRulerDial(
    valueCm: Double,
    tapeUnit: TapeUnit,
    interactive: Boolean,
    partLabel: String,
    onValueCmChange: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val haptics = LocalHapticFeedback.current
    var showNumberDialog by remember { mutableStateOf(false) }

    val displayValue = remember(valueCm, tapeUnit) {
        val raw = if (tapeUnit == TapeUnit.IN) valueCm / CM_PER_INCH else valueCm
        ((raw * 10.0).roundToInt() / 10.0).toFloat()
    }
    val animatedDisplay by animateFloatAsState(
        targetValue = displayValue,
        animationSpec = tween(durationMillis = if (interactive) 0 else 140),
        label = "tape_ruler_glide"
    )
    val effectiveDisplay = if (interactive) displayValue else animatedDisplay
    val unitSuffix = if (tapeUnit == TapeUnit.IN) "in" else "cm"

    var dragAccumPx by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .then(
                    if (interactive) {
                        Modifier.clickable { showNumberDialog = true }
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .testTag("tape_ruler_readout")
        ) {
            Text(
                text = String.format(Locale.US, "%.1f", effectiveDisplay),
                style = MaterialTheme.typography.displayLarge.tabularNumerals(),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = unitSuffix,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textSecondary,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.bgElevated)
                .then(
                    if (interactive) {
                        Modifier.pointerInput(tapeUnit, valueCm) {
                            val pxPerTenth = 16f
                            detectHorizontalDragGestures(
                                onDragStart = { dragAccumPx = 0f },
                                onHorizontalDrag = { _, dragAmount ->
                                    dragAccumPx += dragAmount
                                    val steps = (dragAccumPx / pxPerTenth).toInt()
                                    if (steps != 0) {
                                        dragAccumPx -= steps * pxPerTenth
                                        val deltaUnit = -steps * 0.1
                                        val deltaCm = if (tapeUnit == TapeUnit.IN) {
                                            deltaUnit * CM_PER_INCH
                                        } else {
                                            deltaUnit
                                        }
                                        val nextCm = (valueCm + deltaCm).coerceIn(MIN_CM, MAX_CM)
                                        if (abs(nextCm - valueCm) > 0.001) {
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType.TextHandleMove
                                            )
                                            onValueCmChange(nextCm)
                                        }
                                    }
                                }
                            )
                        }
                    } else {
                        Modifier
                    }
                )
                .testTag("tape_ruler_canvas")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val centerX = size.width / 2f
                val pxPerTenth = 16.dp.toPx()
                val centerTenths = (effectiveDisplay * 10f).roundToInt()
                val halfVisibleTenths = (size.width / 2f / pxPerTenth).toInt() + 2

                for (offset in -halfVisibleTenths..halfVisibleTenths) {
                    val tickTenths = centerTenths + offset
                    if (tickTenths < 0) continue
                    val x = centerX + offset * pxPerTenth -
                        ((effectiveDisplay * 10f) - centerTenths) * pxPerTenth
                    val isMajor = tickTenths % 10 == 0
                    val isHalf = tickTenths % 5 == 0
                    val tickHeight = when {
                        isMajor -> size.height * 0.55f
                        isHalf -> size.height * 0.36f
                        else -> size.height * 0.22f
                    }
                    drawLine(
                        color = if (isMajor) colors.textSecondary else colors.borderSubtle,
                        start = Offset(x, size.height),
                        end = Offset(x, size.height - tickHeight),
                        strokeWidth = if (isMajor) 2.dp.toPx() else 1.dp.toPx()
                    )
                }

                // Fixed Sky center pointer
                drawLine(
                    color = colors.metricEnergy,
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, size.height),
                    strokeWidth = 3.dp.toPx()
                )
            }
        }
    }

    if (showNumberDialog) {
        var textInput by remember(valueCm, tapeUnit) {
            mutableStateOf(String.format(Locale.US, "%.1f", displayValue))
        }
        AlertDialog(
            onDismissRequest = { showNumberDialog = false },
            containerColor = colors.bgSurface,
            title = {
                Text(
                    text = stringResource(R.string.tape_capture_manual_input_title, partLabel, unitSuffix),
                    color = colors.textPrimary
                )
            },
            text = {
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = textInput.toDoubleOrNull()
                        if (parsed != null && parsed > 0.0) {
                            val cm = if (tapeUnit == TapeUnit.IN) parsed * CM_PER_INCH else parsed
                            onValueCmChange(cm.coerceIn(MIN_CM, MAX_CM))
                        }
                        showNumberDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNumberDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
