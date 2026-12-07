package com.watchcompanion.app.data.workout

import android.content.Context
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.WorkoutDao
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BeginnerExerciseSeedItem(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("name")
    val name: String,
    @SerialName("muscle_group")
    val muscleGroup: String,
    @SerialName("target_muscle")
    val targetMuscle: String? = null,
    @SerialName("equipment_type")
    val equipmentType: String = "machine",
    @SerialName("weight_basis")
    val weightBasis: String = "total",
    @SerialName("machine_notes")
    val machineNotes: String = "",
    @SerialName("form_cues")
    val formCues: String = ""
)

class BeginnerExerciseSeeder(
    private val workoutDao: WorkoutDao,
    private val clock: Clock,
    private val jsonLoader: () -> String
) {
    constructor(
        context: Context,
        workoutDao: WorkoutDao,
        clock: Clock
    ) : this(
        workoutDao = workoutDao,
        clock = clock,
        jsonLoader = {
            context.assets.open(ASSET_FILENAME).bufferedReader().use { it.readText() }
        }
    )

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Idempotently seeds the bundled beginner commercial gym catalog for [userId]
     * if [onlyWhenEmpty] is false, or only when the user currently has zero non-deleted exercises.
     * Returns the number of newly inserted exercises.
     */
    suspend fun seedForUser(userId: Long, onlyWhenEmpty: Boolean = false): Int {
        if (userId <= 0L && userId != -1L) return 0
        val existing = workoutDao.getExercises(userId)
        if (onlyWhenEmpty && existing.isNotEmpty()) return 0

        val existingNames = existing.map { it.name.trim().lowercase() }.toSet()
        val existingUuids = existing.map { it.clientUuid }.toSet()

        val catalog = runCatching {
            json.decodeFromString<List<BeginnerExerciseSeedItem>>(jsonLoader())
        }.getOrElse { emptyList() }

        val now = clock.nowEpochSeconds()
        val toInsert = catalog.mapNotNull { item ->
            val nameKey = item.name.trim().lowercase()
            if (nameKey in existingNames || item.clientUuid in existingUuids) {
                null
            } else {
                WorkoutExerciseEntity(
                    userId = userId,
                    clientUuid = item.clientUuid,
                    name = item.name,
                    muscleGroup = item.muscleGroup,
                    targetMuscle = item.targetMuscle,
                    equipmentType = item.equipmentType,
                    weightBasis = item.weightBasis,
                    machineNotes = item.machineNotes,
                    formCues = item.formCues,
                    demoVideoUrl = null,
                    isArchived = false,
                    createdUtc = now,
                    updatedUtc = now,
                    deletedUtc = null,
                    syncState = SyncState.PENDING_PUSH
                )
            }
        }

        if (toInsert.isNotEmpty()) {
            workoutDao.upsertExercises(toInsert)
        }
        return toInsert.size
    }

    companion object {
        const val ASSET_FILENAME = "beginner_exercises.json"
    }
}
