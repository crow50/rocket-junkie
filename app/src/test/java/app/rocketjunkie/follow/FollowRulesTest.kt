package app.rocketjunkie.follow

import app.rocketjunkie.launch.Launch
import app.rocketjunkie.launch.Visibility
import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Seam: whether a Launch is Followed, from its Visibility and the user's own Follow choice.
 * Rules from CONTEXT.md ("Follow") and issue #18.
 */
class FollowRulesTest {
    private fun launch(visibility: Visibility?) = Launch(
        id = "falcon-9-starlink",
        name = "Falcon 9 | Starlink",
        targetTime = Instant.parse("2027-01-10T03:00:00Z"),
        targetTimePrecision = "Second",
        status = "Go for Launch",
        visibility = visibility,
    )

    @Test
    fun aLikelyVisibleLaunchIsAutoFollowed() {
        assertTrue(FollowRules.isFollowed(launch(Visibility.Likely), choice = null))
    }

    @Test
    fun anUnlikelyVisibleLaunchIsNotAutoFollowed() {
        assertFalse(FollowRules.isFollowed(launch(Visibility.Unlikely), choice = null))
    }

    @Test
    fun aPossiblyVisibleLaunchIsAutoFollowed() {
        assertTrue(FollowRules.isFollowed(launch(Visibility.Possible), choice = null))
    }

    @Test
    fun unfollowingALikelyVisibleLaunchKeepsItUnfollowed() {
        assertFalse(FollowRules.isFollowed(launch(Visibility.Likely), choice = FollowChoice.Unfollowed))
    }

    @Test
    fun followingAnUnlikelyVisibleLaunchManuallyFollowsIt() {
        assertTrue(FollowRules.isFollowed(launch(Visibility.Unlikely), choice = FollowChoice.Followed))
    }

    @Test
    fun aLaunchWithNoVisibilityEstimateIsNotAutoFollowed() {
        assertFalse(FollowRules.isFollowed(launch(null), choice = null))
    }
}
