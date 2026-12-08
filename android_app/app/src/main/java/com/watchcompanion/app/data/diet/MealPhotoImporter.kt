package com.watchcompanion.app.data.diet

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.location.Location
import android.location.LocationManager
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.ContextCompat
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.data.local.dao.DietDao
import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.data.local.entity.SyncState
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.withContext

data class ExifPhotoMetadata(
    val capturedEpochSeconds: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

data class StagedMealPhoto(
    val tempFile: File,
    val capturedEpochSeconds: Long,
    val latitude: Double? = null,
    val longitude: Double? = null
)

/**
 * Imports meal photos from CameraX bitmaps or Gallery/Share-Sheet URIs, reading EXIF
 * `DateTimeOriginal` / GPS (or device last-known GPS for in-app snaps), inferring meal slots,
 * and persisting compressed EXIF-stripped JPEGs + [PendingMealPhotoEntity] rows.
 */
class MealPhotoImporter(
    private val context: Context,
    private val storage: MealPhotoStorage,
    private val dietDao: DietDao,
    private val clock: Clock,
    private val dispatchers: CoroutineDispatchers
) {
    suspend fun importBitmap(
        userId: Long,
        bitmap: Bitmap,
        mealGroupUuid: String,
        mealTypeOverride: String? = null,
        capturedTsUtc: Long = clock.nowEpochSeconds(),
        latitude: Double? = null,
        longitude: Double? = null,
        notes: String = "",
        zoneId: ZoneId = ZoneId.systemDefault()
    ): PendingMealPhotoEntity {
        val clientUuid = UUID.randomUUID().toString()
        storage.saveBitmap(clientUuid, bitmap)
        val coords = if (latitude != null && longitude != null) {
            latitude to longitude
        } else {
            currentDeviceCoordinates(context)
        }
        val localDate = Instant.ofEpochSecond(capturedTsUtc).atZone(zoneId).toLocalDate().toString()
        val mealType = mealTypeOverride ?: inferMealSlotForEpochSeconds(capturedTsUtc, zoneId)
        val nowUtc = clock.nowEpochSeconds()
        val entity = PendingMealPhotoEntity(
            userId = userId,
            clientUuid = clientUuid,
            mealGroupUuid = mealGroupUuid,
            localDate = localDate,
            capturedTsUtc = capturedTsUtc,
            mealType = mealType,
            notes = notes,
            latitude = coords?.first,
            longitude = coords?.second,
            status = "pending",
            mealEntryClientUuid = null,
            hasImage = true,
            imageSynced = false,
            createdUtc = nowUtc,
            updatedUtc = nowUtc,
            deletedUtc = null,
            syncState = SyncState.PENDING_PUSH
        )
        dietDao.upsertPendingMealPhoto(entity)
        return entity
    }

    suspend fun stageUris(
        uris: List<Uri>,
        contentResolver: ContentResolver = context.contentResolver,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<StagedMealPhoto> = withContext(dispatchers.io) {
        val stagingDir = File(context.cacheDir, "staged_meal_photos").apply { mkdirs() }
        val nowUtc = clock.nowEpochSeconds()
        uris.mapNotNull { uri ->
            runCatching {
                val tempFile = File(stagingDir, "${UUID.randomUUID()}.img")
                contentResolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().use { out -> input.copyTo(out) }
                } ?: return@runCatching null
                val exif = FileInputStream(tempFile).use { stream -> parseExifMetadata(stream, zoneId) }
                StagedMealPhoto(
                    tempFile = tempFile,
                    capturedEpochSeconds = exif.capturedEpochSeconds ?: nowUtc,
                    latitude = exif.latitude,
                    longitude = exif.longitude
                )
            }.getOrNull()
        }
    }

    suspend fun commitStagedPhotos(
        userId: Long,
        staged: List<StagedMealPhoto>,
        capturedTsUtc: Long,
        mealType: String,
        notes: String = "",
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<PendingMealPhotoEntity> = withContext(dispatchers.io) {
        val groupUuid = UUID.randomUUID().toString()
        val created = mutableListOf<PendingMealPhotoEntity>()
        staged.forEach { item ->
            val bitmap = decodeBitmapFromFile(item.tempFile)
            if (bitmap != null) {
                try {
                    val entity = importBitmap(
                        userId = userId,
                        bitmap = bitmap,
                        mealGroupUuid = groupUuid,
                        mealTypeOverride = mealType,
                        capturedTsUtc = capturedTsUtc,
                        latitude = item.latitude,
                        longitude = item.longitude,
                        notes = notes,
                        zoneId = zoneId
                    )
                    created.add(entity)
                } finally {
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                }
            }
            item.tempFile.delete()
        }
        created
    }

    fun cleanupStaged(staged: List<StagedMealPhoto>) {
        staged.forEach { it.tempFile.delete() }
    }

    suspend fun decodeBitmapFromUri(uri: Uri, contentResolver: ContentResolver = context.contentResolver): Bitmap? =
        withContext(dispatchers.io) {
            runCatching {
                val source = ImageDecoder.createSource(contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                }
            }.getOrNull()
        }

    private fun decodeBitmapFromFile(file: File): Bitmap? = runCatching {
        BitmapFactory.decodeFile(file.absolutePath)
    }.getOrNull()

    companion object {
        private val EXIF_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

        /**
         * Infers meal slot from local hour/minute:
         * `04:00–10:29` breakfast, `10:30–14:59` lunch, `15:00–17:29` snack,
         * `17:30–22:29` dinner, else snack.
         */
        fun inferMealSlotForEpochSeconds(epochSeconds: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
            val time = Instant.ofEpochSecond(epochSeconds).atZone(zoneId).toLocalTime()
            val minutes = time.hour * 60 + time.minute
            return when {
                minutes in (4 * 60)..(10 * 60 + 29) -> "breakfast"
                minutes in (10 * 60 + 30)..(14 * 60 + 59) -> "lunch"
                minutes in (15 * 60)..(17 * 60 + 29) -> "snack"
                minutes in (17 * 60 + 30)..(22 * 60 + 29) -> "dinner"
                else -> "snack"
            }
        }

        fun parseExifDateTimeString(raw: String?, zoneId: ZoneId = ZoneId.systemDefault()): Long? {
            val cleaned = raw?.trim()?.takeIf { it.length >= 19 } ?: return null
            return runCatching {
                LocalDateTime.parse(cleaned.take(19), EXIF_DATE_FORMAT)
                    .atZone(zoneId)
                    .toEpochSecond()
            }.getOrNull()
        }

        fun parseExifMetadata(inputStream: InputStream, zoneId: ZoneId = ZoneId.systemDefault()): ExifPhotoMetadata =
            runCatching {
                val exif = ExifInterface(inputStream)
                val rawDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                val epoch = parseExifDateTimeString(rawDate, zoneId)
                val latLon = FloatArray(2)

                @Suppress("DEPRECATION")
                val hasGps = exif.getLatLong(latLon)
                ExifPhotoMetadata(
                    capturedEpochSeconds = epoch,
                    latitude = if (hasGps) latLon[0].toDouble() else null,
                    longitude = if (hasGps) latLon[1].toDouble() else null
                )
            }.getOrDefault(ExifPhotoMetadata())

        @SuppressLint("MissingPermission")
        fun currentDeviceCoordinates(context: Context): Pair<Double, Double>? {
            val fineGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val coarseGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (!fineGranted && !coarseGranted) return null

            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            val best: Location = providers
                .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                .maxByOrNull { it.time }
                ?: return null
            return best.latitude to best.longitude
        }
    }
}
