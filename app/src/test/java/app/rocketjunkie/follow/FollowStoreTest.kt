package app.rocketjunkie.follow

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.visibility.Visibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: what the user can do about Follows, and that it is still there after the app restarts. */
@RunWith(RobolectricTestRunner::class)
class FollowStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** A new store over the same saved Follows, as after the app is restarted. */
    private fun store() = FollowStore(SharedPreferencesFollowPersistence(context))

    @Test
    fun nothingIsFollowedAtFirst() {
        assertFalse(store().isFollowed("a"))
        assertEquals(emptySet<String>(), store().followed.value)
    }

    @Test
    fun aFollowSurvivesARestartAndAnUnfollowToo() {
        store().follow("a")
        store().follow("b")
        store().unfollow("b")

        val restarted = store()
        assertTrue(restarted.isFollowed("a"))
        assertFalse(restarted.isFollowed("b"))
        assertEquals(setOf("a"), restarted.followed.value)
    }

    @Test
    fun followedIsWhatTheScreensWatch() {
        val store = store()
        store.follow("a")
        assertEquals(setOf("a"), store.followed.value)
        store.unfollow("a")
        assertEquals(emptySet<String>(), store.followed.value)
    }

    @Test
    fun autoFollowFollowsLikelyAndPossibleLaunchesAndNoOthers() {
        val store = store()
        store.autoFollow(
            mapOf(
                "likely" to Visibility.Likely,
                "possible" to Visibility.Possible,
                "unlikely" to Visibility.Unlikely,
                "no-visibility" to null,
            ),
        )
        assertEquals(setOf("likely", "possible"), store.followed.value)
        assertEquals(setOf("likely", "possible"), store().followed.value)
    }

    @Test
    fun anUnfollowedAutoFollowStaysUnfollowedWhenVisibilityIsComputedAgain() {
        val store = store()
        store.autoFollow(mapOf("a" to Visibility.Likely))
        store.unfollow("a")

        store.autoFollow(mapOf("a" to Visibility.Likely))
        store().autoFollow(mapOf("a" to Visibility.Possible))

        assertFalse(store().isFollowed("a"))
    }

    @Test
    fun aLaunchTheUserFollowedAfterUnfollowingItIsFollowedAndKeptWhateverItsVisibility() {
        val store = store()
        store.autoFollow(mapOf("a" to Visibility.Likely))
        store.unfollow("a")
        store.follow("a")

        store.autoFollow(mapOf("a" to Visibility.Unlikely))

        assertTrue(store().isFollowed("a"))
    }

    @Test
    fun aManualFollowIsNeverUndoneAutomatically() {
        val store = store()
        store.follow("a")
        store.autoFollow(mapOf("a" to Visibility.Unlikely))
        store.autoFollow(mapOf("a" to null))
        store.autoFollow(emptyMap())
        assertTrue(store().isFollowed("a"))
    }

    @Test
    fun aLaunchFollowedByHandAndUnfollowedIsNotThenAutoFollowed() {
        val store = store()
        store.follow("a")
        store.unfollow("a")
        store.autoFollow(mapOf("a" to Visibility.Likely))
        assertFalse(store().isFollowed("a"))
    }

    @Test
    fun unfollowingALaunchNeverFollowedChangesNothing() {
        val store = store()
        store.unfollow("a")
        // It was never followed, so there is no choice to remember: a Visible Launch can still be auto-followed.
        store.autoFollow(mapOf("a" to Visibility.Likely))
        assertTrue(store.isFollowed("a"))
    }

    @Test
    fun autoFollowTellsWhichLaunchesItNewlyFollowed() {
        val store = store()
        store.follow("manual")
        val first = store.autoFollow(mapOf("manual" to Visibility.Likely, "new" to Visibility.Likely))
        val again = store.autoFollow(mapOf("manual" to Visibility.Likely, "new" to Visibility.Likely))
        assertEquals(setOf("new"), first)
        assertEquals(emptySet<String>(), again)
    }
}
