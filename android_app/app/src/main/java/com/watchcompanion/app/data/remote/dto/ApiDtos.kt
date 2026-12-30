package com.watchcompanion.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class VersionResponseDto(
    @SerialName("sync_version")
    val syncVersion: String,
    @SerialName("server_utc")
    val serverUtc: Long
)

@Serializable
data class UserProfileDto(
    @SerialName("user_id")
    val userId: Long,
    @SerialName("slug")
    val slug: String,
    @SerialName("display_name")
    val displayName: String,
    @SerialName("timezone")
    val timezone: String = "UTC",
    @SerialName("unit_system")
    val unitSystem: String = "metric",
    @SerialName("weight_unit")
    val weightUnit: String? = null,
    @SerialName("height_unit")
    val heightUnit: String? = null,
    @SerialName("tape_unit")
    val tapeUnit: String? = null,
    @SerialName("merge_strategy")
    val mergeStrategy: String = "max",
    @SerialName("birth_year")
    val birthYear: Int? = null,
    @SerialName("birth_date")
    val birthDate: String? = null,
    @SerialName("sex")
    val sex: String? = null,
    @SerialName("height_cm")
    val heightCm: Double? = null,
    @SerialName("avatar_url")
    val avatarUrl: String? = null,
    @SerialName("avatar_updated_utc")
    val avatarUpdatedUtc: Long? = null,
    @SerialName("is_default")
    val isDefault: Boolean = false,
    @SerialName("device_count")
    val deviceCount: Int = 0,
    @SerialName("primary_watch_name")
    val primaryWatchName: String? = null,
    @SerialName("last_sync_utc")
    val lastSyncUtc: Long? = null,
    @SerialName("created_utc")
    val createdUtc: Long = 0L,
    @SerialName("updated_utc")
    val updatedUtc: Long = 0L
)

@Serializable
data class UserCreateRequestDto(
    @SerialName("display_name")
    val displayName: String,
    @SerialName("slug")
    val slug: String? = null,
    @SerialName("timezone")
    val timezone: String = "UTC",
    @SerialName("unit_system")
    val unitSystem: String = "metric",
    @SerialName("weight_unit")
    val weightUnit: String? = null,
    @SerialName("height_unit")
    val heightUnit: String? = null,
    @SerialName("tape_unit")
    val tapeUnit: String? = null,
    @SerialName("merge_strategy")
    val mergeStrategy: String = "max",
    @SerialName("birth_year")
    val birthYear: Int? = null,
    @SerialName("birth_date")
    val birthDate: String? = null,
    @SerialName("sex")
    val sex: String? = null,
    @SerialName("height_cm")
    val heightCm: Double? = null,
    @SerialName("is_default")
    val isDefault: Boolean = false
)

@Serializable
data class UserUpdateRequestDto(
    @SerialName("display_name")
    val displayName: String? = null,
    @SerialName("slug")
    val slug: String? = null,
    @SerialName("timezone")
    val timezone: String? = null,
    @SerialName("unit_system")
    val unitSystem: String? = null,
    @SerialName("merge_strategy")
    val mergeStrategy: String? = null,
    @SerialName("birth_year")
    val birthYear: Int? = null,
    @SerialName("birth_date")
    val birthDate: String? = null,
    @SerialName("sex")
    val sex: String? = null,
    @SerialName("height_cm")
    val heightCm: Double? = null,
    @SerialName("is_default")
    val isDefault: Boolean? = null
)

@Serializable
data class DeviceAuthKeyResponseDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("has_auth_key")
    val hasAuthKey: Boolean,
    @SerialName("auth_key")
    val authKey: String? = null
)

@Serializable
data class DeviceAuthKeyUpdateRequestDto(
    @SerialName("auth_key")
    val authKey: String,
    @SerialName("verify_ble")
    val verifyBle: Boolean = false
)

@Serializable
data class DeviceAuthKeyUpdateResponseDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("has_auth_key")
    val hasAuthKey: Boolean,
    val verified: Boolean = false
)

@Serializable
data class AssignDeviceRequestDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("device_name")
    val deviceName: String? = null,
    @SerialName("os_address")
    val osAddress: String? = null,
    @SerialName("label")
    val label: String? = null,
    @SerialName("priority")
    val priority: Int = 100,
    @SerialName("preferred_roles")
    val preferredRoles: List<String> = emptyList(),
    @SerialName("reset_before_assign")
    val resetBeforeAssign: Boolean = false
)

@Serializable
data class AssignedDeviceSummaryDto(
    @SerialName("assignment_id")
    val assignmentId: Long,
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("user_id")
    val userId: Long,
    @SerialName("name")
    val name: String? = null,
    @SerialName("label")
    val label: String? = null,
    @SerialName("priority")
    val priority: Int = 100,
    @SerialName("preferred_roles")
    val preferredRoles: List<String> = emptyList(),
    @SerialName("is_active")
    val isActive: Boolean = true,
    @SerialName("assigned_at_utc")
    val assignedAtUtc: Long = 0L,
    @SerialName("firmware_rev")
    val firmwareRev: String? = null,
    @SerialName("hardware_rev")
    val hardwareRev: String? = null,
    @SerialName("last_seen_utc")
    val lastSeenUtc: Long? = null,
    @SerialName("last_sync_utc")
    val lastSyncUtc: Long? = null,
    @SerialName("last_sync_status")
    val lastSyncStatus: String? = null
)

@Serializable
data class EstimateTextRequestDto(
    @SerialName("text")
    val text: String
)

@Serializable
data class EstimatePhotoRequestDto(
    @SerialName("image_base64")
    val imageBase64: String,
    @SerialName("hint")
    val hint: String = ""
)

@Serializable
data class FoodItemResponseDto(
    @SerialName("client_uuid")
    val clientUuid: String? = null,
    @SerialName("name")
    val name: String,
    @SerialName("brand")
    val brand: String = "",
    @SerialName("barcode")
    val barcode: String? = null,
    @SerialName("serving_size_label")
    val servingSizeLabel: String = "1 serving",
    @SerialName("serving_grams")
    val servingGrams: Double? = null,
    @SerialName("kcal")
    val kcal: Double,
    @SerialName("protein_g")
    val proteinG: Double? = null,
    @SerialName("carbs_g")
    val carbsG: Double? = null,
    @SerialName("fat_g")
    val fatG: Double? = null,
    @SerialName("fiber_g")
    val fiberG: Double? = null,
    @SerialName("sugar_g")
    val sugarG: Double? = null,
    @SerialName("sodium_mg")
    val sodiumMg: Double? = null,
    @SerialName("alcohol_kcal")
    val alcoholKcal: Double? = null,
    @SerialName("is_favorite")
    val isFavorite: Boolean = false,
    @SerialName("source")
    val source: String = "open_food_facts",
    @SerialName("created_utc")
    val createdUtc: Long? = null,
    @SerialName("updated_utc")
    val updatedUtc: Long? = null
)

@Serializable
data class EstimatedNutritionResponseDto(
    @SerialName("name")
    val name: String,
    @SerialName("serving_size_label")
    val servingSizeLabel: String = "1 serving",
    @SerialName("kcal")
    val kcal: Double,
    @SerialName("protein_g")
    val proteinG: Double? = null,
    @SerialName("carbs_g")
    val carbsG: Double? = null,
    @SerialName("fat_g")
    val fatG: Double? = null,
    @SerialName("source")
    val source: String = "vision_ai",
    @SerialName("confidence_note")
    val confidenceNote: String = ""
)

@Serializable
data class ScaleSettingsDto(
    @SerialName("sync_interval_minutes")
    val syncIntervalMinutes: Int = 30,
    @SerialName("post_data_cooldown_minutes")
    val postDataCooldownMinutes: Int = 240,
    @SerialName("max_daily_attempts")
    val maxDailyAttempts: Int = 6,
    @SerialName("attempts_today_count")
    val attemptsTodayCount: Int = 0,
    @SerialName("last_attempt_utc")
    val lastAttemptUtc: Long? = null,
    @SerialName("last_new_data_utc")
    val lastNewDataUtc: Long? = null,
    @SerialName("cooldown_until_utc")
    val cooldownUntilUtc: Long? = null
)

@Serializable
data class ScaleSlotDto(
    @SerialName("slot_index")
    val slotIndex: Int,
    @SerialName("user_id")
    val userId: Long? = null,
    @SerialName("user_slug")
    val userSlug: String? = null,
    @SerialName("user_display_name")
    val userDisplayName: String? = null,
    @SerialName("ignore_before_utc")
    val ignoreBeforeUtc: Long? = null,
    @SerialName("profile_sync_status")
    val profileSyncStatus: String = "unmapped",
    @SerialName("profile_synced_utc")
    val profileSyncedUtc: Long? = null
)

@Serializable
data class ScaleInfoDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("name")
    val name: String = "Omron Smart Scale",
    @SerialName("driver_id")
    val driverId: String = "omron_krd703t_wlp",
    @SerialName("firmware_rev")
    val firmwareRev: String? = null,
    @SerialName("hardware_rev")
    val hardwareRev: String? = null,
    @SerialName("last_seen_utc")
    val lastSeenUtc: Long? = null,
    @SerialName("last_sync_utc")
    val lastSyncUtc: Long? = null,
    @SerialName("attempts_today")
    val attemptsToday: Int = 0,
    @SerialName("cooldown_until_utc")
    val cooldownUntilUtc: Long? = null,
    @SerialName("battery_pct")
    val batteryPct: Int? = null,
    @SerialName("battery_ts_utc")
    val batteryTsUtc: Long? = null,
    @SerialName("settings")
    val settings: ScaleSettingsDto = ScaleSettingsDto(),
    @SerialName("slots")
    val slots: List<ScaleSlotDto> = emptyList()
)

@Serializable
data class ScaleListResponseDto(
    @SerialName("scales")
    val scales: List<ScaleInfoDto> = emptyList()
)

@Serializable
data class ScaleSyncNowResponseDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("battery_pct")
    val batteryPct: Int? = null,
    @SerialName("stats")
    val stats: Map<String, Int> = emptyMap(),
    @SerialName("scale")
    val scale: ScaleInfoDto? = null
)
