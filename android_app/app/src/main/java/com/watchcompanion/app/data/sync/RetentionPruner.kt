package com.watchcompanion.app.data.sync

import android.content.Context
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.dao.RetentionDao
import com.watchcompanion.app.data.prefs.AppPreferences
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.withContext

/**
 * Enforces the user's configurable offline history retention window (`30..1095` days) by pruning
 * old `SYNCED` intraday telemetry rows while strictly protecting all `PENDING_PUSH` rows.
 */
class RetentionPruner(
    private val retentionDao: RetentionDao,
    private val clock: Clock,
    private val dispatchers: CoroutineDispatchers,
    private val databaseFileProvider: () -> File?,
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }
) {
    constructor(
        context: Context,
        retentionDao: RetentionDao,
        clock: Clock,
        dispatchers: CoroutineDispatchers,
        zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }
    ) : this(
        retentionDao = retentionDao,
        clock = clock,
        dispatchers = dispatchers,
        databaseFileProvider = {
            context.applicationContext.getDatabasePath(WatchDatabase.DATABASE_NAME)
        },
        zoneIdProvider = zoneIdProvider
    )

    fun computeCutoffDate(retentionDays: Int): LocalDate {
        require(retentionDays in AppPreferences.ALLOWED_RETENTION_DAYS) {
            "Unsupported retentionDays=$retentionDays; allowed=${AppPreferences.ALLOWED_RETENTION_DAYS}"
        }
        val zoneId = zoneIdProvider()
        val today = Instant.ofEpochSecond(clock.nowEpochSeconds()).atZone(zoneId).toLocalDate()
        return today.minusDays(retentionDays.toLong())
    }

    suspend fun prune(retentionDays: Int): Int = withContext(dispatchers.io) {
        val zoneId = zoneIdProvider()
        val cutoffDate = computeCutoffDate(retentionDays)
        val cutoffEpochSeconds = cutoffDate.atStartOfDay(zoneId).toEpochSecond()
        retentionDao.pruneSyncedTelemetryBefore(
            cutoffDate = cutoffDate.toString(),
            cutoffEpochSeconds = cutoffEpochSeconds
        )
    }

    suspend fun getLocalDatabaseSizeBytes(): Long = withContext(dispatchers.io) {
        val dbFile = databaseFileProvider() ?: return@withContext 0L
        val walFile = File("${dbFile.path}-wal")
        val shmFile = File("${dbFile.path}-shm")
        listOf(dbFile, walFile, shmFile)
            .filter { it.exists() && it.isFile }
            .sumOf { it.length() }
    }
}
