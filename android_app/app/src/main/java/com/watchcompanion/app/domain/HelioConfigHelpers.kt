package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.DailyReadinessMetricEntity
import com.watchcompanion.app.data.local.entity.HeartRate1mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.SkinTemperature1mEntity
import com.watchcompanion.app.data.local.entity.SleepRespiratoryRateEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class HelioConfigField(
    val key: String,
    val label: String,
    val type: String,
    val fieldId: Int? = null,
    val ftype: Int? = null,
    val options: List<Int> = emptyList(),
    val optionLabels: Map<String, String> = emptyMap()
)

data class HelioConfigSchema(val driverId: String, val fields: List<HelioConfigField>)

data class HrChartPoint(
    val minuteIndex: Int,
    val avgBpm: Int,
    val minBpm: Int,
    val maxBpm: Int,
    val isOneMinute: Boolean
)

data class HelioReadinessSummary(
    val biochargeScore: Int?,
    val paiScore: Double?,
    val restingHrBpm: Int?,
    val avgSkinTempC: Double?,
    val skinTempDeltaC: Double?,
    val avgRespRateBpm: Double?
) {
    val hasAnyMetric: Boolean
        get() = biochargeScore != null ||
            paiScore != null ||
            restingHrBpm != null ||
            avgSkinTempC != null ||
            avgRespRateBpm != null
}

/**
 * Pure-Kotlin helpers for Amazfit Helio Strap pairing (`authKey`), dynamic
 * `config_schema_json` rendering, 1-min/5-min HR chart selection, and new biometric summaries.
 */
object HelioConfigHelpers {
    private const val AUTH_KEY_HEX_LEN = 32
    val ALLOWED_SYNC_INTERVALS_MIN: List<Int> = listOf(15, 30, 60)

    /**
     * Validate and decode a 16-byte hex `authKey` (accepts optional `0x` prefix, spaces, dashes, or colons).
     * Returns `null` if invalid.
     */
    fun parseAuthKeyHex(raw: String): ByteArray? {
        val stripped = raw.trim().let {
            if (it.startsWith("0x", ignoreCase = true)) it.substring(2) else it
        }
        val cleaned = stripped.replace(Regex("[\\s:-]"), "")
        if (cleaned.length != AUTH_KEY_HEX_LEN) return null
        if (!cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return ByteArray(AUTH_KEY_HEX_LEN / 2) { i ->
            cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    /**
     * Default `HEALTH` (Mod 10, cat=0x08, ver=3) config schema matching `core.ble.zepp.constants`.
     */
    const val DEFAULT_HELIO_CONFIG_SCHEMA_JSON =
        """{"driver_id":"zepp_helio_strap","category":8,"version":3,"fields":[""" +
            """{"key":"hr_continuous","field_id":1,"ftype":16,"label":"Continuous Heart Rate","type":"enum",""" +
            """"options":[0,1,5,10,30,254],"option_labels":{"0":"Off","1":"1 min","5":"5 min","10":"10 min",""" +
            """"30":"30 min","254":"1 sec (Continuous)"}},""" +
            """{"key":"spo2_auto","field_id":49,"ftype":11,"label":"All-Day Blood Oxygen (SpO2)","type":"bool"},""" +
            """{"key":"stress_auto","field_id":19,"ftype":11,"label":"All-Day Stress Monitoring","type":"bool"},""" +
            """{"key":"scientific_sleep","field_id":17,"ftype":11,""" +
            """"label":"Assisted / Scientific Sleep Monitoring","type":"bool"},""" +
            """{"key":"sleep_spo2_osa","field_id":18,"ftype":11,""" +
            """"label":"Sleep Breathing Quality (SpO2/OSA)","type":"bool"},""" +
            """{"key":"external_hr_broadcast","field_id":131,"ftype":11,""" +
            """"label":"BLE Heart Rate Broadcast (0x2A37)","type":"bool"}]}"""

    /**
     * Parse server-provided `devices.config_schema_json` into typed dynamic settings fields.
     */
    fun parseConfigSchema(schemaJson: String?): HelioConfigSchema? {
        if (schemaJson.isNullOrBlank()) return null
        return runCatching {
            val root = Json.parseToJsonElement(schemaJson).jsonObject
            val driverId = root["driver_id"]?.jsonPrimitive?.content ?: return null
            val fieldsArray = root["fields"]?.jsonArray ?: return null
            val fields = fieldsArray.mapNotNull { elem ->
                val obj = elem.jsonObject
                val key = obj["key"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val label = obj["label"]?.jsonPrimitive?.content ?: key
                val type = obj["type"]?.jsonPrimitive?.content ?: "bool"
                val fieldId = obj["field_id"]?.jsonPrimitive?.intOrNull
                val ftype = obj["ftype"]?.jsonPrimitive?.intOrNull
                val options = obj["options"]?.jsonArray?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty()
                val optionLabels = obj["option_labels"]?.jsonObject?.entries?.associate { (k, v) ->
                    k to v.jsonPrimitive.content
                }.orEmpty()
                HelioConfigField(
                    key = key,
                    label = label,
                    type = type,
                    fieldId = fieldId,
                    ftype = ftype,
                    options = options,
                    optionLabels = optionLabels
                )
            }
            HelioConfigSchema(driverId = driverId, fields = fields)
        }.getOrNull()
    }

    fun defaultSchema(): HelioConfigSchema = parseConfigSchema(DEFAULT_HELIO_CONFIG_SCHEMA_JSON)!!

    /**
     * Prefer 1-minute HR (`heart_rate_1m`) when present, otherwise seamlessly fall back to 5-min HR.
     */
    fun resolveHrSeries(hr1m: List<HeartRate1mEntity>, hr5m: List<HeartRate5mEntity>): List<HrChartPoint> {
        if (hr1m.isNotEmpty()) {
            return hr1m.sortedBy { it.minuteIndex }.map {
                HrChartPoint(
                    minuteIndex = it.minuteIndex,
                    avgBpm = it.avgBpm,
                    minBpm = it.minBpm,
                    maxBpm = it.maxBpm,
                    isOneMinute = true
                )
            }
        }
        return hr5m.sortedBy { it.slotIndex }.map {
            HrChartPoint(
                minuteIndex = it.slotIndex * 5,
                avgBpm = it.bpm,
                minBpm = it.bpm,
                maxBpm = it.bpm,
                isOneMinute = false
            )
        }
    }

    /**
     * Build a conditional readiness summary (BioCharge, PAI, Skin Temp + delta, Resp Rate).
     */
    fun buildReadinessSummary(
        readiness: DailyReadinessMetricEntity?,
        skinTemp1m: List<SkinTemperature1mEntity>,
        respRate: List<SleepRespiratoryRateEntity>
    ): HelioReadinessSummary {
        val avgTemp = readiness?.avgSkinTempC ?: skinTemp1m.takeIf { it.isNotEmpty() }?.let { rows ->
            rows.map { it.tempC }.average()
        }
        val avgResp = respRate.filter { !it.isEvent }.takeIf { it.isNotEmpty() }?.let { rows ->
            rows.map { it.breathsPerMin }.average()
        }
        return HelioReadinessSummary(
            biochargeScore = readiness?.biochargeScore,
            paiScore = readiness?.paiScore,
            restingHrBpm = readiness?.restingHrBpm,
            avgSkinTempC = avgTemp,
            skinTempDeltaC = readiness?.skinTempDeltaC,
            avgRespRateBpm = avgResp
        )
    }

    fun formatSyncIntervalLabel(minutes: Int?): String = when (minutes) {
        15 -> "15m"
        60 -> "60m"
        else -> "30m"
    }
}
