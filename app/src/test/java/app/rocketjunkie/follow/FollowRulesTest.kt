package app.rocketjunkie.follow

import app.rocketjunkie.visibility.Visibility
import org.junit.Assert.assertEquals
import org.junit.Test

/** Seam: the auto-follow rule, a pure function of a Launch's Visibility and what the user already did about it. */
class FollowRulesTest {
    private val notYetSeen: FollowRecord? = null
    private val following = FollowRecord(FollowSource.Auto, dismissed = false)
    private val unfollowedAuto = FollowRecord(FollowSource.Auto, dismissed = true)
    private val manual = FollowRecord(FollowSource.Manual, dismissed = false)
    private val unfollowedManual = FollowRecord(FollowSource.Manual, dismissed = true)

    @Test
    fun followsLikelyAndPossibleLaunchesItHasNotSeenBefore() {
        assertEquals(true, shouldAutoFollow(Visibility.Likely, notYetSeen))
        assertEquals(true, shouldAutoFollow(Visibility.Possible, notYetSeen))
    }

    @Test
    fun neverFollowsUnlikelyOrUnknownVisibility() {
        // Unknown is Date TBD, Time TBD, no Home or no pad position: none of them is a Visible Launch.
        assertEquals(false, shouldAutoFollow(Visibility.Unlikely, notYetSeen))
        assertEquals(false, shouldAutoFollow(null, notYetSeen))
    }

    @Test
    fun anUnfollowedAutoFollowIsNotFollowedAgain() {
        assertEquals(false, shouldAutoFollow(Visibility.Likely, unfollowedAuto))
        assertEquals(false, shouldAutoFollow(Visibility.Possible, unfollowedAuto))
    }

    @Test
    fun aLaunchAlreadyFollowedNeedsNothingDone() {
        assertEquals(false, shouldAutoFollow(Visibility.Likely, following))
        assertEquals(false, shouldAutoFollow(Visibility.Likely, manual))
    }

    @Test
    fun aLaunchTheUserUnfollowedByHandIsNotFollowedAgainEither() {
        assertEquals(false, shouldAutoFollow(Visibility.Likely, unfollowedManual))
    }

    @Test
    fun followingMeansNotUnfollowed() {
        assertEquals(true, following.following)
        assertEquals(true, manual.following)
        assertEquals(false, unfollowedAuto.following)
        assertEquals(false, unfollowedManual.following)
    }
}
