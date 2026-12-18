package app.rocketjunkie.follow

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: the user's Follow choices are kept on the device and survive the app restarting. */
@RunWith(RobolectricTestRunner::class)
class FollowStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun aFollowSurvivesRecreatingTheStore() {
        FollowStore(context).setChoice("launch-1", FollowChoice.Followed)

        val afterRestart = FollowStore(context)

        assertEquals(FollowChoice.Followed, afterRestart.choiceFor("launch-1"))
        assertNull(afterRestart.choiceFor("launch-2"))
    }

    @Test
    fun clearingAChoiceReturnsTheLaunchToTheAutoFollowRule() {
        val store = FollowStore(context)
        store.setChoice("launch-3", FollowChoice.Unfollowed)

        store.clearChoice("launch-3")

        assertNull(FollowStore(context).choiceFor("launch-3"))
    }
}
