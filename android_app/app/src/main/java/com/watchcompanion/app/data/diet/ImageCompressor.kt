package com.watchcompanion.app.data.diet

import android.graphics.Bitmap
import android.util.Base64
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Resizes and compresses captured food/product photos to `<= 1024px` JPEG with EXIF stripped
 * (re-encoding an in-memory [Bitmap] omits all EXIF headers) before VLM upload.
 */
object ImageCompressor {
    const val DEFAULT_MAX_DIMENSION = 1024
    const val DEFAULT_JPEG_QUALITY = 85

    fun computeScaledDimensions(width: Int, height: Int, maxDimension: Int = DEFAULT_MAX_DIMENSION): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxDimension <= 0) return 0 to 0
        val longest = max(width, height)
        if (longest <= maxDimension) return width to height
        val scale = maxDimension.toDouble() / longest.toDouble()
        val targetW = (width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (height * scale).roundToInt().coerceAtLeast(1)
        return targetW to targetH
    }

    fun compressToBase64Jpeg(
        bitmap: Bitmap,
        maxDimension: Int = DEFAULT_MAX_DIMENSION,
        quality: Int = DEFAULT_JPEG_QUALITY
    ): String {
        val (targetW, targetH) = computeScaledDimensions(bitmap.width, bitmap.height, maxDimension)
        val scaled = if (targetW != bitmap.width || targetH != bitmap.height) {
            bitmap.scale(targetW, targetH, filter = true)
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(10, 100), out)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
