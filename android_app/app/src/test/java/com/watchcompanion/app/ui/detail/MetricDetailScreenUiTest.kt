package com.watchcompanion.app.ui.detail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.down
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp")
class MetricDetailScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val end = LocalDate.of(2026, 12, 5)

    private fun rollups() = (0 until 7).map { i ->
        DailyRollupEntity(
            userId = 1L,
            localDate = end.minusDays(i.toLong()).toString(),
            hrAvg = 60.0 + i,
            hrMin = 50,
            hrMax = 120 + i
        )
    }

    @Test
    fun emptyRange_showsEmptyMessageNotZeros() {
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.LIGHT) {
                MetricDetailScreen(
                    uiState = MetricDetailUiState(
                        MetricType.HEART_RATE,
                        DetailRange.D7,
                        end,
                        content = MetricChartBuilder.build(MetricType.HEART_RATE, DetailRange.D7, end, DetailInputs()),
                        loaded = true
                    ),
                    onBackClick = {},
                    onSelectRange = {}
                )
            }
        }
        composeRule.onNodeWithTag("detail_empty").assertIsDisplayed()
        composeRule.onNodeWithTag("scrub_readout").assertTextEquals("—")
    }

    @Test
    fun rangeChips_switchRangeAndRebuildCharts() {
        var range by mutableStateOf(DetailRange.D1)
        var requested: DetailRange? = null
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                MetricDetailScreen(
                    uiState = MetricDetailUiState(
                        MetricType.HEART_RATE,
                        range,
                        end,
                        content = MetricChartBuilder.build(
                            MetricType.HEART_RATE,
                            range,
                            end,
                            DetailInputs(rollups = rollups())
                        ),
                        loaded = true
                    ),
                    onBackClick = {},
                    onSelectRange = {
                        requested = it
                        range = it
                    }
                )
            }
        }
        composeRule.onNodeWithTag("range_1D").assertIsDisplayed()
        composeRule.onNodeWithTag("range_7D").performClick()
        composeRule.waitForIdle()
        assertEquals(DetailRange.D7, requested)
        composeRule.onNodeWithTag("chart_heart_rate").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_stats").assertIsDisplayed()
    }

    @Test
    fun fingerDragScrub_updatesFixedReadoutPillAndResetsOnRelease() {
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                MetricDetailScreen(
                    uiState = MetricDetailUiState(
                        MetricType.HEART_RATE,
                        DetailRange.D7,
                        end,
                        content = MetricChartBuilder.build(
                            MetricType.HEART_RATE,
                            DetailRange.D7,
                            end,
                            DetailInputs(rollups = rollups())
                        ),
                        loaded = true
                    ),
                    onBackClick = {},
                    onSelectRange = {}
                )
            }
        }
        val summary = "63" // average of 60..66
        composeRule.onNodeWithTag("scrub_readout").assertTextContainsDigits(summary)
        composeRule.onNodeWithTag("chart_heart_rate").performTouchInput {
            down(Offset(width - 2f, height / 2f))
            moveTo(Offset(width - 2f, height / 2f))
        }
        composeRule.waitForIdle()
        // Last day (12-05) is index 6 → avg 60 (i = 0)
        composeRule.onNodeWithTag("scrub_readout").assertTextContainsDigits("60 (50–120)")
        composeRule.onNodeWithTag("chart_heart_rate").performTouchInput { up() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scrub_readout").assertTextContainsDigits(summary)
    }

    @Test
    fun dateHeader_stepsDateInsideDetailScreen() {
        var delta = 0L
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                MetricDetailScreen(
                    uiState = MetricDetailUiState(
                        metric = MetricType.HEART_RATE,
                        range = DetailRange.D7,
                        endDate = end,
                        todayDate = end,
                        content = MetricChartBuilder.build(
                            MetricType.HEART_RATE,
                            DetailRange.D7,
                            end,
                            DetailInputs(rollups = rollups())
                        ),
                        loaded = true
                    ),
                    onBackClick = {},
                    onSelectRange = {},
                    onStepDate = { delta = it }
                )
            }
        }
        composeRule.onNodeWithTag("date_label").assertIsDisplayed()
        composeRule.onNodeWithTag("date_prev").performClick()
        assertEquals(-1L, delta)
    }

    @Test
    fun measureLiveButton_shownForSupportedMetricsWhenWatchPaired() {
        var started: LiveMetricType? = null
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                MetricDetailScreen(
                    uiState = MetricDetailUiState(
                        metric = MetricType.HEART_RATE,
                        range = DetailRange.D1,
                        endDate = end,
                        todayDate = end,
                        content = MetricChartBuilder.build(
                            MetricType.HEART_RATE,
                            DetailRange.D1,
                            end,
                            DetailInputs()
                        ),
                        loaded = true
                    ),
                    onBackClick = {},
                    onSelectRange = {},
                    isWatchPaired = true,
                    onStartLiveMeasurement = { started = it },
                    hasBlePermissionsOverride = true
                )
            }
        }
        composeRule.onNodeWithTag("detail_measure_live_hr").assertIsDisplayed().performClick()
        assertEquals(LiveMetricType.HR, started)
    }

    @Test
    fun batteryDetail_rendersBatteryChartAndStats() {
        val readings = listOf(
            BatteryReadingEntity("AA:BB:CC:DD:EE:FF", 1_796_436_000L, 30, false, "poll"),
            BatteryReadingEntity("AA:BB:CC:DD:EE:FF", 1_796_443_200L, 78, true, "poll")
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                MetricDetailScreen(
                    uiState = MetricDetailUiState(
                        metric = MetricType.BATTERY,
                        range = DetailRange.D1,
                        endDate = end,
                        todayDate = end,
                        content = MetricChartBuilder.build(
                            MetricType.BATTERY,
                            DetailRange.D1,
                            end,
                            DetailInputs(
                                batteryReadings = readings,
                                lowBatteryThresholdPct = 15,
                                zoneId = ZoneOffset.UTC
                            )
                        ),
                        loaded = true
                    ),
                    onBackClick = {},
                    onSelectRange = {}
                )
            }
        }
        composeRule.onNodeWithTag("chart_battery").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_stats").assertIsDisplayed()
        composeRule.onNodeWithTag("scrub_readout").assertTextContainsDigits("78")
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertTextContainsDigits(expected: String) {
    val texts = fetchSemanticsNode().config
        .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)
        .orEmpty()
        .joinToString(" ") { it.text }
    check(texts.contains(expected)) { "Expected '$texts' to contain '$expected'" }
}
