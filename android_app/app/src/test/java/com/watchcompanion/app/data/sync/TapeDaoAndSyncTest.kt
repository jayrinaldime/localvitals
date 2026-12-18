package com.watchcompanion.app.data.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.BodyMeasurementEntity
import com.watchcompanion.app.data.local.entity.BodyMeasurementSessionEntity
import com.watchcompanion.app.data.local.entity.BodyTapeCustomPartEntity
import com.watchcompanion.app.data.local.entity.BodyTapePresetEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.remote.dto.MobileBodyMeasurementDto
import com.watchcompanion.app.data.remote.dto.MobileBodyMeasurementSessionDto
import com.watchcompanion.app.data.remote.dto.MobileProfileSnapshotDto
import com.watchcompanion.app.data.remote.dto.MobileSyncPullResponseDto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TapeDaoAndSyncTest {
    private lateinit var database: WatchDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Suppress("LongMethod")
    @Test
    fun `collectPending markSynced and mergePulledPage handle LWW and tombstones`() = runTest {
        val dao = database.tapeDao()
        val uid = 1L
        val session = BodyMeasurementSessionEntity(
            userId = uid,
            clientUuid = "s-1",
            localDate = "2026-12-10",
            measuredTsUtc = 1_765_000_000L,
            source = "ble_tape_measure",
            notes = "Morning",
            createdUtc = 1_765_000_000L,
            updatedUtc = 1_765_000_100L
        )
        val meas = BodyMeasurementEntity(
            userId = uid,
            clientUuid = "m-1",
            sessionClientUuid = "s-1",
            partKey = "waist",
            valueCm = 82.0,
            source = "ble_tape_measure",
            createdUtc = 1_765_000_000L,
            updatedUtc = 1_765_000_100L
        )
        dao.upsertSessionWithMeasurements(session, listOf(meas))
        dao.upsertCustomPart(
            BodyTapeCustomPartEntity(
                userId = uid,
                clientUuid = "cp-1",
                slotKey = "custom_1",
                label = "L Forearm",
                createdUtc = 1_765_000_000L,
                updatedUtc = 1_765_000_100L
            )
        )
        dao.upsertPreset(
            BodyTapePresetEntity(
                userId = uid,
                clientUuid = "pr-1",
                name = "Core",
                partKeysJson = "[\"waist\",\"hip\"]",
                sortOrder = 0,
                createdUtc = 1_765_000_000L,
                updatedUtc = 1_765_000_100L
            )
        )

        val pending = BodyMeasurementSyncHandler.collectPending(database, uid)
        assertEquals(1, pending.sessions.size)
        assertEquals(1, pending.measurements.size)
        assertEquals(1, pending.customParts.size)
        assertEquals(1, pending.presets.size)

        BodyMeasurementSyncHandler.markSynced(database, uid, pending)
        val afterMark = BodyMeasurementSyncHandler.collectPending(database, uid)
        assertTrue(!afterMark.isNotEmpty)

        // Pull newer measurement + stale session (stale ignored, newer applied)
        val pullPage = MobileSyncPullResponseDto(
            serverUtc = 1_765_000_300L,
            syncVersion = "v2",
            retentionDays = 30,
            sinceUtc = 0L,
            profile = MobileProfileSnapshotDto(
                userId = uid,
                slug = "alex",
                displayName = "Alex",
                timezone = "UTC",
                unitSystem = "metric"
            ),
            bodyMeasurementSessions = listOf(
                MobileBodyMeasurementSessionDto(
                    clientUuid = "s-1",
                    localDate = "2026-12-10",
                    measuredTsUtc = 1_765_000_000L,
                    notes = "Stale",
                    createdUtc = 1_765_000_000L,
                    updatedUtc = 1_765_000_050L
                )
            ),
            bodyMeasurements = listOf(
                MobileBodyMeasurementDto(
                    clientUuid = "m-1",
                    sessionClientUuid = "s-1",
                    partKey = "waist",
                    valueCm = 81.5,
                    createdUtc = 1_765_000_000L,
                    updatedUtc = 1_765_000_250L
                )
            )
        )
        BodyMeasurementSyncHandler.mergePulledPage(database, uid, pullPage)
        val mergedSession = dao.findSessionByUuid(uid, "s-1")!!
        assertEquals("Morning", mergedSession.notes)
        val mergedMeas = dao.findMeasurementByUuid(uid, "m-1")!!
        assertEquals(81.5, mergedMeas.valueCm, 0.001)
        assertEquals(SyncState.SYNCED, mergedMeas.syncState)

        // Soft-delete cascade hides from reactive flows
        dao.softDeleteSessionCascade(uid, "s-1", 1_765_000_400L)
        assertTrue(dao.observeSessions(uid).first().isEmpty())
        assertTrue(dao.observeMeasurements(uid).first().isEmpty())
    }
}
