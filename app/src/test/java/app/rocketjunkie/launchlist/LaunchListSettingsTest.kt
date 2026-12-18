package app.rocketjunkie.launchlist

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

/** Seam: the stale threshold and refresh interval, with the defaults the brief gives. */
@RunWith(RobolectricTestRunner::class)
class LaunchListSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun defaultsAreThirtyMinutesStaleAndFiveMinutesRefresh() {
        val settings = LaunchListSettingsStore(context).settings()
        assertEquals(Duration.ofMinutes(30), settings.staleAfter)
        assertEquals(Duration.ofMinutes(5), settings.refreshEvery)
        assertEquals(Duration.ofHours(24), settings.recentFor)
    }

    @Test
    fun remindersComeADayAnHourAndTenMinutesBeforeUnlessChanged() {
        val store = LaunchListSettingsStore(context)
        assertEquals(
            listOf(Duration.ofHours(24), Duration.ofHours(1), Duration.ofMinutes(10)),
            store.settings().reminderPoints,
        )

        store.save(LaunchListSettings(reminderPoints = listOf(Duration.ofMinutes(30))))

        assertEquals(listOf(Duration.ofMinutes(30)), LaunchListSettingsStore(context).settings().reminderPoints)
    }

    @Test
    fun theListAsksDidYouSeeItHalfAnHourAfterLiftoffUnlessChanged() {
        val store = LaunchListSettingsStore(context)
        assertEquals(Duration.ofMinutes(30), store.settings().askAfter)

        store.save(LaunchListSettings(askAfter = Duration.ofHours(2)))

        assertEquals(Duration.ofHours(2), LaunchListSettingsStore(context).settings().askAfter)
    }

    @Test
    fun theStripShowsNoNextUpLaunchesUnlessChanged() {
        assertEquals(0, LaunchListSettingsStore(context).settings().stripNextUp)
        LaunchListSettingsStore(context).save(LaunchListSettings(stripNextUp = 5))
        assertEquals(5, LaunchListSettingsStore(context).settings().stripNextUp)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aNegativeStripSizeIsRefused() {
        LaunchListSettingsStore(context).save(LaunchListSettings(stripNextUp = -1))
    }

    @Test
    fun savedSettingsSurviveARestart() {
        LaunchListSettingsStore(context).save(
            LaunchListSettings(staleAfter = Duration.ofMinutes(10), refreshEvery = Duration.ofMinutes(2), recentFor = Duration.ofHours(6)),
        )
        val loaded = LaunchListSettingsStore(context).settings()
        assertEquals(Duration.ofMinutes(10), loaded.staleAfter)
        assertEquals(Duration.ofMinutes(2), loaded.refreshEvery)
        assertEquals(Duration.ofHours(6), loaded.recentFor)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refreshingMoreOftenThanOnceAMinuteIsRefused() {
        LaunchListSettingsStore(context).save(LaunchListSettings(refreshEvery = Duration.ofSeconds(5)))
    }
}
