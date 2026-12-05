package com.watchcompanion.app.ble.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class HrConfigWireJson(
    @SerialName("enabled") val enabled: Boolean = false,
    @SerialName("interval_min") val intervalMin: Int = 10,
    @SerialName("min_supported_interval") val minSupportedInterval: Int = 5,
    @SerialName("low_hr_threshold") val lowHrThreshold: Int = 0,
    @SerialName("high_hr_threshold") val highHrThreshold: Int = 0,
    @SerialName("warning_switch") val warningSwitch: Int = 0,
    @SerialName("raw_hex") val rawHex: String = ""
)

@Serializable
private data class SimpleConfigWireJson(
    @SerialName("enabled") val enabled: Boolean = false,
    @SerialName("interval_min") val intervalMin: Int? = null,
    @SerialName("flag") val flag: Int = 0,
    @SerialName("raw_hex") val rawHex: String = ""
)

/**
 * Sensor configuration codecs (`0x16`, `0x2C`, `0x36`, `0x38`) and desired-vs-actual status logic.
 * Mirrors `core/src/core/protocol/settings.py` and `core/src/core/queries/device.py`.
 */
object SensorConfigCodecs {
    const val CONFIG_KEY_HR: String = "hr_continuous"
    const val CONFIG_KEY_SPO2: String = "spo2_timed"
    const val CONFIG_KEY_STRESS: String = "stress_continuous"
    const val CONFIG_KEY_HRV: String = "hrv_continuous"

    val VALID_HR_INTERVALS: List<Int> = listOf(5, 10, 15, 20, 30, 60)

    val ALL_SENSOR_CONFIG_KEYS: List<String> = listOf(
        CONFIG_KEY_HR,
        CONFIG_KEY_SPO2,
        CONFIG_KEY_STRESS,
        CONFIG_KEY_HRV
    )

    private const val ACTION_READ: Byte = 0x01
    private const val ACTION_WRITE: Byte = 0x02
    private const val HR_OFF_BYTE: Byte = 0x02
    private const val DEFAULT_HR_INTERVAL = 10
    private const val DEFAULT_HRV_INTERVAL = 30

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun buildReadPayload(): ByteArray = byteArrayOf(ACTION_READ)

    fun parseHrConfig(payload14: ByteArray): HrSensorConfig {
        require(payload14.size >= Packet16.MAX_PAYLOAD_SIZE) { "Expected 14-byte HR config payload" }
        val rawInterval = payload14.u8(2)
        val interval = if (rawInterval in VALID_HR_INTERVALS) {
            rawInterval
        } else {
            (if (rawInterval == 0) DEFAULT_HR_INTERVAL else rawInterval).coerceIn(5, 60)
        }
        return HrSensorConfig(
            enabled = payload14.u8(1) == 1,
            intervalMin = interval,
            minSupportedInterval = payload14.u8(3).let { if (it == 0) 5 else it },
            lowHrThreshold = payload14.u8(4),
            highHrThreshold = payload14.u8(5),
            warningSwitch = payload14.u8(6),
            rawHex = payload14.toHexString()
        )
    }

    fun buildHrConfigWrite(cfg: HrSensorConfig): ByteArray {
        require(cfg.intervalMin in VALID_HR_INTERVALS) {
            "HR interval must be one of $VALID_HR_INTERVALS, got ${cfg.intervalMin}"
        }
        // Per HealthyCheckActivity / AbstractC2180b: 0x01 = ON, 0x02 = OFF
        return byteArrayOf(
            ACTION_WRITE,
            if (cfg.enabled) 0x01 else HR_OFF_BYTE,
            cfg.intervalMin.toByte(),
            cfg.minSupportedInterval.toByte(),
            cfg.lowHrThreshold.toByte(),
            cfg.highHrThreshold.toByte(),
            cfg.warningSwitch.toByte()
        )
    }

    fun parseSpo2Config(payload14: ByteArray): SimpleSensorConfig {
        require(payload14.size >= Packet16.MAX_PAYLOAD_SIZE) { "Expected 14-byte SpO2 config payload" }
        return SimpleSensorConfig(
            enabled = payload14.u8(1) == 1,
            rawHex = payload14.toHexString()
        )
    }

    fun buildSpo2ConfigWrite(enabled: Boolean): ByteArray = byteArrayOf(ACTION_WRITE, if (enabled) 0x01 else 0x00)

    fun parseStressConfig(payload14: ByteArray): SimpleSensorConfig {
        require(payload14.size >= Packet16.MAX_PAYLOAD_SIZE) { "Expected 14-byte Stress config payload" }
        return SimpleSensorConfig(
            enabled = payload14.u8(1) == 1,
            rawHex = payload14.toHexString()
        )
    }

    fun buildStressConfigWrite(enabled: Boolean): ByteArray = byteArrayOf(ACTION_WRITE, if (enabled) 0x01 else 0x00)

    fun parseHrvConfig(payload14: ByteArray): SimpleSensorConfig {
        require(payload14.size >= Packet16.MAX_PAYLOAD_SIZE) { "Expected 14-byte HRV config payload" }
        val interval = payload14.u8(3).let { if (it == 0) DEFAULT_HRV_INTERVAL else it }
        return SimpleSensorConfig(
            enabled = payload14.u8(1) == 1,
            intervalMin = interval,
            flag = payload14.u8(2),
            rawHex = payload14.toHexString()
        )
    }

    fun buildHrvConfigWrite(enabled: Boolean): ByteArray = byteArrayOf(ACTION_WRITE, if (enabled) 0x01 else 0x00)

    fun hrConfigToJson(cfg: HrSensorConfig, includeRawHex: Boolean = true): String = json.encodeToString(
        HrConfigWireJson(
            enabled = cfg.enabled,
            intervalMin = cfg.intervalMin,
            minSupportedInterval = cfg.minSupportedInterval,
            lowHrThreshold = cfg.lowHrThreshold,
            highHrThreshold = cfg.highHrThreshold,
            warningSwitch = cfg.warningSwitch,
            rawHex = if (includeRawHex) cfg.rawHex else ""
        )
    )

    fun simpleConfigToJson(cfg: SimpleSensorConfig, includeRawHex: Boolean = true): String = json.encodeToString(
        SimpleConfigWireJson(
            enabled = cfg.enabled,
            intervalMin = cfg.intervalMin,
            flag = cfg.flag,
            rawHex = if (includeRawHex) cfg.rawHex else ""
        )
    )

    fun parseHrConfigJson(rawJson: String?): HrSensorConfig? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching {
            val decoded = json.decodeFromString<HrConfigWireJson>(rawJson)
            val safeInterval = if (decoded.intervalMin in VALID_HR_INTERVALS) {
                decoded.intervalMin
            } else {
                DEFAULT_HR_INTERVAL
            }
            HrSensorConfig(
                enabled = decoded.enabled,
                intervalMin = safeInterval,
                minSupportedInterval = decoded.minSupportedInterval,
                lowHrThreshold = decoded.lowHrThreshold,
                highHrThreshold = decoded.highHrThreshold,
                warningSwitch = decoded.warningSwitch,
                rawHex = decoded.rawHex
            )
        }.getOrNull()
    }

    fun parseSimpleConfigJson(rawJson: String?): SimpleSensorConfig? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching {
            val decoded = json.decodeFromString<SimpleConfigWireJson>(rawJson)
            SimpleSensorConfig(
                enabled = decoded.enabled,
                intervalMin = decoded.intervalMin,
                flag = decoded.flag,
                rawHex = decoded.rawHex
            )
        }.getOrNull()
    }

    fun configsMatch(configKey: String, desiredJson: String?, actualJson: String?): Boolean {
        if (configKey == CONFIG_KEY_HR) {
            val desired = parseHrConfigJson(desiredJson)
            val actual = parseHrConfigJson(actualJson)
            return desired != null &&
                actual != null &&
                desired.enabled == actual.enabled &&
                desired.intervalMin == actual.intervalMin &&
                desired.lowHrThreshold == actual.lowHrThreshold &&
                desired.highHrThreshold == actual.highHrThreshold &&
                (desired.warningSwitch == 1) == (actual.warningSwitch == 1)
        }
        val desired = parseSimpleConfigJson(desiredJson)
        val actual = parseSimpleConfigJson(actualJson)
        return desired != null && actual != null && desired.enabled == actual.enabled
    }

    fun computeConfigStatus(
        configKey: String,
        desiredJson: String?,
        actualJson: String?,
        desiredUpdatedUtc: Long?,
        appliedUtc: Long?
    ): ConfigSyncStatus {
        if (desiredJson.isNullOrBlank()) return ConfigSyncStatus.UNCONFIGURED
        if (actualJson.isNullOrBlank()) return ConfigSyncStatus.PENDING
        if (configsMatch(configKey, desiredJson, actualJson)) return ConfigSyncStatus.SYNCED
        val driftedAfterApply = appliedUtc != null &&
            desiredUpdatedUtc != null &&
            appliedUtc >= desiredUpdatedUtc
        return if (driftedAfterApply) ConfigSyncStatus.DRIFT else ConfigSyncStatus.PENDING
    }
}
