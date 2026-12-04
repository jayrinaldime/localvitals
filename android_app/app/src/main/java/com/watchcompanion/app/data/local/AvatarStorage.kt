package com.watchcompanion.app.data.local

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.watchcompanion.app.core.CoroutineDispatchers
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min
import kotlinx.coroutines.withContext

/**
 * Manages offline-first 256x256 EXIF-stripped WebP profile avatars under
 * `context.filesDir/avatars/user_<id>.webp` (never `cacheDir`, never SQLite BLOBs).
 */
class AvatarStorage(private val avatarsDir: File, private val dispatchers: CoroutineDispatchers) {
    constructor(
        context: Context,
        dispatchers: CoroutineDispatchers
    ) : this(
        avatarsDir = File(context.applicationContext.filesDir, AVATARS_DIR_NAME),
        dispatchers = dispatchers
    )

    fun avatarFileFor(userId: Long): File = File(avatarsDir, fileNameFor(userId))

    fun relativePathFor(userId: Long): String = "$AVATARS_DIR_NAME/${fileNameFor(userId)}"

    fun getAvatarFile(userId: Long): File? {
        val file = avatarFileFor(userId)
        return file.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }

    suspend fun savePickedAvatar(contentResolver: ContentResolver, uri: Uri, userId: Long): File =
        withContext(dispatchers.io) {
            val source = ImageDecoder.createSource(contentResolver, uri)
            val decoded = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
            }
            try {
                saveBitmapInternal(userId = userId, source = decoded)
            } finally {
                if (!decoded.isRecycled) {
                    decoded.recycle()
                }
            }
        }

    suspend fun saveBitmapAsAvatar(userId: Long, bitmap: Bitmap): File = withContext(dispatchers.io) {
        saveBitmapInternal(userId = userId, source = bitmap)
    }

    suspend fun saveAvatarBytes(userId: Long, webpBytes: ByteArray): File = withContext(dispatchers.io) {
        ensureDirectory()
        val target = avatarFileFor(userId)
        val tempFile = File(avatarsDir, "${fileNameFor(userId)}.tmp")
        tempFile.writeBytes(webpBytes)
        if (target.exists()) {
            target.delete()
        }
        if (!tempFile.renameTo(target)) {
            tempFile.copyTo(target, overwrite = true)
            tempFile.delete()
        }
        target
    }

    suspend fun deleteAvatar(userId: Long): Boolean = withContext(dispatchers.io) {
        val file = avatarFileFor(userId)
        !file.exists() || file.delete()
    }

    suspend fun renameAvatar(fromUserId: Long, toUserId: Long): File? = withContext(dispatchers.io) {
        if (fromUserId == toUserId) return@withContext getAvatarFile(toUserId)
        val source = getAvatarFile(fromUserId) ?: return@withContext null
        ensureDirectory()
        val target = avatarFileFor(toUserId)
        if (target.exists()) {
            target.delete()
        }
        if (!source.renameTo(target)) {
            source.copyTo(target, overwrite = true)
            source.delete()
        }
        target
    }

    private fun saveBitmapInternal(userId: Long, source: Bitmap): File {
        ensureDirectory()
        val croppedAndScaled = centerCropAndScale(source, AVATAR_SIZE_PX)
        val target = avatarFileFor(userId)
        val tempFile = File(avatarsDir, "${fileNameFor(userId)}.tmp")
        try {
            FileOutputStream(tempFile).use { out ->
                croppedAndScaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, WEBP_QUALITY, out)
            }
            if (target.exists()) {
                target.delete()
            }
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }
        } finally {
            if (croppedAndScaled !== source && !croppedAndScaled.isRecycled) {
                croppedAndScaled.recycle()
            }
        }
        return target
    }

    private fun ensureDirectory() {
        if (!avatarsDir.exists()) {
            avatarsDir.mkdirs()
        }
    }

    companion object {
        const val AVATARS_DIR_NAME = "avatars"
        const val AVATAR_SIZE_PX = 256
        const val WEBP_QUALITY = 85

        fun fileNameFor(userId: Long): String = "user_$userId.webp"

        internal fun centerCropAndScale(source: Bitmap, targetSizePx: Int): Bitmap {
            val width = source.width
            val height = source.height
            val side = min(width, height)
            val xOffset = (width - side) / 2
            val yOffset = (height - side) / 2
            val square = if (xOffset == 0 && yOffset == 0 && width == height) {
                source
            } else {
                Bitmap.createBitmap(source, xOffset, yOffset, side, side)
            }
            if (square.width == targetSizePx && square.height == targetSizePx) {
                return square
            }
            val scaled = Bitmap.createScaledBitmap(square, targetSizePx, targetSizePx, true)
            if (square !== source && square !== scaled && !square.isRecycled) {
                square.recycle()
            }
            return scaled
        }
    }
}
