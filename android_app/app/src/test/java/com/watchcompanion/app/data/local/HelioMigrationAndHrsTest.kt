package com.watchcompanion.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.protocol.zepp.GdspCodecs
import com.watchcompanion.app.ble.protocol.zepp.ZeppConstants
import com.watchcompanion.app.data.local.entity.DailyReadinessMetricEntity
import com.watchcompanion.app.data.local.entity.DeviceAlarmEntity
import com.watchcompanion.app.data.local.entity.HeartRate1mEntity
import com.watchcompanion.app.data.local.entity.SkinTemperature1mEntity
import com.watchcompanion.app.data.local.entity.SleepRespiratoryRateEntity
import com.watchcompanion.app.data.local.entity.SyncState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HelioMigrationAndHrsTest {
    @Test
    @Suppress("LongMethod")
    fun `migration 7 to 8 creates helio tables and device columns`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test-helio-mig-${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(7) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `devices` (
                                    `device_mac` TEXT NOT NULL PRIMARY KEY,
                                    `name` TEXT,
                                    `os_ble_address` TEXT,
                                    `firmware_rev` TEXT,
                                    `hardware_rev` TEXT,
                                    `cap_primary_hex` TEXT,
                                    `cap_extended_hex` TEXT,
                                    `capabilities_json` TEXT,
                                    `is_archived` INTEGER NOT NULL,
                                    `first_seen_utc` INTEGER NOT NULL,
                                    `last_seen_utc` INTEGER NOT NULL,
                                    `last_server_watch_sync_utc` INTEGER
                                )
                                """.trimIndent()
                            )
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    }
                )
                .build()
        )
        helper.writableDatabase.use { rawDb ->
            WatchDatabase.MIGRATION_7_8.migrate(rawDb)
            val cols = mutableSetOf<String>()
            rawDb.query("PRAGMA table_info(`devices`)").use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    cols.add(cursor.getString(nameIdx))
                }
            }
            assertEquals(true, "driver_id" in cols)
            assertEquals(true, "config_schema_json" in cols)
            assertEquals(true, "sync_interval_minutes" in cols)
        }

        val db = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.helioTelemetryDao()
            dao.upsertHeartRate1m(
                listOf(
                    HeartRate1mEntity(
                        1L,
                        "AA:BB:CC:DD:EE:FF",
                        "2026-12-28",
                        10,
                        1766880600L,
                        0,
                        62,
                        60,
                        65,
                        60,
                        SyncState.SYNCED
                    )
                )
            )
            dao.upsertSkinTemperature1m(
                listOf(
                    SkinTemperature1mEntity(
                        1L,
                        "AA:BB:CC:DD:EE:FF",
                        "2026-12-28",
                        10,
                        1766880600L,
                        0,
                        32.4,
                        0,
                        SyncState.SYNCED
                    )
                )
            )
            dao.upsertSleepRespiratoryRate(
                listOf(
                    SleepRespiratoryRateEntity(
                        1L,
                        "AA:BB:CC:DD:EE:FF",
                        1766880600L,
                        "2026-12-28",
                        0,
                        14.5,
                        false,
                        80,
                        SyncState.SYNCED
                    )
                )
            )
            dao.upsertDailyReadiness(
                listOf(
                    DailyReadinessMetricEntity(
                        1L,
                        "AA:BB:CC:DD:EE:FF",
                        "2026-12-28",
                        restingHrBpm = 52,
                        paiScore = 45.2,
                        biochargeScore = 78,
                        updatedUtc = 1766880600L
                    )
                )
            )
            dao.upsertDeviceAlarms(
                listOf(
                    DeviceAlarmEntity(
                        "AA:BB:CC:DD:EE:FF",
                        0,
                        7,
                        30,
                        0x7F,
                        true,
                        false,
                        "Wake",
                        updatedUtc = 1766880600L
                    )
                )
            )

            assertEquals(62, dao.observeHeartRate1m(1L, "2026-12-28").first().single().avgBpm)
            assertEquals(32.4, dao.observeSkinTemp1m(1L, "2026-12-28").first().single().tempC, 0.001)
            assertEquals(14.5, dao.observeRespRate(1L, "2026-12-28").first().single().breathsPerMin, 0.001)
            assertEquals(78, dao.observeDailyReadiness(1L, "2026-12-28").first().single().biochargeScore)
            assertEquals("Wake", dao.observeDeviceAlarms("AA:BB:CC:DD:EE:FF").first().single().title)
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `ble hrs 0x2a37 supports 8bit 16bit and rr intervals`() {
        val sample8 = GdspCodecs.decodeBleHeartRate0x2A37(byteArrayOf(0x00, 142.toByte()))
        assertNotNull(sample8)
        assertEquals(142, sample8!!.bpm)

        val sample16WithRr = GdspCodecs.decodeBleHeartRate0x2A37(byteArrayOf(0x11, 155.toByte(), 0x00, 0x00, 0x02))
        assertNotNull(sample16WithRr)
        assertEquals(155, sample16WithRr!!.bpm)
        assertEquals(listOf(500), sample16WithRr.rrIntervalsMs)
        assertEquals(ZeppConstants.DRIVER_ID_ZEPP_HELIO_STRAP, "zepp_helio_strap")
    }
}
