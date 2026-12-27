package app.rocketjunkie.telemetry

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.InMemoryFollowPersistence
import app.rocketjunkie.home.HomeStore
import app.rocketjunkie.visibility.GeoPoint
import app.rocketjunkie.visibility.InMemorySightingPersistence
import app.rocketjunkie.visibility.SightingAnswer
import app.rocketjunkie.visibility.SightingStore
import app.rocketjunkie.visibility.Visibility
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: what the stores tell the usage events, which is that something changed and never what. */
@RunWith(RobolectricTestRunner::class)
class UsageEventsFromTheAppTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val events = mutableListOf<UsageEvent>()
    private val record: (UsageEvent) -> Unit = { events += it }

    @Test
    fun aFollowAndAnUnfollowAreCountedOnlyWhenTheyChangeSomething() {
        val follows = FollowStore(InMemoryFollowPersistence(), record)

        follows.follow("a")
        follows.follow("a")
        follows.unfollow("a")
        follows.unfollow("never-followed")

        assertEquals(listOf(UsageEvent.Followed, UsageEvent.Unfollowed), events)
    }

    @Test
    fun aRoundOfAutoFollowingIsOneEventAndAnEmptyRoundIsNone() {
        val follows = FollowStore(InMemoryFollowPersistence(), record)

        follows.autoFollow(mapOf("a" to Visibility.Likely, "b" to Visibility.Possible, "c" to Visibility.Unlikely))
        follows.autoFollow(mapOf("a" to Visibility.Likely, "c" to Visibility.Unlikely))

        // One round of two Launches is one event, with the size of the round in its bucket (#89).
        assertEquals(listOf(UsageEvent.AutoFollowed, UsageEvent.AutoFollowedFew), events)
    }

    @Test
    fun settingAndClearingHomeAreCountedWithoutSayingWhere() {
        val home = HomeStore(context, record)

        home.setHome(GeoPoint(28.5, -80.6))
        home.clear()

        assertEquals(listOf(UsageEvent.HomeSet, UsageEvent.HomeCleared), events)
    }

    @Test
    fun aWaitForThePhonesLocationIsCountedByHowLongItWas() {
        fun bucket(seconds: Long) = UsageEvent.forPhoneLocationWait(java.time.Duration.ofSeconds(seconds))

        assertEquals(UsageEvent.HomeSetPhoneUnder5s, bucket(0))
        assertEquals(UsageEvent.HomeSetPhoneUnder5s, bucket(4))
        assertEquals(UsageEvent.HomeSetPhone5To15s, bucket(5))
        assertEquals(UsageEvent.HomeSetPhone15To30s, bucket(15))
        assertEquals(UsageEvent.HomeSetPhoneOver30s, bucket(30))
        assertEquals(UsageEvent.HomeSetPhoneOver30s, bucket(600))
    }

    @Test
    fun eachKindOfAnswerToDidYouSeeItIsCountedOncePerLaunch() {
        val sightings = SightingStore(InMemorySightingPersistence(), record)

        sightings.answer("1", SightingAnswer.Saw)
        sightings.answer("1", SightingAnswer.DidNot)
        sightings.answer("2", SightingAnswer.Skipped)
        sightings.answer("3", SightingAnswer.DidNot)

        assertEquals(listOf(UsageEvent.SightingSaw, UsageEvent.SightingSkipped, UsageEvent.SightingDidNotSee), events)
    }
}
