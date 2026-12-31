package app.rocketjunkie.visibility

import app.rocketjunkie.launchlist.ApiLaunch
import app.rocketjunkie.launchlist.LaunchState
import app.rocketjunkie.weather.InMemoryOwnSkyPersistence
import app.rocketjunkie.weather.OwnSky
import app.rocketjunkie.weather.SkyFetcher
import app.rocketjunkie.weather.SkyForecast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** Pure-JVM tests for [LocalVisibility] and [VisibilitySnapshot] (#222). */
class LocalVisibilityTest {
    private val home = GeoPoint(28.4, -80.6)
    private val pad = GeoPoint(28.56, -80.58)
    private val night = Instant.parse("2026-12-12T03:15:00Z")

    private fun launch(
        id: String = "1",
        targetTime: Instant? = night,
        state: LaunchState = LaunchState.GO,
    ) = ApiLaunch(
        id = id, name = "Launch $id", status = "Go", targetTime = targetTime,
        targetTimePrecision = "Minute", dateTbd = false, timeTbd = false,
        windowEnd = null, rocket = null, padName = null,
        state = state, overdue = false, padPosition = pad,
    )

    @Test
    fun updatesCombineHomeTuningAndSkyForecast() = runBlocking {
        val homeFlow = MutableStateFlow<GeoPoint?>(null)
        val sightings = SightingStore(InMemorySightingPersistence())
        val clearSky = SkyForecast(
            latitude = home.latitude,
            longitude = home.longitude,
            source = "National Weather Service",
            credit = null,
            retrievedAt = night.minusSeconds(60),
            expiresAt = night.plusSeconds(3600),
            points = listOf(night.epochSecond to 10),
        )
        val ownSky = OwnSky(InMemoryOwnSkyPersistence(), SkyFetcher { _, _, _ -> clearSky })
        val local = LocalVisibility(homeFlow, sightings, ownSky)

        // Initially no Home: eligible Launch reports NeedsHome and isVisible is false.
        assertEquals(LaunchVisibility.NeedsHome, local.current().of(launch()))
        assertFalse(local.isVisible(launch()))

        // Setting Home makes the nearby night Launch Possible (sky cover not yet opted in).
        homeFlow.value = home
        assertEquals(Visibility.Possible, local.updates.first().visibilityOf(launch()))
        assertTrue(local.isVisible(launch()))

        // Opting into OwnSky and refreshing upgrades near+dark+clear to Likely.
        ownSky.setEnabled(true)
        local.refreshSky()
        assertEquals(Visibility.Likely, local.updates.first().visibilityOf(launch()))

        // Answering Saw tunes thresholds upward (+5%).
        sightings.answer("99", SightingAnswer.Saw)
        assertEquals(5, local.updates.first().config.tunedPercent)

        // Resetting clears answers and restores default thresholds.
        local.resetTuning()
        assertEquals(0, local.updates.first().config.tunedPercent)
        assertTrue(local.updates.first().sightings.isEmpty())
    }

    @Test
    fun sightingQuestionRecordsAnswerAndContextAndClearsPrompt() {
        val homeFlow = MutableStateFlow<GeoPoint?>(home)
        val sightings = SightingStore(InMemorySightingPersistence())
        val local = LocalVisibility(homeFlow, sightings)
        val flown = launch(id = "9", targetTime = night, state = LaunchState.SUCCESS)
        val now = night.plus(Duration.ofMinutes(20))

        val before = local.current()
        val question = local.sightingQuestionFor(
            snapshot = before,
            launches = listOf(flown),
            followed = setOf("9"),
            now = now,
            askAfter = Duration.ofMinutes(5),
            recentFor = Duration.ofHours(48),
        )
        assertNotNull(question)
        assertEquals("9", question!!.launch.id)

        question.onAnswer(SightingAnswer.Saw, null)

        val after = local.current()
        assertEquals(1, after.sightings.size)
        assertEquals(SightingAnswer.Saw, after.sightings.single().answer)
        assertNotNull(after.sightings.single().context)
        assertEquals(5, after.config.tunedPercent)

        // Once answered, the same Launch is not asked about again.
        assertNull(
            local.sightingQuestionFor(
                snapshot = after,
                launches = listOf(flown),
                followed = setOf("9"),
                now = now,
                askAfter = Duration.ofMinutes(5),
                recentFor = Duration.ofHours(48),
            ),
        )
    }
}
