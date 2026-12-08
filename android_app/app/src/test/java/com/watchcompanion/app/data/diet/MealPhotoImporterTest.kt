package com.watchcompanion.app.data.diet

import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.remote.dto.MobilePendingMealPhotoDto
import com.watchcompanion.app.data.sync.ConflictMerger
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MealPhotoImporterTest {
    private val utc = ZoneId.of("UTC")

    @Test
    fun `inferMealSlotForEpochSeconds maps all time ranges accurately`() {
        fun ts(hour: Int, minute: Int): Long = LocalDateTime.of(2026, 12, 8, hour, minute).atZone(utc).toEpochSecond()

        assertEquals("breakfast", MealPhotoImporter.inferMealSlotForEpochSeconds(ts(7, 30), utc))
        assertEquals("breakfast", MealPhotoImporter.inferMealSlotForEpochSeconds(ts(10, 29), utc))
        assertEquals("lunch", MealPhotoImporter.inferMealSlotForEpochSeconds(ts(10, 30), utc))
        assertEquals("lunch", MealPhotoImporter.inferMealSlotForEpochSeconds(ts(14, 59), utc))
        assertEquals("snack", MealPhotoImporter.inferMealSlotForEpochSeconds(ts(15, 0), utc))
        assertEquals("snack", MealPhotoImporter.inferMealSlotForEpochSeconds(ts(17, 29), utc))
        assertEquals("dinner", MealPhotoImporter.inferMealSlotForEpochSeconds(ts(17, 30), utc))
        assertEquals("dinner", MealPhotoImporter.inferMealSlotForEpochSeconds(ts(22, 29), utc))
        assertEquals("snack", MealPhotoImporter.inferMealSlotForEpochSeconds(ts(23, 30), utc))
        assertEquals("snack", MealPhotoImporter.inferMealSlotForEpochSeconds(ts(2, 0), utc))
    }

    @Test
    fun `parseExifDateTimeString parses EXIF DateTimeOriginal format`() {
        val parsed = MealPhotoImporter.parseExifDateTimeString("2026:12:08 12:34:56", utc)
        val expected = LocalDateTime.of(2026, 12, 8, 12, 34, 56).atZone(utc).toEpochSecond()
        assertEquals(expected, parsed)
        assertNull(MealPhotoImporter.parseExifDateTimeString("invalid", utc))
        assertNull(MealPhotoImporter.parseExifDateTimeString(null, utc))
    }

    @Test
    fun `mergePendingMealPhoto handles LWW, local unuploaded image, and remote tombstone`() {
        val local = PendingMealPhotoEntity(
            userId = 1L,
            clientUuid = "photo-1",
            mealGroupUuid = "group-1",
            localDate = "2026-12-08",
            capturedTsUtc = 1000L,
            mealType = "lunch",
            hasImage = true,
            imageSynced = false,
            createdUtc = 1000L,
            updatedUtc = 1000L,
            syncState = SyncState.SYNCED
        )
        val incomingLogged = MobilePendingMealPhotoDto(
            clientUuid = "photo-1",
            mealGroupUuid = "group-1",
            localDate = "2026-12-08",
            capturedTsUtc = 1000L,
            mealType = "lunch",
            status = "logged",
            mealEntryClientUuid = "entry-1",
            hasImage = false,
            createdUtc = 1000L,
            updatedUtc = 1200L
        )
        val merged = ConflictMerger.mergePendingMealPhoto(local, incomingLogged, 1L)
        assertEquals("logged", merged.status)
        assertEquals("entry-1", merged.mealEntryClientUuid)
        assertTrue(merged.hasImage)
        assertFalse(merged.imageSynced)

        val incomingTombstone = incomingLogged.copy(
            updatedUtc = 1500L,
            deletedUtc = 1500L,
            hasImage = false
        )
        val deleted = ConflictMerger.mergePendingMealPhoto(merged, incomingTombstone, 1L)
        assertEquals(1500L, deleted.deletedUtc)
        assertFalse(deleted.hasImage)
        assertFalse(deleted.imageSynced)
    }
}
