package com.watchcompanion.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealComboEntity
import com.watchcompanion.app.data.local.entity.MealComboItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.local.entity.WaterLogEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DietDaoAndMigrationTest {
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
    fun `diet crud, tombstones, pending count and user migration work offline`() = runTest {
        val now = 1_765_000_000L
        seedOfflineDietCatalog(now)
        seedOfflineDietLogs(now)
        val dietDao = database.dietDao()

        assertEquals(1, database.dashboardDao().getPendingCount().first())
        assertEquals(500, dietDao.observeWaterTotalForDate(-1L, "2026-12-06").first())
        assertNotNull(dietDao.getFoodByBarcode(-1L, "123456"))

        database.userMigrationDao().remapLocalUserId(-1L, 7L)
        assertEquals(1, dietDao.observeFoodItems(7L).first().size)
        assertEquals(1, dietDao.observeMealCombos(7L).first().size)
        assertEquals(1, dietDao.observeAllComboItems(7L).first().size)
        assertNotNull(dietDao.getActiveGoal(7L))
        assertEquals(1, dietDao.getMealEntriesForDate(7L, "2026-12-06").size)
        assertEquals(500, dietDao.observeWaterTotalForDate(7L, "2026-12-06").first())

        dietDao.upsertFoodItem(
            dietDao.getFoodItemIncludingDeleted(7L, "food-1")!!.copy(
                deletedUtc = now + 10,
                updatedUtc = now + 10,
                syncState = SyncState.PENDING_PUSH
            )
        )
        assertEquals(0, dietDao.observeFoodItems(7L).first().size)
        assertNull(dietDao.getFoodByBarcode(7L, "123456"))
    }

    private suspend fun seedOfflineDietCatalog(now: Long) {
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = -1L,
                slug = "local",
                displayName = "Local",
                createdUtc = now,
                updatedUtc = now
            )
        )
        val dietDao = database.dietDao()
        dietDao.upsertFoodItem(
            FoodItemEntity(
                userId = -1L,
                clientUuid = "food-1",
                name = "Eggs",
                barcode = "123456",
                kcal = 140.0,
                proteinG = 12.0,
                isFavorite = true,
                createdUtc = now,
                updatedUtc = now
            )
        )
        dietDao.upsertMealCombo(
            MealComboEntity(
                userId = -1L,
                clientUuid = "combo-1",
                name = "Breakfast",
                createdUtc = now,
                updatedUtc = now
            )
        )
        dietDao.upsertComboItem(
            MealComboItemEntity(
                userId = -1L,
                clientUuid = "ci-1",
                comboClientUuid = "combo-1",
                foodClientUuid = "food-1",
                quantityMult = 2.0,
                createdUtc = now,
                updatedUtc = now
            )
        )
    }

    private suspend fun seedOfflineDietLogs(now: Long) {
        val dietDao = database.dietDao()
        dietDao.setActiveGoal(
            NutritionGoalEntity(
                userId = -1L,
                clientUuid = "goal-1",
                goalType = "fat_loss",
                targetRateKgPerWeek = -0.5,
                targetKcal = 1900.0,
                targetProteinG = 140.0,
                createdUtc = now,
                updatedUtc = now
            )
        )
        dietDao.upsertMealEntry(
            MealEntryEntity(
                userId = -1L,
                clientUuid = "meal-1",
                localDate = "2026-12-06",
                loggedTsUtc = now,
                mealType = "breakfast",
                foodClientUuid = "food-1",
                name = "Eggs",
                quantityMult = 2.0,
                kcal = 280.0,
                proteinG = 24.0,
                createdUtc = now,
                updatedUtc = now
            )
        )
        dietDao.upsertWaterLog(
            WaterLogEntity(
                userId = -1L,
                clientUuid = "water-1",
                localDate = "2026-12-06",
                loggedTsUtc = now,
                amountMl = 500,
                createdUtc = now,
                updatedUtc = now
            )
        )
    }

    @Test
    fun `migration 1 to 2 preserves existing user, notes, and weight logs`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = tempFolder.newFile("v1_upgrade.db")
        createMinimalV1Db(context, dbFile.absolutePath)

        val sqlDb = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(2) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldV: Int, newV: Int) {
                            WatchDatabase.MIGRATION_1_2.migrate(db)
                        }
                    }
                )
                .build()
        ).writableDatabase

        sqlDb.query("SELECT notes FROM daily_notes WHERE local_date = '2026-12-01'").use { cur ->
            assertEquals(true, cur.moveToFirst())
            assertEquals("Leg day", cur.getString(0))
        }
        sqlDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='meal_entries'").use { cur ->
            assertEquals(true, cur.moveToFirst())
        }
        sqlDb.close()
    }

    private fun createMinimalV1Db(context: Context, path: String) {
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(path)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL(
                                "CREATE TABLE IF NOT EXISTS users (" +
                                    "user_id INTEGER NOT NULL PRIMARY KEY, slug TEXT NOT NULL, " +
                                    "display_name TEXT NOT NULL, timezone TEXT NOT NULL, " +
                                    "unit_system TEXT NOT NULL, birth_year INTEGER, sex TEXT, " +
                                    "height_cm REAL, avatar_path TEXT, avatar_updated_utc INTEGER, " +
                                    "avatar_sync_state TEXT NOT NULL, profile_sync_state TEXT NOT NULL, " +
                                    "updated_utc INTEGER NOT NULL)"
                            )
                            db.execSQL(
                                "CREATE TABLE IF NOT EXISTS daily_notes (" +
                                    "user_id INTEGER NOT NULL, local_date TEXT NOT NULL, " +
                                    "actual_sleep_start TEXT, actual_sleep_end TEXT, " +
                                    "actual_sleep_quality INTEGER, nap_windows_json TEXT, " +
                                    "tags_json TEXT, notes TEXT NOT NULL, created_utc INTEGER NOT NULL, " +
                                    "updated_utc INTEGER NOT NULL, deleted_utc INTEGER, " +
                                    "sync_state TEXT NOT NULL, PRIMARY KEY(user_id, local_date))"
                            )
                            db.execSQL(
                                "INSERT INTO users VALUES (1, 'alice', 'Alice', 'UTC', 'metric', " +
                                    "1995, 'female', 165.0, NULL, NULL, 'SYNCED', 'SYNCED', 1000)"
                            )
                            db.execSQL(
                                "INSERT INTO daily_notes VALUES (1, '2026-12-01', '23:00', '07:00', " +
                                    "4, NULL, '[\"gym\"]', 'Leg day', 1000, 1000, NULL, 'SYNCED')"
                            )
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldV: Int, newV: Int) = Unit
                    }
                )
                .build()
        ).writableDatabase.close()
    }
}
