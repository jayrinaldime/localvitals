package com.watchcompanion.app.ui.diet

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import java.util.concurrent.Executors

private const val TAG = "DietScannerCamera"

class ScannerCameraController(private val onCaptureRequested: () -> Unit) {
    fun capture() {
        onCaptureRequested()
    }
}

@Composable
fun DietScannerCameraPreview(
    enableLiveBarcode: Boolean,
    torchEnabled: Boolean,
    onBarcodeScan: (String) -> Unit,
    onStillBitmapCapture: (Bitmap) -> Unit,
    onControllerReady: (ScannerCameraController) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestEnableLiveBarcode by rememberUpdatedState(enableLiveBarcode)
    val latestBarcodeCallback by rememberUpdatedState(onBarcodeScan)
    val latestBitmapCallback by rememberUpdatedState(onStillBitmapCapture)
    val latestControllerReady by rememberUpdatedState(onControllerReady)

    val executor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember { PreviewView(context) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val barcodeScanner = remember {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_EAN_13
            )
            .build()
        BarcodeScanning.getClient(options)
    }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    LaunchedEffect(torchEnabled, boundCamera) {
        boundCamera?.cameraControl?.enableTorch(torchEnabled)
    }

    LaunchedEffect(Unit) {
        latestControllerReady(
            ScannerCameraController {
                imageCapture.takePicture(
                    executor,
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            val rotated = imageProxyToRotatedBitmap(image)
                            image.close()
                            ContextCompat.getMainExecutor(context).execute {
                                latestBitmapCallback(rotated)
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            Log.w(TAG, "Image capture failed", exception)
                        }
                    }
                )
            }
        )
    }

    DisposableEffect(lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null

        providerFuture.addListener(
            {
                runCatching {
                    val cameraProvider = providerFuture.get()
                    provider = cameraProvider
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(executor) { imageProxy ->
                        if (!latestEnableLiveBarcode) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        processBarcodeFrame(
                            imageProxy = imageProxy,
                            barcodeScanner = barcodeScanner,
                            onDetected = { code ->
                                ContextCompat.getMainExecutor(context).execute {
                                    latestBarcodeCallback(code)
                                }
                            }
                        )
                    }

                    cameraProvider.unbindAll()
                    boundCamera = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        imageCapture,
                        analysis
                    )
                    boundCamera?.cameraControl?.enableTorch(torchEnabled)
                }.onFailure { err ->
                    Log.w(TAG, "CameraX bind failed", err)
                }
            },
            ContextCompat.getMainExecutor(context)
        )

        onDispose {
            provider?.unbindAll()
            barcodeScanner.close()
            executor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}

@OptIn(ExperimentalGetImage::class)
private fun processBarcodeFrame(
    imageProxy: ImageProxy,
    barcodeScanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    onDetected: (String) -> Unit
) {
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
        imageProxy.close()
        return
    }
    val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
    barcodeScanner.process(input)
        .addOnSuccessListener { barcodes ->
            val raw = barcodes.firstNotNullOfOrNull { it.rawValue?.trim()?.takeIf(String::isNotEmpty) }
            if (raw != null) {
                onDetected(raw)
            }
        }
        .addOnCompleteListener {
            imageProxy.close()
        }
}

private fun imageProxyToRotatedBitmap(imageProxy: ImageProxy): Bitmap {
    val rawBitmap = imageProxy.toBitmap()
    val rotation = imageProxy.imageInfo.rotationDegrees
    if (rotation == 0) return rawBitmap
    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
    val rotated = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
    if (rotated !== rawBitmap) {
        rawBitmap.recycle()
    }
    return rotated
}

fun recognizeNutritionOrPackText(bitmap: Bitmap, onResult: (String) -> Unit) {
    val recognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    val input = InputImage.fromBitmap(bitmap, 0)
    recognizer.process(input)
        .addOnSuccessListener { visionText ->
            onResult(visionText.text)
        }
        .addOnFailureListener { err ->
            Log.w(TAG, "ML Kit text recognition failed", err)
            onResult("")
        }
        .addOnCompleteListener {
            recognizer.close()
        }
}

fun analyzeBitmapBarcodeAndOcr(bitmap: Bitmap, onResult: (barcode: String?, ocrText: String) -> Unit) {
    val options = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(
            Barcode.FORMAT_UPC_A,
            Barcode.FORMAT_UPC_E,
            Barcode.FORMAT_EAN_8,
            Barcode.FORMAT_EAN_13
        )
        .build()
    val scanner = BarcodeScanning.getClient(options)
    val input = InputImage.fromBitmap(bitmap, 0)
    scanner.process(input)
        .addOnSuccessListener { barcodes ->
            val code = barcodes.firstNotNullOfOrNull { it.rawValue?.trim()?.takeIf(String::isNotEmpty) }
            if (code != null) {
                scanner.close()
                onResult(code, "")
            } else {
                scanner.close()
                recognizeNutritionOrPackText(bitmap) { ocrText ->
                    onResult(null, ocrText)
                }
            }
        }
        .addOnFailureListener { err ->
            Log.w(TAG, "ML Kit bitmap barcode failed", err)
            scanner.close()
            recognizeNutritionOrPackText(bitmap) { ocrText ->
                onResult(null, ocrText)
            }
        }
}
