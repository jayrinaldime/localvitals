package com.watchcompanion.app.ui.diet

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.watchcompanion.app.R
import com.watchcompanion.app.data.diet.ImageCompressor
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.ui.theme.WatchTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DietScannerScreen(
    uiState: DietScannerUiState,
    onBackClick: () -> Unit,
    onSelectMode: (ScannerMode) -> Unit,
    onSelectSlot: (MealSlot) -> Unit,
    onToggleTorch: () -> Unit,
    onBarcodeDetect: (String) -> Unit,
    onSwitchToLabelOcrWithBarcode: (String) -> Unit,
    onSetRunningOcr: () -> Unit,
    onLabelOcrTextExtract: (String) -> Unit,
    onSetRunningVlm: () -> Unit,
    onPhotoCapture: (ocrText: String, imageBase64: String) -> Unit,
    onSelectLocalPhotoMatch: (FoodItemEntity) -> Unit,
    onRequestVlmEstimate: (imageBase64: String, hint: String) -> Unit,
    onUpdateDraft: ((ScannerConfirmationDraft) -> ScannerConfirmationDraft) -> Unit,
    onConfirmAndLog: () -> Unit,
    onResetScanner: () -> Unit,
    onFallbackToManual: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = WatchTheme.colors
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }
    var cameraController by remember { mutableStateOf<ScannerCameraController?>(null) }
    var manualBarcode by remember { mutableStateOf("") }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .testTag("screen_diet_scanner"),
        containerColor = colors.bgCanvas,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.diet_scanner_title),
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (hasCameraPermission) {
                        IconButton(
                            onClick = onToggleTorch,
                            modifier = Modifier.testTag("scanner_torch_btn")
                        ) {
                            val flashIcon = if (uiState.torchEnabled) {
                                Icons.Default.FlashOn
                            } else {
                                Icons.Default.FlashOff
                            }
                            Icon(
                                imageVector = flashIcon,
                                contentDescription = stringResource(R.string.diet_scanner_torch_toggle)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.bgCanvas)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(MealSlot.entries) { slot ->
                    FilterChip(
                        selected = uiState.selectedSlot == slot,
                        onClick = { onSelectSlot(slot) },
                        label = { Text(mealSlotLabel(slot)) }
                    )
                }
            }

            ScannerModeRow(
                activeMode = uiState.activeMode,
                onSelectMode = onSelectMode
            )

            if (!uiState.pendingBarcode.isNullOrBlank()) {
                Text(
                    text = stringResource(R.string.diet_scanner_pending_barcode_badge, uiState.pendingBarcode),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.stressRelaxed
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black)
            ) {
                if (hasCameraPermission) {
                    DietScannerCameraPreview(
                        activeMode = uiState.activeMode,
                        torchEnabled = uiState.torchEnabled,
                        onBarcodeScan = onBarcodeDetect,
                        onStillBitmapCapture = { bitmap ->
                            handleCapturedBitmap(
                                bitmap = bitmap,
                                mode = uiState.activeMode,
                                onSetRunningOcr = onSetRunningOcr,
                                onLabelOcrTextExtract = onLabelOcrTextExtract,
                                onSetRunningVlm = onSetRunningVlm,
                                onPhotoCapture = onPhotoCapture
                            )
                        },
                        onControllerReady = { controller -> cameraController = controller },
                        modifier = Modifier.fillMaxSize()
                    )

                    ScannerViewfinderOverlay(
                        activeMode = uiState.activeMode,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (uiState.activeMode != ScannerMode.BARCODE && uiState.status is ScannerStatus.Idle) {
                        Button(
                            onClick = { cameraController?.capture() },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 16.dp)
                                .testTag("scanner_capture_btn")
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (uiState.activeMode == ScannerMode.LABEL_OCR) {
                                    stringResource(R.string.diet_scanner_capture_label_btn)
                                } else {
                                    stringResource(R.string.diet_scanner_snap_photo_btn)
                                }
                            )
                        }
                    }
                } else {
                    CameraPermissionPrompt(
                        onGrantClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }

            if (uiState.activeMode == ScannerMode.BARCODE && uiState.status is ScannerStatus.Idle) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = manualBarcode,
                        onValueChange = { manualBarcode = it },
                        placeholder = { Text(stringResource(R.string.diet_scanner_manual_barcode_hint)) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("scanner_manual_barcode_input")
                    )
                    Button(
                        onClick = { onBarcodeDetect(manualBarcode) },
                        enabled = manualBarcode.trim().isNotEmpty(),
                        modifier = Modifier.testTag("scanner_manual_lookup_btn")
                    ) {
                        Text(stringResource(R.string.diet_scanner_lookup_btn))
                    }
                }
            }

            ScannerStatusArea(
                uiState = uiState,
                onSwitchToLabelOcrWithBarcode = onSwitchToLabelOcrWithBarcode,
                onSelectLocalPhotoMatch = onSelectLocalPhotoMatch,
                onRequestVlmEstimate = onRequestVlmEstimate,
                onUpdateDraft = onUpdateDraft,
                onConfirmAndLog = onConfirmAndLog,
                onResetScanner = onResetScanner,
                onFallbackToManual = onFallbackToManual
            )
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

private fun handleCapturedBitmap(
    bitmap: Bitmap,
    mode: ScannerMode,
    onSetRunningOcr: () -> Unit,
    onLabelOcrTextExtract: (String) -> Unit,
    onSetRunningVlm: () -> Unit,
    onPhotoCapture: (ocrText: String, imageBase64: String) -> Unit
) {
    when (mode) {
        ScannerMode.LABEL_OCR -> {
            onSetRunningOcr()
            recognizeNutritionOrPackText(bitmap) { text ->
                bitmap.recycle()
                onLabelOcrTextExtract(text)
            }
        }
        ScannerMode.PHOTO_VLM -> {
            onSetRunningVlm()
            val base64 = ImageCompressor.compressToBase64Jpeg(bitmap)
            recognizeNutritionOrPackText(bitmap) { text ->
                bitmap.recycle()
                onPhotoCapture(text, base64)
            }
        }
        ScannerMode.BARCODE -> bitmap.recycle()
    }
}

@Composable
private fun ScannerModeRow(activeMode: ScannerMode, onSelectMode: (ScannerMode) -> Unit) {
    val modes = listOf(
        ScannerMode.BARCODE to R.string.diet_scanner_mode_barcode,
        ScannerMode.PHOTO_VLM to R.string.diet_scanner_mode_photo,
        ScannerMode.LABEL_OCR to R.string.diet_scanner_mode_label_ocr
    )
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        modes.forEachIndexed { index, (mode, labelRes) ->
            SegmentedButton(
                selected = activeMode == mode,
                onClick = { onSelectMode(mode) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                modifier = Modifier.testTag("scanner_mode_${mode.name.lowercase()}")
            ) {
                Text(stringResource(labelRes), maxLines = 1)
            }
        }
    }
}

@Composable
private fun ScannerViewfinderOverlay(activeMode: ScannerMode, modifier: Modifier = Modifier) {
    Box(modifier = modifier.padding(24.dp)) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.88f)
                .height(if (activeMode == ScannerMode.BARCODE) 150.dp else 240.dp)
                .border(
                    border = BorderStroke(2.dp, Color.White.copy(alpha = 0.75f)),
                    shape = RoundedCornerShape(14.dp)
                )
        )
        Surface(
            color = Color.Black.copy(alpha = 0.6f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Text(
                text = when (activeMode) {
                    ScannerMode.BARCODE -> stringResource(R.string.diet_scanner_hint_barcode)
                    ScannerMode.PHOTO_VLM -> stringResource(R.string.diet_scanner_hint_photo)
                    ScannerMode.LABEL_OCR -> stringResource(R.string.diet_scanner_hint_label_ocr)
                },
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun CameraPermissionPrompt(onGrantClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = stringResource(R.string.diet_scanner_permission_title),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = stringResource(R.string.diet_scanner_permission_rationale),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
        Button(onClick = onGrantClick) {
            Text(stringResource(R.string.diet_scanner_permission_grant))
        }
    }
}

@Composable
private fun ScannerStatusArea(
    uiState: DietScannerUiState,
    onSwitchToLabelOcrWithBarcode: (String) -> Unit,
    onSelectLocalPhotoMatch: (FoodItemEntity) -> Unit,
    onRequestVlmEstimate: (imageBase64: String, hint: String) -> Unit,
    onUpdateDraft: ((ScannerConfirmationDraft) -> ScannerConfirmationDraft) -> Unit,
    onConfirmAndLog: () -> Unit,
    onResetScanner: () -> Unit,
    onFallbackToManual: () -> Unit
) {
    when (val status = uiState.status) {
        is ScannerStatus.Idle -> Unit
        is ScannerStatus.SearchingBarcode -> LoadingStatusBanner(
            text = stringResource(R.string.diet_scanner_searching_barcode, status.barcode)
        )
        is ScannerStatus.RunningOcr -> LoadingStatusBanner(
            text = stringResource(R.string.diet_scanner_running_ocr)
        )
        is ScannerStatus.RunningVlm -> LoadingStatusBanner(
            text = stringResource(R.string.diet_scanner_running_vlm)
        )
        is ScannerStatus.BarcodeMiss -> BarcodeMissCard(
            status = status,
            onSwitchToLabelOcr = { onSwitchToLabelOcrWithBarcode(status.barcode) },
            onScanAgain = onResetScanner
        )
        is ScannerStatus.PhotoLocalMatches -> PhotoLocalMatchesCard(
            status = status,
            onSelectFood = onSelectLocalPhotoMatch,
            onAskVlm = { onRequestVlmEstimate(status.imageBase64, status.ocrHint) }
        )
        is ScannerStatus.VlmUnavailable -> VlmUnavailableCard(
            status = status,
            onSwitchToLabelOcr = { onSwitchToLabelOcrWithBarcode("") },
            onFallbackToManual = onFallbackToManual
        )
        is ScannerStatus.ReadyToConfirm -> {
            val draft = uiState.confirmationDraft
            if (draft != null) {
                DietScannerConfirmationCard(
                    draft = draft,
                    selectedSlot = uiState.selectedSlot,
                    onDraftChange = onUpdateDraft,
                    onConfirmAndLog = onConfirmAndLog,
                    onScanAgain = onResetScanner,
                    modifier = Modifier.heightIn(max = 380.dp)
                )
            }
        }
    }
}

@Composable
private fun LoadingStatusBanner(text: String) {
    val colors = WatchTheme.colors
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.bgSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(text = text, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
        }
    }
}

@Composable
private fun BarcodeMissCard(
    status: ScannerStatus.BarcodeMiss,
    onSwitchToLabelOcr: () -> Unit,
    onScanAgain: () -> Unit
) {
    val colors = WatchTheme.colors
    val message = when (status.reason) {
        BarcodeMissReason.NOT_FOUND ->
            stringResource(R.string.diet_scanner_barcode_not_found, status.barcode)
        BarcodeMissReason.OFFLINE ->
            stringResource(R.string.diet_scanner_barcode_offline, status.barcode)
        BarcodeMissReason.OFF_DISABLED ->
            stringResource(R.string.diet_scanner_barcode_off_disabled, status.barcode)
        BarcodeMissReason.NETWORK_ERROR ->
            stringResource(R.string.diet_scanner_barcode_network_error, status.barcode, status.detail)
    }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.bgSurface,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scanner_barcode_miss_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = message, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onScanAgain, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.diet_scanner_scan_again_btn))
                }
                Button(
                    onClick = onSwitchToLabelOcr,
                    modifier = Modifier
                        .weight(1.3f)
                        .testTag("scanner_handoff_ocr_btn")
                ) {
                    Text(stringResource(R.string.diet_scanner_switch_to_ocr_btn))
                }
            }
        }
    }
}

@Composable
private fun PhotoLocalMatchesCard(
    status: ScannerStatus.PhotoLocalMatches,
    onSelectFood: (FoodItemEntity) -> Unit,
    onAskVlm: () -> Unit
) {
    val colors = WatchTheme.colors
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.bgSurface,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scanner_local_matches_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.diet_scanner_local_matches_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            status.matches.forEach { match ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = colors.bgCanvas,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectFood(match.foodItem) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = match.foodItem.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "${match.foodItem.servingSizeLabel} · ${match.foodItem.kcal.toInt()} kcal",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                        Text(
                            text = stringResource(R.string.diet_picker_add_btn),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.stressRelaxed
                        )
                    }
                }
            }
            OutlinedButton(
                onClick = onAskVlm,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.diet_scanner_ask_vlm_anyway_btn))
            }
        }
    }
}

@Composable
private fun VlmUnavailableCard(
    status: ScannerStatus.VlmUnavailable,
    onSwitchToLabelOcr: () -> Unit,
    onFallbackToManual: () -> Unit
) {
    val colors = WatchTheme.colors
    val message = when (status.reason) {
        VlmFailureReason.NOT_CONFIGURED -> stringResource(R.string.diet_scanner_vlm_no_server)
        VlmFailureReason.OFFLINE -> stringResource(R.string.diet_scanner_vlm_offline)
        VlmFailureReason.PROVIDER_UNAVAILABLE ->
            stringResource(R.string.diet_scanner_vlm_unavailable, status.detail)
    }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.bgSurface,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scanner_vlm_unavailable_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = message, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onFallbackToManual, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.diet_picker_tab_manual))
                }
                Button(onClick = onSwitchToLabelOcr, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.diet_scanner_switch_to_ocr_btn))
                }
            }
        }
    }
}
