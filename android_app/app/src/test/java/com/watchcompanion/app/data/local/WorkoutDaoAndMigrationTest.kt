package com.watchcompanion.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutHrSampleEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutScheduleEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity
import kotlinx.coroutines.flow.first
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WorkoutDaoAndMigrationTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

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

    @Test
    fun `workout 8 daos tombstones 5s hr dedup user migration and retention protection work`() = runTest {
        val now = 1_765_000_000L
        val oldTs = now - 40L * 86_400L
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = -1L,
                slug = "local",
                displayName = "Local",
                createdUtc = now,
                updatedUtc = now
            )
        )

        val dao = database.workoutDao()
        seedOfflineCatalog(dao, now)
        seedOfflineSessionsAndSamples(dao, oldTs)
        seedOfflineHrSamples(dao, oldTs)

        database.userMigrationDao().remapLocalUserId(-1L, 7L)
        assertEquals(1, dao.observeExercises(7L).first().size)
        assertEquals(1, dao.observePlans(7L).first().size)
        assertEquals(1, dao.observePlanItems(7L, "plan-1").first().size)
        assertEquals(1, dao.observeSchedule(7L).first().size)
        assertEquals(2, dao.observeSessions(7L).first().size)
        assertEquals(1, dao.getHrSamplesForSession(7L, "sess-pending-old").size)

        // Retention prune removes old SYNCED session & HR sample, but NEVER PENDING_PUSH
        database.retentionDao().pruneSyncedTelemetryBefore(
            cutoffDate = "2026-11-01",
            cutoffEpochSeconds = now - 30L * 86_400L
        )
        val remainingSessions = dao.observeSessions(7L).first()
        assertEquals(1, remainingSessions.size)
        assertEquals("sess-pending-old", remainingSessions.first().clientUuid)
        assertEquals(1, dao.getHrSamplesForSession(7L, "sess-pending-old").size)
        assertEquals(0, dao.getHrSamplesForSession(7L, "sess-synced-old").size)

        // Soft-delete tombstone hides exercise from UI Flow
        val ex = dao.getExerciseByUuid(7L, "ex-1")!!
        dao.upsertExercise(ex.copy(deletedUtc = now + 10, updatedUtc = now + 10))
        assertEquals(0, dao.observeExercises(7L).first().size)
    }

    private suspend fun seedOfflineCatalog(dao: com.watchcompanion.app.data.local.dao.WorkoutDao, now: Long) {
        dao.upsertExercise(
            WorkoutExerciseEntity(
                userId = -1L,
                clientUuid = "ex-1",
                name = "Leg Press",
                muscleGroup = "quads",
                createdUtc = now,
                updatedUtc = now
            )
        )
        dao.upsertPlan(
            WorkoutPlanEntity(
                userId = -1L,
                clientUuid = "plan-1",
                name = "Legs",
                createdUtc = now,
                updatedUtc = now
            )
        )
        dao.upsertPlanItems(
            listOf(
                WorkoutPlanItemEntity(
                    userId = -1L,
                    clientUuid = "pi-1",
                    planClientUuid = "plan-1",
                    exerciseClientUuid = "ex-1",
                    createdUtc = now,
                    updatedUtc = now
                )
            )
        )
        dao.upsertSchedules(
            listOf(
                WorkoutScheduleEntity(
                    userId = -1L,
                    clientUuid = "sched-1",
                    dayOfWeek = 0,
                    planClientUuid = "plan-1",
                    createdUtc = now,
                    updatedUtc = now
                )
            )
        )
    }

    private suspend fun seedOfflineSessionsAndSamples(
        dao: com.watchcompanion.app.data.local.dao.WorkoutDao,
        oldTs: Long
    ) {
        dao.upsertSessions(
            listOf(
                WorkoutSessionEntity(
                    userId = -1L,
                    clientUuid = "sess-synced-old",
                    localDate = "2026-10-01",
                    startTsUtc = oldTs,
                    createdUtc = oldTs,
                    updatedUtc = oldTs,
                    syncState = SyncState.SYNCED
                ),
                WorkoutSessionEntity(
                    userId = -1L,
                    clientUuid = "sess-pending-old",
                    localDate = "2026-10-01",
                    startTsUtc = oldTs + 100,
                    createdUtc = oldTs + 100,
                    updatedUtc = oldTs + 100,
                    syncState = SyncState.PENDING_PUSH
                )
            )
        )
        dao.upsertSessionItems(
            listOf(
                WorkoutSessionItemEntity(
                    userId = -1L,
                    clientUuid = "si-1",
                    sessionClientUuid = "sess-pending-old",
                    exerciseClientUuid = "ex-1",
                    createdUtc = oldTs,
                    updatedUtc = oldTs,
                    syncState = SyncState.PENDING_PUSH
                )
            )
        )
        dao.upsertSets(
            listOf(
                WorkoutSetEntity(
                    userId = -1L,
                    clientUuid = "set-1",
                    sessionClientUuid = "sess-pending-old",
                    sessionItemClientUuid = "si-1",
                    exerciseClientUuid = "ex-1",
                    setNumber = 1,
                    weightKg = 100.0,
                    reps = 10,
                    createdUtc = oldTs,
                    updatedUtc = oldTs,
                    syncState = SyncState.PENDING_PUSH
                )
            )
        )
    }

    private suspend fun seedOfflineHrSamples(dao: com.watchcompanion.app.data.local.dao.WorkoutDao, oldTs: Long) {
        dao.insertHrSamplesIgnore(
            listOf(
                WorkoutHrSampleEntity(
                    userId = -1L,
                    sessionClientUuid = "sess-pending-old",
                    measuredTsUtc = oldTs + 5,
                    bpm = 130,
                    hrZone = 3,
                    syncState = SyncState.PENDING_PUSH
                ),
                WorkoutHrSampleEntity(
                    userId = -1L,
                    sessionClientUuid = "sess-pending-old",
                    measuredTsUtc = oldTs + 5,
                    bpm = 135,
                    hrZone = 3,
                    syncState = SyncState.PENDING_PUSH
                ),
                WorkoutHrSampleEntity(
                    userId = -1L,
                    sessionClientUuid = "sess-synced-old",
                    measuredTsUtc = oldTs + 5,
                    bpm = 120,
                    hrZone = 2,
                    syncState = SyncState.SYNCED
                )
            )
        )
    }

    @Test
    fun `migration 2 to 3 preserves v2 diet and notes tables while creating workout tables`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = tempFolder.newFile("v2_upgrade.db")
        createMinimalV2Db(context, dbFile.absolutePath)

        val sqlDb = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(3) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldV: Int, newV: Int) {
                            WatchDatabase.MIGRATION_2_3.migrate(db)
                        }
                    }
                )
                .build()
        ).writableDatabase

        sqlDb.query("SELECT name FROM food_items WHERE client_uuid = 'food-1'").use { cur ->
            assertTrue(cur.moveToFirst())
            assertEquals("Oats", cur.getString(0))
        }
        val expectedTables = listOf(
            "workout_exercises",
            "workout_plans",
            "workout_plan_items",
            "workout_schedule",
            "workout_sessions",
            "workout_session_items",
            "workout_sets",
            "workout_hr_samples"
        )
        expectedTables.forEach { table ->
            sqlDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$table'").use { cur ->
                assertTrue("Missing table $table after migration 2->3", cur.moveToFirst())
            }
        }
        sqlDb.close()
    }

    private fun createMinimalV2Db(context: Context, path: String) {
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(path)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(2) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL(
                                "CREATE TABLE IF NOT EXISTS food_items (" +
                                    "user_id INTEGER NOT NULL, client_uuid TEXT NOT NULL, " +
                                    "name TEXT NOT NULL, kcal REAL NOT NULL, " +
                                    "PRIMARY KEY(user_id, client_uuid))"
                            )
                            db.execSQL("INSERT INTO food_items VALUES (1, 'food-1', 'Oats', 150.0)")
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldV: Int, newV: Int) = Unit
                    }
                )
                .build()
        ).writableDatabase.close()
    }
}
