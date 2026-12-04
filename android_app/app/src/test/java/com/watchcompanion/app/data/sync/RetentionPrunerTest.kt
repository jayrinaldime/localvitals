package com.watchcompanion.app.data.sync

import androidx.room.Room
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.EnergyScore5mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.PointMeasurementEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.testutil.FakeClock
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RetentionPrunerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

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
    fun prune_deletesOldSyncedRowsAcrossAll6RetentionWindows_andNeverDeletesPendingPush() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val today = LocalDate.of(2026, 12, 5)
        val fakeClock = FakeClock(today.atTime(12, 0).toEpochSecond(ZoneOffset.UTC))
        val pruner = RetentionPruner(
            retentionDao = db.retentionDao(),
            clock = fakeClock,
            dispatchers = TestCoroutineDispatchers(dispatcher),
            databaseFileProvider = { null },
            zoneIdProvider = { ZoneOffset.UTC }
        )
        val mac = "AA:BB:CC:DD:EE:FF"

        for (retentionDays in AppPreferences.ALLOWED_RETENTION_DAYS.sorted()) {
            val cutoff = today.minusDays(retentionDays.toLong())
            val oldDate = cutoff.minusDays(1)
            val keptDate = cutoff
            val (oldSleepKey, pendingSleepKey) = seedTelemetryWindow(mac, oldDate, keptDate)

            val deleted = pruner.prune(retentionDays)
            assertTrue("Expected rows pruned for retentionDays=$retentionDays", deleted >= 9)

            // Old SYNCED HR is deleted; old PENDING_PUSH HR is preserved; in-window SYNCED HR is preserved
            val oldDateHr = db.dashboardDao().observeHeartRate(1L, oldDate.toString()).first()
            assertEquals(1, oldDateHr.size)
            assertEquals(SyncState.PENDING_PUSH, oldDateHr.single().syncState)
            assertEquals(1, db.dashboardDao().observeHeartRate(1L, keptDate.toString()).first().size)

            // Synced sleep segments cascaded away; pending sleep + segment survived
            assertTrue(db.telemetrySyncDao().getSegmentsForSession(oldSleepKey).isEmpty())
            assertEquals(1, db.telemetrySyncDao().getSegmentsForSession(pendingSleepKey).size)

            // Energy score before cutoff pruned; on cutoff preserved
            assertTrue(db.dashboardDao().observeEnergyScores(1L, oldDate.toString()).first().isEmpty())
            assertEquals(1, db.dashboardDao().observeEnergyScores(1L, keptDate.toString()).first().size)
        }
    }

    private suspend fun seedTelemetryWindow(
        mac: String,
        oldDate: LocalDate,
        keptDate: LocalDate
    ): Pair<String, String> {
        val oldTs = oldDate.atStartOfDay(ZoneOffset.UTC).toEpochSecond()
        val keptTs = keptDate.atStartOfDay(ZoneOffset.UTC).toEpochSecond()
        seedBucketedTelemetry(mac, oldDate.toString(), keptDate.toString(), oldTs, keptTs)
        return seedSleepAndPointTelemetry(mac, oldDate.toString(), keptDate.toString(), oldTs, keptTs)
    }

    private suspend fun seedBucketedTelemetry(
        mac: String,
        oldDate: String,
        keptDate: String,
        oldTs: Long,
        keptTs: Long
    ) {
        db.telemetryDao().upsertHeartRate(
            listOf(
                HeartRate5mEntity(1L, mac, oldDate, 0, oldTs, 0, 62, SyncState.SYNCED),
                HeartRate5mEntity(1L, mac, oldDate, 1, oldTs + 300, 0, 65, SyncState.PENDING_PUSH),
                HeartRate5mEntity(1L, mac, keptDate, 0, keptTs, 0, 68, SyncState.SYNCED)
            )
        )
        db.telemetryDao().upsertActivity15m(
            listOf(
                Activity15mEntity(1L, mac, oldDate, 0, oldTs, 0, 100, 5, 80, SyncState.SYNCED),
                Activity15mEntity(1L, mac, oldDate, 1, oldTs + 900, 0, 200, 10, 160, SyncState.PENDING_PUSH)
            )
        )
        db.telemetryDao().upsertSpo2Hourly(
            listOf(
                Spo2HourlyEntity(1L, mac, oldDate, 0, oldTs, 0, 96, 98, SyncState.SYNCED),
                Spo2HourlyEntity(1L, mac, oldDate, 1, oldTs + 3600, 0, 95, 97, SyncState.PENDING_PUSH)
            )
        )
        db.telemetryDao().upsertStress30m(
            listOf(
                Stress30mEntity(1L, mac, oldDate, 0, oldTs, 0, 25, SyncState.SYNCED),
                Stress30mEntity(1L, mac, oldDate, 1, oldTs + 1800, 0, 30, SyncState.PENDING_PUSH)
            )
        )
        db.telemetryDao().upsertHrv30m(
            listOf(
                Hrv30mEntity(1L, mac, oldDate, 0, oldTs, 0, 52, SyncState.SYNCED),
                Hrv30mEntity(1L, mac, oldDate, 1, oldTs + 1800, 0, 55, SyncState.PENDING_PUSH)
            )
        )
    }

    private suspend fun seedSleepAndPointTelemetry(
        mac: String,
        oldDate: String,
        keptDate: String,
        oldTs: Long,
        keptTs: Long
    ): Pair<String, String> {
        val oldSleepKey = SleepSessionEntity.buildSessionKey(1L, mac, false, oldTs)
        val pendingSleepKey = SleepSessionEntity.buildSessionKey(1L, mac, true, oldTs + 100)
        db.telemetryDao().upsertSleepSessionWithSegments(
            SleepSessionEntity(
                oldSleepKey, 1L, mac, oldDate, false, oldTs, oldTs + 25_000,
                0, 400, 100, 200, 80, 20, syncState = SyncState.SYNCED
            ),
            listOf(SleepSegmentEntity(oldSleepKey, 0, "deep", 1, oldTs, 100))
        )
        db.telemetryDao().upsertSleepSessionWithSegments(
            SleepSessionEntity(
                pendingSleepKey, 1L, mac, oldDate, true, oldTs + 100, oldTs + 1_900,
                0, 30, 0, 30, 0, 0, syncState = SyncState.PENDING_PUSH
            ),
            listOf(SleepSegmentEntity(pendingSleepKey, 0, "light", 2, oldTs + 100, 30))
        )
        db.telemetryDao().upsertPointMeasurements(
            listOf(
                PointMeasurementEntity(1L, mac, "hr", oldTs, "live_ble", oldDate, 0, 72.0, SyncState.SYNCED),
                PointMeasurementEntity(1L, mac, "hr", oldTs + 60, "live_ble", oldDate, 0, 75.0, SyncState.PENDING_PUSH)
            )
        )
        db.telemetryDao().upsertBatteryReadings(
            listOf(
                BatteryReadingEntity(mac, oldTs, 85, false, "ble", SyncState.SYNCED),
                BatteryReadingEntity(mac, oldTs + 60, 84, false, "ble", SyncState.PENDING_PUSH)
            )
        )
        db.dashboardDao().upsertEnergyScores(
            listOf(
                EnergyScore5mEntity(1L, oldDate, 0, 80, 0.5, "sleep", oldTs),
                EnergyScore5mEntity(1L, keptDate, 0, 82, 0.4, "sleep", keptTs)
            )
        )
        return oldSleepKey to pendingSleepKey
    }

    @Test
    fun getLocalDatabaseSizeBytes_sumsMainWalAndShmFiles() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dbFile = File(tempFolder.root, "watch_companion.db").apply { writeBytes(ByteArray(1_024)) }
        File("${dbFile.path}-wal").writeBytes(ByteArray(512))
        File("${dbFile.path}-shm").writeBytes(ByteArray(256))

        val pruner = RetentionPruner(
            retentionDao = db.retentionDao(),
            clock = FakeClock(1_796_400_000L),
            dispatchers = TestCoroutineDispatchers(dispatcher),
            databaseFileProvider = { dbFile }
        )

        assertEquals(1_792L, pruner.getLocalDatabaseSizeBytes())
    }
}
