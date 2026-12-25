package app.rocketjunkie.telemetry

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListScreen
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.LaunchListState
import app.rocketjunkie.launchlist.Moment
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.parsedFixture
import app.rocketjunkie.visibility.ExplainedVisibilityChip
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.VisibilityTags
import app.rocketjunkie.visibility.estimateVisibility
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: the events about what people meet (#87): the list's error states and stale warning, and the two sheets.
 * Each is a fixed name counted when it appears, never which Launch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h5000dp")
class WhatPeopleMeetEventsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val events = mutableListOf<UsageEvent>()

    private fun loaded(offline: Boolean = false, refreshFailed: Boolean = false, fetchedAt: Long = 5_000): LaunchListState.Loaded {
        val parsed = parsedFixture()
        return LaunchListState.Loaded(
            parsed.launches,
            DataFreshness(parsed.dataAsOf, parsed.serverTime, fetchedAt, NOW),
            offline = offline,
            refreshFailed = refreshFailed,
        )
    }

    private fun show(state: LaunchListState, settings: LaunchListSettings = LaunchListSettings(), elapsed: Long = 5_000) =
        composeRule.setContent {
            CompositionLocalProvider(LocalUsage provides { events += it }) {
                LaunchListScreen(state, refreshing = false, moment = Moment(NOW, elapsedMillis = elapsed), settings = settings, onRefresh = {}, onOpen = {})
            }
        }

    @Test
    fun theNoConnectionScreenAndTheBannerAreListOfflineAndAnErrorIsListFailed() {
        show(LaunchListState.Failed(offline = true))
        assertEquals(listOf(UsageEvent.ListOffline), events)
    }

    @Test
    fun anErrorScreenAndACouldNotRefreshBannerAreListFailed() {
        show(LaunchListState.Failed(offline = false))
        assertEquals(listOf(UsageEvent.ListFailed), events)
    }

    @Test
    fun aSavedListWithAnOfflineBannerCountsOfflineAndOneThatCouldNotRefreshCountsFailed() {
        show(loaded(offline = true, refreshFailed = true))
        assertEquals(listOf(UsageEvent.ListOffline), events)
    }

    @Test
    fun aSavedListThatCouldNotRefreshIsListFailed() {
        show(loaded(refreshFailed = true))
        assertEquals(listOf(UsageEvent.ListFailed), events)
    }

    @Test
    fun theStaleWarningIsListStaleOnceNoMatterHowOftenTheScreenIsRedrawn() {
        // Fetched at 0 and now 31 minutes later, past the 30 minutes the warning waits for.
        val minutes = Duration.ofMinutes(31).toMillis()
        show(loaded(fetchedAt = 0), elapsed = minutes)
        composeRule.waitForIdle()
        assertEquals(listOf(UsageEvent.ListStale), events)
    }

    @Test
    fun aHealthyListCountsNothing() {
        show(loaded())
        composeRule.waitForIdle()
        assertEquals(emptyList<UsageEvent>(), events)
    }

    @Test
    fun openingTheVisibilityExplanationIsCountedOnce() {
        val estimate = estimateVisibility(
            home = GeoPoint(28.4, -80.6),
            pad = GeoPoint(28.56, -80.57),
            targetTime = Instant.parse("2026-12-14T06:00:00Z"),
            targetTimePrecision = "Second",
            skyCoverPercent = null,
        )!!
        composeRule.setContent {
            CompositionLocalProvider(LocalUsage provides { events += it }) { ExplainedVisibilityChip("9", estimate, onChangeHome = {}) }
        }
        assertEquals(emptyList<UsageEvent>(), events)

        composeRule.onNodeWithTag(VisibilityTags.CHIP_PREFIX + "9").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(UsageEvent.VisibilitySheetOpened), events)
    }

    @Test
    fun aSheetIsCountedOncePerOpeningNotPerRedrawAndAgainWhenOpenedAgain() {
        var open by mutableStateOf(true)
        var redraw by mutableIntStateOf(0)
        composeRule.setContent {
            CompositionLocalProvider(LocalUsage provides { events += it }) {
                if (open) {
                    CountOnce(UsageEvent.ProvenanceSheetOpened)
                    Text("sheet $redraw")
                }
            }
        }
        composeRule.waitForIdle()
        redraw++
        composeRule.waitForIdle()
        assertEquals(listOf(UsageEvent.ProvenanceSheetOpened), events)

        composeRule.runOnUiThread { open = false }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { open = true }
        composeRule.waitForIdle()
        assertEquals(listOf(UsageEvent.ProvenanceSheetOpened, UsageEvent.ProvenanceSheetOpened), events)
    }
}
