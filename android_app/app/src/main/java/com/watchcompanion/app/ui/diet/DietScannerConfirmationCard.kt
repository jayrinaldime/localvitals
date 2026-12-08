package com.watchcompanion.app.ui.diet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.ui.theme.WatchTheme

@Composable
fun DietScannerConfirmationCard(
    draft: ScannerConfirmationDraft,
    selectedSlot: MealSlot,
    onDraftChange: ((ScannerConfirmationDraft) -> ScannerConfirmationDraft) -> Unit,
    onConfirmAndLog: () -> Unit,
    onScanAgain: () -> Unit,
    modifier: Modifier = Modifier,
    onSaveToPendingInstead: (() -> Unit)? = null
) {
    val colors = WatchTheme.colors
    var showExtended by remember(draft.source) {
        mutableStateOf(
            draft.fiberG.isNotEmpty() ||
                draft.sugarG.isNotEmpty() ||
                draft.sodiumMg.isNotEmpty() ||
                draft.alcoholKcal.isNotEmpty()
        )
    }

    val kcalNum = draft.kcal.trim().toDoubleOrNull()
    val canConfirm = draft.name.trim().isNotEmpty() && kcalNum != null && kcalNum >= 0.0

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("scanner_confirmation_card"),
        shape = MaterialTheme.shapes.large,
        color = colors.bgSurface,
        tonalElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ConfirmationCardHeader(draft = draft, onScanAgain = onScanAgain)

            if (draft.ocrMatchedFields == 0) {
                Text(
                    text = stringResource(R.string.diet_scanner_ocr_no_fields),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.metricSteps
                )
            }

            OutlinedTextField(
                value = draft.name,
                onValueChange = { v -> onDraftChange { it.copy(name = v) } },
                label = { Text(stringResource(R.string.diet_manual_name_label)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scanner_confirm_name")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.brand,
                    onValueChange = { v -> onDraftChange { it.copy(brand = v) } },
                    label = { Text(stringResource(R.string.diet_scanner_brand_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = draft.servingLabel,
                    onValueChange = { v -> onDraftChange { it.copy(servingLabel = v) } },
                    label = { Text(stringResource(R.string.diet_manual_serving_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.kcal,
                    onValueChange = { v -> onDraftChange { it.copy(kcal = v) } },
                    label = { Text(stringResource(R.string.diet_manual_kcal_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scanner_confirm_kcal")
                )
                OutlinedTextField(
                    value = draft.proteinG,
                    onValueChange = { v -> onDraftChange { it.copy(proteinG = v) } },
                    label = { Text(stringResource(R.string.diet_manual_protein_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.carbsG,
                    onValueChange = { v -> onDraftChange { it.copy(carbsG = v) } },
                    label = { Text(stringResource(R.string.diet_manual_carbs_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = draft.fatG,
                    onValueChange = { v -> onDraftChange { it.copy(fatG = v) } },
                    label = { Text(stringResource(R.string.diet_manual_fat_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }

            TextButton(onClick = { showExtended = !showExtended }) {
                Text(stringResource(R.string.diet_manual_extended_toggle))
            }

            if (showExtended) {
                ExtendedNutrientsFields(draft = draft, onDraftChange = onDraftChange)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = draft.saveToCatalog,
                    onCheckedChange = { checked -> onDraftChange { it.copy(saveToCatalog = checked) } }
                )
                Text(
                    text = stringResource(R.string.diet_manual_save_catalog),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onScanAgain,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.diet_scanner_scan_again_btn))
                }
                Button(
                    onClick = onConfirmAndLog,
                    enabled = canConfirm,
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("scanner_confirm_log_btn")
                ) {
                    Text(
                        stringResource(
                            R.string.diet_scanner_log_to_slot_btn,
                            mealSlotLabel(selectedSlot)
                        )
                    )
                }
            }

            if (draft.source == "ocr" && onSaveToPendingInstead != null) {
                OutlinedButton(
                    onClick = onSaveToPendingInstead,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scanner_save_pending_instead_btn")
                ) {
                    Text(stringResource(R.string.diet_scanner_save_pending_instead))
                }
            }
        }
    }
}

@Composable
private fun ConfirmationCardHeader(draft: ScannerConfirmationDraft, onScanAgain: () -> Unit) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.diet_scanner_confirm_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            if (!draft.barcode.isNullOrBlank()) {
                Text(
                    text = stringResource(R.string.diet_scanner_barcode_badge, draft.barcode),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.stressRelaxed
                )
            }
            if (draft.confidenceNote.isNotBlank()) {
                Text(
                    text = stringResource(R.string.diet_scanner_confidence_badge, draft.confidenceNote),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.metricSpo2
                )
            }
        }
        TextButton(onClick = onScanAgain) {
            Text(stringResource(R.string.diet_scanner_scan_again_btn))
        }
    }
}

@Composable
private fun ExtendedNutrientsFields(
    draft: ScannerConfirmationDraft,
    onDraftChange: ((ScannerConfirmationDraft) -> ScannerConfirmationDraft) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft.fiberG,
                onValueChange = { v -> onDraftChange { it.copy(fiberG = v) } },
                label = { Text(stringResource(R.string.diet_manual_fiber_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = draft.sugarG,
                onValueChange = { v -> onDraftChange { it.copy(sugarG = v) } },
                label = { Text(stringResource(R.string.diet_manual_sugar_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft.sodiumMg,
                onValueChange = { v -> onDraftChange { it.copy(sodiumMg = v) } },
                label = { Text(stringResource(R.string.diet_manual_sodium_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = draft.alcoholKcal,
                onValueChange = { v -> onDraftChange { it.copy(alcoholKcal = v) } },
                label = { Text(stringResource(R.string.diet_manual_alcohol_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
        }
    }
}
