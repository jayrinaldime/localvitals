package com.watchcompanion.app.data.local

import androidx.room.Room
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.BodyHeightEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.OFFLINE_USER_ID
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class WatchDatabaseDaoTest {
    private lateinit var db: WatchDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            WatchDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun heartRateAndSleepUpserts_deduplicateByNaturalCompositeKeysWithoutSegmentLoss() = runTest {
        val mac = "AA:BB:CC:DD:EE:FF"
        val hrRow1 = HeartRate5mEntity(
            userId = 1L,
            sourceDeviceMac = mac,
            localDate = "2026-12-05",
            slotIndex = 12,
            bucketTsUtc = 1_796_432_400L,
            tzOffsetMin = 540,
            bpm = 64,
            syncState = SyncState.SYNCED
        )
        db.telemetryDao().upsertHeartRate(listOf(hrRow1))
        db.telemetryDao().upsertHeartRate(listOf(hrRow1.copy(bpm = 66)))

        val storedHr = db.dashboardDao().observeHeartRate(1L, "2026-12-05").first()
        assertEquals(1, storedHr.size)
        assertEquals(66, storedHr.single().bpm)

        val sessionKey = SleepSessionEntity.buildSessionKey(1L, mac, isNap = false, startTsUtc = 1_796_400_000L)
        val session = SleepSessionEntity(
            sessionKey = sessionKey,
            userId = 1L,
            sourceDeviceMac = mac,
            localDate = "2026-12-05",
            isNap = false,
            startTsUtc = 1_796_400_000L,
            endTsUtc = 1_796_425_200L,
            tzOffsetMin = 540,
            totalMin = 420,
            deepMin = 110,
            lightMin = 210,
            remMin = 80,
            awakeMin = 20,
            protocolVersion = "0x27",
            segmentsSha256 = "abc123",
            syncState = SyncState.SYNCED
        )
        val segments = listOf(
            SleepSegmentEntity(sessionKey, 0, "deep", 1, 1_796_400_000L, 110),
            SleepSegmentEntity(sessionKey, 1, "light", 2, 1_796_406_600L, 210)
        )
        db.telemetryDao().upsertSleepSessionWithSegments(session, segments)

        // Re-syncing session metadata with empty segment list must NOT wipe existing segments
        db.telemetryDao().upsertSleepSessionWithSegments(session.copy(totalMin = 425), emptyList())

        val loadedSessions = db.dashboardDao()
            .observeSleepSessionsForWindow(1L, "2026-12-05", "2026-12-06")
            .first()
        assertEquals(1, loadedSessions.size)
        assertEquals(425, loadedSessions.single().session.totalMin)
        assertEquals(2, loadedSessions.single().segments.size)
    }

    @Test
    fun softDeleteTombstones_hiddenFromUiFlows_butReturnedByPendingPush() = runTest {
        val mac = "AA:BB:CC:DD:EE:FF"
        val note = DailyNoteEntity(
            userId = 1L,
            localDate = "2026-12-05",
            notes = "Felt great",
            createdUtc = 1_000L,
            updatedUtc = 1_000L,
            syncState = SyncState.SYNCED
        )
        db.dailyNoteDao().upsert(note)
        db.dailyNoteDao().softDelete(1L, "2026-12-05", deletedUtc = 2_000L, updatedUtc = 2_000L)

        assertNull(db.dailyNoteDao().observeNote(1L, "2026-12-05").first())
        assertTrue(db.dailyNoteDao().observeNotes(1L).first().isEmpty())
        val pendingNotes = db.dailyNoteDao().getPendingPush(1L)
        assertEquals(1, pendingNotes.size)
        assertEquals(2_000L, pendingNotes.single().deletedUtc)

        val weight = BodyWeightEntity(
            clientUuid = "weight-uuid-1",
            userId = 1L,
            localDate = "2026-12-05",
            measuredTsUtc = 1_000L,
            weightKg = 72.5,
            createdUtc = 1_000L,
            updatedUtc = 1_000L,
            syncState = SyncState.SYNCED
        )
        db.bodyLogDao().upsertWeight(weight)
        db.bodyLogDao().softDeleteWeight(1L, "weight-uuid-1", deletedUtc = 2_000L, updatedUtc = 2_000L)
        assertTrue(db.bodyLogDao().observeWeightLogs(1L).first().isEmpty())
        assertEquals(1, db.bodyLogDao().getPendingWeightPush(1L).size)

        val height = BodyHeightEntity(
            clientUuid = "height-uuid-1",
            userId = 1L,
            localDate = "2026-12-05",
            measuredTsUtc = 1_000L,
            heightCm = 178.0,
            createdUtc = 1_000L,
            updatedUtc = 1_000L,
            syncState = SyncState.SYNCED
        )
        db.bodyLogDao().upsertHeight(height)
        db.bodyLogDao().softDeleteHeight(1L, "height-uuid-1", deletedUtc = 2_000L, updatedUtc = 2_000L)
        assertTrue(db.bodyLogDao().observeHeightLogs(1L).first().isEmpty())
        assertEquals(1, db.bodyLogDao().getPendingHeightPush(1L).size)

        val desired = DesiredDeviceConfigEntity(
            deviceMac = mac,
            configKey = "hr_interval",
            configJson = """{"enabled":true,"interval_min":5}""",
            updatedUtc = 1_000L,
            syncState = SyncState.SYNCED
        )
        db.deviceConfigDao().upsertDesiredConfig(desired)
        db.deviceConfigDao().softDeleteDesiredConfig(mac, "hr_interval", deletedUtc = 2_000L, updatedUtc = 2_000L)
        assertTrue(db.deviceConfigDao().observeDesiredConfigs(mac).first().isEmpty())
        assertEquals(1, db.deviceConfigDao().getPendingDesiredPush().size)
    }

    @Test
    fun getPendingCount_updatesReactivelyAcrossMutableTablesAndTelemetry() = runTest {
        val mac = "AA:BB:CC:DD:EE:FF"
        assertEquals(0, db.dashboardDao().getPendingCount().first())

        db.dailyNoteDao().upsert(
            DailyNoteEntity(
                userId = 1L,
                localDate = "2026-12-05",
                notes = "Morning run",
                createdUtc = 1_000L,
                updatedUtc = 1_000L,
                syncState = SyncState.PENDING_PUSH
            )
        )
        assertEquals(1, db.dashboardDao().getPendingCount().first())

        db.bodyLogDao().upsertWeight(
            BodyWeightEntity(
                clientUuid = "w-1",
                userId = 1L,
                localDate = "2026-12-05",
                measuredTsUtc = 1_000L,
                weightKg = 70.0,
                createdUtc = 1_000L,
                updatedUtc = 1_000L,
                syncState = SyncState.PENDING_PUSH
            )
        )
        assertEquals(2, db.dashboardDao().getPendingCount().first())

        db.bodyLogDao().upsertHeight(
            BodyHeightEntity(
                clientUuid = "h-1",
                userId = 1L,
                localDate = "2026-12-05",
                measuredTsUtc = 1_000L,
                heightCm = 175.0,
                createdUtc = 1_000L,
                updatedUtc = 1_000L,
                syncState = SyncState.PENDING_PUSH
            )
        )
        assertEquals(3, db.dashboardDao().getPendingCount().first())

        db.deviceConfigDao().upsertDesiredConfig(
            DesiredDeviceConfigEntity(
                deviceMac = mac,
                configKey = "spo2_monitor",
                configJson = """{"enabled":true}""",
                updatedUtc = 1_000L,
                syncState = SyncState.PENDING_PUSH
            )
        )
        assertEquals(4, db.dashboardDao().getPendingCount().first())

        db.telemetryDao().upsertHeartRate(
            listOf(
                HeartRate5mEntity(
                    userId = 1L,
                    sourceDeviceMac = mac,
                    localDate = "2026-12-05",
                    slotIndex = 0,
                    bucketTsUtc = 1_796_400_000L,
                    tzOffsetMin = 0,
                    bpm = 62,
                    syncState = SyncState.PENDING_PUSH
                )
            )
        )
        assertEquals(5, db.dashboardDao().getPendingCount().first())

        db.dailyNoteDao().markSynced(1L, listOf("2026-12-05"))
        db.bodyLogDao().markWeightsSynced(1L, listOf("w-1"))
        db.bodyLogDao().markHeightsSynced(1L, listOf("h-1"))
        db.deviceConfigDao().markDesiredSynced(mac, listOf("spo2_monitor"))
        db.telemetrySyncDao().markAllTelemetrySynced(1L, mac)

        assertEquals(0, db.dashboardDao().getPendingCount().first())
    }

    @Test
    fun observeSleepSessionsForWindow_includesNextDayEveningSpillover() = runTest {
        val mac = "AA:BB:CC:DD:EE:FF"
        val day1Key = SleepSessionEntity.buildSessionKey(1L, mac, false, 1_796_400_000L)
        val day2Key = SleepSessionEntity.buildSessionKey(1L, mac, false, 1_796_480_000L)
        db.telemetryDao().upsertSleepSession(
            SleepSessionEntity(
                sessionKey = day1Key,
                userId = 1L,
                sourceDeviceMac = mac,
                localDate = "2026-12-05",
                isNap = false,
                startTsUtc = 1_796_400_000L,
                endTsUtc = 1_796_425_000L,
                tzOffsetMin = 0,
                totalMin = 416,
                deepMin = 100,
                lightMin = 216,
                remMin = 80,
                awakeMin = 20
            )
        )
        db.telemetryDao().upsertSleepSession(
            SleepSessionEntity(
                sessionKey = day2Key,
                userId = 1L,
                sourceDeviceMac = mac,
                localDate = "2026-12-06",
                isNap = false,
                startTsUtc = 1_796_480_000L,
                endTsUtc = 1_796_505_000L,
                tzOffsetMin = 0,
                totalMin = 416,
                deepMin = 95,
                lightMin = 220,
                remMin = 81,
                awakeMin = 20
            )
        )

        val window = db.dashboardDao()
            .observeSleepSessionsForWindow(1L, "2026-12-05", "2026-12-06")
            .first()
        assertEquals(2, window.size)
        assertEquals(listOf("2026-12-05", "2026-12-06"), window.map { it.session.localDate })
    }

    @Test
    fun remapLocalUserId_migratesOfflineSentinelProfileAndChildDataAtomically() = runTest {
        val mac = "AA:BB:CC:DD:EE:FF"
        db.profileDao().upsertProfile(
            UserProfileEntity(
                userId = OFFLINE_USER_ID,
                slug = "local-user",
                displayName = "Offline User",
                createdUtc = 1_000L,
                updatedUtc = 1_000L
            )
        )
        db.dailyNoteDao().upsert(
            DailyNoteEntity(
                userId = OFFLINE_USER_ID,
                localDate = "2026-12-05",
                notes = "Offline entry",
                createdUtc = 1_000L,
                updatedUtc = 1_000L
            )
        )
        val offlineSleepKey = SleepSessionEntity.buildSessionKey(
            OFFLINE_USER_ID,
            mac,
            isNap = false,
            startTsUtc = 1_796_400_000L
        )
        db.telemetryDao().upsertSleepSessionWithSegments(
            session = SleepSessionEntity(
                sessionKey = offlineSleepKey,
                userId = OFFLINE_USER_ID,
                sourceDeviceMac = mac,
                localDate = "2026-12-05",
                isNap = false,
                startTsUtc = 1_796_400_000L,
                endTsUtc = 1_796_425_000L,
                tzOffsetMin = 0,
                totalMin = 416,
                deepMin = 100,
                lightMin = 216,
                remMin = 80,
                awakeMin = 20,
                syncState = SyncState.PENDING_PUSH
            ),
            segments = listOf(
                SleepSegmentEntity(offlineSleepKey, 0, "deep", 1, 1_796_400_000L, 100)
            )
        )

        db.userMigrationDao().remapLocalUserId(fromUserId = OFFLINE_USER_ID, toUserId = 42L)

        assertNull(db.profileDao().getProfile(OFFLINE_USER_ID))
        assertNotNull(db.profileDao().getProfile(42L))
        assertEquals("Offline entry", db.dailyNoteDao().observeNote(42L, "2026-12-05").first()?.notes)

        val migratedSleep = db.dashboardDao()
            .observeSleepSessionsForWindow(42L, "2026-12-05", "2026-12-06")
            .first()
        assertEquals(1, migratedSleep.size)
        val expectedNewKey = SleepSessionEntity.buildSessionKey(42L, mac, false, 1_796_400_000L)
        assertEquals(expectedNewKey, migratedSleep.single().session.sessionKey)
        assertEquals(1, migratedSleep.single().segments.size)
        assertEquals(expectedNewKey, migratedSleep.single().segments.single().sessionKey)
    }

    @Test
    fun observeBatteryReadings_filtersRangeAndOrdersAscending() = runTest {
        val mac = "AA:BB:CC:DD:EE:FF"
        db.profileDao().upsertDevice(
            DeviceEntity(
                deviceMac = mac,
                name = "HK13_XXXX",
                firstSeenUtc = 100L,
                lastSeenUtc = 500L
            )
        )
        db.telemetryDao().upsertBatteryReadings(
            listOf(
                BatteryReadingEntity(mac, 50L, 90, false, "poll"),
                BatteryReadingEntity(mac, 300L, 72, true, "poll"),
                BatteryReadingEntity(mac, 200L, 65, false, "poll"),
                BatteryReadingEntity(mac, 500L, 98, false, "poll")
            )
        )
        val rows = db.dashboardDao().observeBatteryReadings(mac, 100L, 400L).first()
        assertEquals(listOf(200L, 300L), rows.map { it.recordedTsUtc })
        assertEquals(listOf(65, 72), rows.map { it.levelPct })
    }
}
