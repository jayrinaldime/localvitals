package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.data.local.entity.WorkoutScheduleEntity
import java.time.LocalDate

data class ResolvedScheduleSlot(val schedule: WorkoutScheduleEntity, val plan: WorkoutPlanEntity?)

data class ResolvedDaySchedule(
    val date: LocalDate,
    val isDateOverride: Boolean,
    val isRestDay: Boolean,
    val slots: List<ResolvedScheduleSlot>
) {
    val primaryPlan: WorkoutPlanEntity?
        get() = slots.firstOrNull { it.plan != null }?.plan
}

/**
 * Pure-Kotlin resolver for weekly split schedules + calendar date overrides.
 * `dayOfWeek` follows the backend 0..6 convention (Monday = 0, Sunday = 6).
 */
object WorkoutScheduleResolver {
    const val TYPE_WEEKLY = "weekly"
    const val TYPE_DATE_OVERRIDE = "date_override"

    fun toBackendDayOfWeek(date: LocalDate): Int = date.dayOfWeek.value - 1

    fun resolveForDate(
        date: LocalDate,
        schedules: List<WorkoutScheduleEntity>,
        plansByUuid: Map<String, WorkoutPlanEntity>
    ): ResolvedDaySchedule {
        val active = schedules.filter { it.deletedUtc == null && it.isActive }
        val dateStr = date.toString()

        val overrides = active
            .filter { it.scheduleType == TYPE_DATE_OVERRIDE && it.localDate == dateStr }
            .sortedBy { it.slotOrder }

        if (overrides.isNotEmpty()) {
            return buildResolved(
                date = date,
                isDateOverride = true,
                rows = overrides,
                plansByUuid = plansByUuid
            )
        }

        val dow = toBackendDayOfWeek(date)
        val weekly = active
            .filter { it.scheduleType == TYPE_WEEKLY && it.dayOfWeek == dow }
            .sortedBy { it.slotOrder }

        return buildResolved(
            date = date,
            isDateOverride = false,
            rows = weekly,
            plansByUuid = plansByUuid
        )
    }

    private fun buildResolved(
        date: LocalDate,
        isDateOverride: Boolean,
        rows: List<WorkoutScheduleEntity>,
        plansByUuid: Map<String, WorkoutPlanEntity>
    ): ResolvedDaySchedule {
        if (rows.isEmpty()) {
            return ResolvedDaySchedule(
                date = date,
                isDateOverride = isDateOverride,
                isRestDay = true,
                slots = emptyList()
            )
        }
        val mapped = rows.mapNotNull { row ->
            val planUuid = row.planClientUuid ?: return@mapNotNull null
            val plan = plansByUuid[planUuid]?.takeIf { it.deletedUtc == null }
            ResolvedScheduleSlot(schedule = row, plan = plan)
        }.filter { it.plan != null }

        return ResolvedDaySchedule(
            date = date,
            isDateOverride = isDateOverride,
            isRestDay = mapped.isEmpty(),
            slots = mapped
        )
    }
}
