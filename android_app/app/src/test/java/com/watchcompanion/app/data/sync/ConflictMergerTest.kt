package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.remote.dto.MobileBodyWeightDto
import com.watchcompanion.app.data.remote.dto.MobileDailyNoteDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ConflictMergerTest {
    @Test
    fun mergeDailyNote_preservesPhoneTagsWhenServerUpdatesSleepTimes() {
        val local = DailyNoteEntity(
            userId = 1L,
            localDate = "2026-12-05",
            actualSleepStart = null,
            actualSleepEnd = null,
            actualSleepQuality = 4,
            tagsJson = """["workout","caffeine"]""",
            notes = "Felt great",
            createdUtc = 100L,
            updatedUtc = 200L,
            syncState = SyncState.PENDING_PUSH
        )
        val server = MobileDailyNoteDto(
            localDate = "2026-12-05",
            actualSleepStart = "23:15",
            actualSleepEnd = "07:05",
            actualSleepQuality = null,
            tagsJson = null,
            notes = "",
            createdUtc = 90L,
            updatedUtc = 250L
        )

        val merged = ConflictMerger.mergeDailyNote(local, server, userId = 1L)

        assertEquals("23:15", merged.actualSleepStart)
        assertEquals("07:05", merged.actualSleepEnd)
        assertEquals(4, merged.actualSleepQuality)
        assertEquals("""["workout","caffeine"]""", merged.tagsJson)
        assertEquals("Felt great", merged.notes)
        assertEquals(250L, merged.updatedUtc)
        assertEquals(SyncState.PENDING_PUSH, merged.syncState)
    }

    @Test
    fun mergeDailyNote_lwwResolvesSameFieldCollision() {
        val local = DailyNoteEntity(
            userId = 1L,
            localDate = "2026-12-05",
            actualSleepStart = "23:00",
            notes = "Local older note",
            createdUtc = 100L,
            updatedUtc = 200L,
            syncState = SyncState.PENDING_PUSH
        )
        val server = MobileDailyNoteDto(
            localDate = "2026-12-05",
            actualSleepStart = "23:30",
            notes = "Server newer note",
            createdUtc = 100L,
            updatedUtc = 300L
        )

        val merged = ConflictMerger.mergeDailyNote(local, server, userId = 1L)

        assertEquals("23:30", merged.actualSleepStart)
        assertEquals("Server newer note", merged.notes)
        assertEquals(SyncState.SYNCED, merged.syncState)
    }

    @Test
    fun mergeDailyNote_tombstoneWinsWhenNewerThanEdit() {
        val local = DailyNoteEntity(
            userId = 1L,
            localDate = "2026-12-05",
            notes = "Local edit before delete",
            createdUtc = 100L,
            updatedUtc = 200L,
            syncState = SyncState.PENDING_PUSH
        )
        val serverTombstone = MobileDailyNoteDto(
            localDate = "2026-12-05",
            notes = "",
            createdUtc = 100L,
            updatedUtc = 250L,
            deletedUtc = 250L
        )

        val merged = ConflictMerger.mergeDailyNote(local, serverTombstone, userId = 1L)

        assertEquals(250L, merged.deletedUtc)
        assertEquals(SyncState.SYNCED, merged.syncState)
    }

    @Test
    fun mergeDailyNote_localEditSurvivesOlderServerTombstone() {
        val local = DailyNoteEntity(
            userId = 1L,
            localDate = "2026-12-05",
            notes = "Edited after delete",
            createdUtc = 100L,
            updatedUtc = 350L,
            syncState = SyncState.PENDING_PUSH
        )
        val serverTombstone = MobileDailyNoteDto(
            localDate = "2026-12-05",
            notes = "",
            createdUtc = 100L,
            updatedUtc = 250L,
            deletedUtc = 250L
        )

        val merged = ConflictMerger.mergeDailyNote(local, serverTombstone, userId = 1L)

        assertNull(merged.deletedUtc)
        assertEquals("Edited after delete", merged.notes)
        assertEquals(SyncState.PENDING_PUSH, merged.syncState)
    }

    @Test
    fun mergeBodyWeight_usesUpdatedUtcAndTombstoneLww() {
        val local = BodyWeightEntity(
            clientUuid = "uuid-1",
            userId = 1L,
            localDate = "2026-12-05",
            measuredTsUtc = 1000L,
            weightKg = 72.5,
            createdUtc = 1000L,
            updatedUtc = 2000L,
            syncState = SyncState.PENDING_PUSH
        )
        val olderServer = MobileBodyWeightDto(
            clientUuid = "uuid-1",
            localDate = "2026-12-05",
            measuredTsUtc = 1000L,
            weightKg = 73.0,
            createdUtc = 1000L,
            updatedUtc = 1500L
        )
        val newerServerDelete = olderServer.copy(updatedUtc = 2500L, deletedUtc = 2500L)

        assertEquals(72.5, ConflictMerger.mergeBodyWeight(local, olderServer, 1L).weightKg)
        assertEquals(2500L, ConflictMerger.mergeBodyWeight(local, newerServerDelete, 1L).deletedUtc)
    }
}
