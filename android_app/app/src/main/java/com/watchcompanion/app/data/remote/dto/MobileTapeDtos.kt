package com.watchcompanion.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MobileBodyMeasurementSessionDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("measured_ts_utc")
    val measuredTsUtc: Long,
    @SerialName("source")
    val source: String = "manual",
    @SerialName("source_device_mac")
    val sourceDeviceMac: String? = null,
    @SerialName("notes")
    val notes: String = "",
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileBodyMeasurementDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("session_client_uuid")
    val sessionClientUuid: String,
    @SerialName("part_key")
    val partKey: String,
    @SerialName("value_cm")
    val valueCm: Double,
    @SerialName("source")
    val source: String = "manual",
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileTapeCustomPartDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("slot_key")
    val slotKey: String,
    @SerialName("label")
    val label: String,
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileTapePresetDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("name")
    val name: String,
    @SerialName("part_keys")
    val partKeys: List<String> = emptyList(),
    @SerialName("sort_order")
    val sortOrder: Int = 0,
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)
