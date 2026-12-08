package com.watchcompanion.app.data.diet

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.scale
import com.watchcompanion.app.core.CoroutineDispatchers
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext

/**
 * Manages private sandbox JPEG meal photos (`<= 1024px`, EXIF-stripped, quality 85) under
 * `context.filesDir/meal_photos/<clientUuid>.jpg` (never `cacheDir`, never SQLite BLOBs).
 */
class MealPhotoStorage(private val photosDir: File, private val dispatchers: CoroutineDispatchers) {
    constructor(
        context: Context,
        dispatchers: CoroutineDispatchers
    ) : this(
        photosDir = File(context.applicationContext.filesDir, MEAL_PHOTOS_DIR_NAME),
        dispatchers = dispatchers
    )

    fun fileFor(clientUuid: String): File = File(photosDir, "$clientUuid.jpg")

    fun getExistingFile(clientUuid: String): File? {
        val file = fileFor(clientUuid)
        return file.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }

    suspend fun saveBitmap(
        clientUuid: String,
        bitmap: Bitmap,
        maxDimension: Int = ImageCompressor.DEFAULT_MAX_DIMENSION,
        quality: Int = ImageCompressor.DEFAULT_JPEG_QUALITY
    ): File = withContext(dispatchers.io) {
        if (!photosDir.exists()) {
            photosDir.mkdirs()
        }
        val (targetW, targetH) = computeScaledDimensions(bitmap.width, bitmap.height, maxDimension)
        val scaled = if (targetW != bitmap.width || targetH != bitmap.height) {
            bitmap.scale(targetW, targetH, filter = true)
        } else {
            bitmap
        }
        val target = fileFor(clientUuid)
        val temp = File(photosDir, "$clientUuid.jpg.tmp")
        try {
            FileOutputStream(temp).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(10, 100), out)
            }
            if (target.exists()) {
                target.delete()
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            target
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
            if (temp.exists()) {
                temp.delete()
            }
        }
    }

    suspend fun saveBytes(clientUuid: String, jpegBytes: ByteArray): File = withContext(dispatchers.io) {
        if (!photosDir.exists()) {
            photosDir.mkdirs()
        }
        val target = fileFor(clientUuid)
        val temp = File(photosDir, "$clientUuid.jpg.tmp")
        temp.writeBytes(jpegBytes)
        if (target.exists()) {
            target.delete()
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        target
    }

    suspend fun delete(clientUuid: String): Boolean = withContext(dispatchers.io) {
        val file = fileFor(clientUuid)
        !file.exists() || file.delete()
    }

    private fun computeScaledDimensions(width: Int, height: Int, maxDimension: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxDimension <= 0) return 0 to 0
        val longest = max(width, height)
        if (longest <= maxDimension) return width to height
        val scale = maxDimension.toDouble() / longest.toDouble()
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }

    companion object {
        const val MEAL_PHOTOS_DIR_NAME = "meal_photos"
    }
}
