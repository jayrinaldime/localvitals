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
