package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.DailyReadinessMetricEntity
import com.watchcompanion.app.data.local.entity.HeartRate1mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.SkinTemperature1mEntity
import com.watchcompanion.app.data.local.entity.SleepRespiratoryRateEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelioConfigAndChartsTest {
    @Test
    fun `parseAuthKeyHex validates length and separators`() {
        val valid = HelioConfigHelpers.parseAuthKeyHex("00112233-4455-6677-8899-AABBCCDDEEFF")
        assertNotNull(valid)
        assertEquals(16, valid!!.size)
        assertEquals(0x00.toByte(), valid[0])
        assertEquals(0xFF.toByte(), valid[15])

        assertNull(HelioConfigHelpers.parseAuthKeyHex("001122"))
        assertNull(HelioConfigHelpers.parseAuthKeyHex("zzzz2233445566778899aabbccddeeff"))
    }

    @Test
    fun `parseConfigSchema extracts dynamic bool and enum fields`() {
        val json = """
            {
              "driver_id": "zepp_helio_strap",
              "fields": [
                {
                  "key": "hr_continuous",
                  "label": "Continuous Heart Rate",
                  "type": "enum",
                  "options": [0, 1, 5, 254],
                  "option_labels": {"0": "Off", "1": "1 min", "254": "1 sec"}
                },
                {
                  "key": "spo2_auto",
                  "label": "All-Day SpO2",
                  "type": "bool"
                }
              ]
            }
        """.trimIndent()
        val schema = HelioConfigHelpers.parseConfigSchema(json)
        assertNotNull(schema)
        assertEquals("zepp_helio_strap", schema!!.driverId)
        assertEquals(2, schema.fields.size)
        assertEquals("enum", schema.fields[0].type)
        assertEquals(listOf(0, 1, 5, 254), schema.fields[0].options)
        assertEquals("1 sec", schema.fields[0].optionLabels["254"])
        assertEquals("bool", schema.fields[1].type)
    }

    @Test
    fun `resolveHrSeries prefers 1m over 5m fallback`() {
        val hr5m = listOf(
            HeartRate5mEntity(1L, "AA", "2026-12-28", 0, 1000L, 0, 60)
        )
        val fallback = HelioConfigHelpers.resolveHrSeries(emptyList(), hr5m)
        assertEquals(1, fallback.size)
        assertEquals(false, fallback.single().isOneMinute)
        assertEquals(60, fallback.single().avgBpm)

        val hr1m = listOf(
            HeartRate1mEntity(1L, "AA", "2026-12-28", 2, 1120L, 0, 64, 61, 68, 60)
        )
        val preferred = HelioConfigHelpers.resolveHrSeries(hr1m, hr5m)
        assertEquals(1, preferred.size)
        assertEquals(true, preferred.single().isOneMinute)
        assertEquals(61, preferred.single().minBpm)
        assertEquals(68, preferred.single().maxBpm)
    }

    @Test
    fun `buildReadinessSummary combines readiness skin temp and resp rate`() {
        val readiness = DailyReadinessMetricEntity(
            userId = 1L,
            sourceDeviceMac = "AA",
            localDate = "2026-12-28",
            restingHrBpm = 53,
            paiScore = 72.5,
            biochargeScore = 84,
            skinTempDeltaC = 0.25,
            updatedUtc = 1000L
        )
        val temps = listOf(
            SkinTemperature1mEntity(1L, "AA", "2026-12-28", 0, 1000L, 0, 31.8),
            SkinTemperature1mEntity(1L, "AA", "2026-12-28", 1, 1060L, 0, 32.2)
        )
        val resp = listOf(
            SleepRespiratoryRateEntity(1L, "AA", 1000L, "2026-12-28", 0, 14.0),
            SleepRespiratoryRateEntity(1L, "AA", 1060L, "2026-12-28", 0, 15.0)
        )
        val summary = HelioConfigHelpers.buildReadinessSummary(readiness, temps, resp)
        assertTrue(summary.hasAnyMetric)
        assertEquals(84, summary.biochargeScore)
        assertEquals(72.5, summary.paiScore!!, 0.001)
        assertEquals(32.0, summary.avgSkinTempC!!, 0.001)
        assertEquals(0.25, summary.skinTempDeltaC!!, 0.001)
        assertEquals(14.5, summary.avgRespRateBpm!!, 0.001)
    }
}
