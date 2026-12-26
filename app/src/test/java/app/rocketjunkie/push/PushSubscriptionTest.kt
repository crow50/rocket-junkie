package app.rocketjunkie.push

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Seam: which topics the phone is on and when (#171), and that nothing breaks while there is no Firebase project
 * (app/google-services.json is the owner's, issue #17). Observed through a fake [TopicSubscriber]: every call to it
 * is a call that would reach Firebase, which creates an installation ID and a push token.
 */
@RunWith(RobolectricTestRunner::class)
class PushSubscriptionTest {
    private class FakeTopics(override val available: Boolean = true) : TopicSubscriber {
        val calls = mutableListOf<String>()
        override fun subscribe(topic: String) {
            calls += "join $topic"
        }

        override fun unsubscribe(topic: String) {
            calls += "leave $topic"
        }
    }

    @Test
    fun aFreshInstallThatFollowsNothingMakesNoFirebaseCall() {
        val topics = FakeTopics()

        PushSubscription(topics, prefix = "").sync(following = false, notificationsAllowed = true)
        PushSubscription(topics, prefix = "").sync(following = false, notificationsAllowed = false)

        assertTrue(topics.calls.isEmpty())
    }

    @Test
    fun joinsAfterTheFirstFollowOnceNotificationsAreAllowed() {
        val topics = FakeTopics()
        val push = PushSubscription(topics, prefix = "")

        push.sync(following = true, notificationsAllowed = false) // followed, the permission question still open
        assertTrue(topics.calls.isEmpty())

        push.sync(following = true, notificationsAllowed = true)
        assertEquals(listOf("join all", "join events"), topics.calls)
    }

    @Test
    fun doesNotJoinWhenNotificationsAreRefused() {
        val topics = FakeTopics()
        val push = PushSubscription(topics, prefix = "")

        push.sync(following = true, notificationsAllowed = false)
        push.sync(following = true, notificationsAllowed = false)

        assertTrue(topics.calls.isEmpty())
    }

    @Test
    fun leavesWhenTheLastFollowIsRemovedAndDoesNotRejoinUntilTheNextFollow() {
        val topics = FakeTopics()
        val push = PushSubscription(topics, prefix = "")
        push.sync(following = true, notificationsAllowed = true)
        topics.calls.clear()

        push.sync(following = false, notificationsAllowed = true)
        assertEquals(listOf("leave all", "leave events"), topics.calls)

        topics.calls.clear()
        push.sync(following = false, notificationsAllowed = true)
        assertTrue("already left: nothing more to ask Firebase", topics.calls.isEmpty())

        push.sync(following = true, notificationsAllowed = true)
        assertEquals(listOf("join all", "join events"), topics.calls)
    }

    @Test
    fun aPhoneThatIsJoinedAndStillFollowsSomethingStaysJoinedWithoutAskingAgain() {
        val topics = FakeTopics()
        val push = PushSubscription(topics, prefix = "", memory = InMemoryJoinedMemory(joined = true))

        push.sync(following = true, notificationsAllowed = true)

        assertTrue(topics.calls.isEmpty())
    }

    @Test
    fun aPhoneThatIsJoinedAndFollowsNothingLeavesAtTheNextStart() {
        val topics = FakeTopics()
        val push = PushSubscription(topics, prefix = "", memory = InMemoryJoinedMemory(joined = true))

        push.sync(following = false, notificationsAllowed = true)

        assertEquals(listOf("leave all", "leave events"), topics.calls)
    }

    @Test
    fun puttingThePrefixOnItLikeTheBackendDoes() {
        val topics = FakeTopics()

        PushSubscription(topics, prefix = "test-").sync(following = true, notificationsAllowed = true)

        assertEquals(listOf("join test-all", "join test-events"), topics.calls)
    }

    @Test
    fun doesNothingWhileThereIsNoFirebaseProject() {
        val topics = FakeTopics(available = false)

        PushSubscription(topics, prefix = "").sync(following = true, notificationsAllowed = true)

        assertTrue(topics.calls.isEmpty())
    }

    /** The test build has no google-services.json, so this is the real "no project" case. */
    @Test
    fun theRealSubscriberSaysItIsUnavailableAndIsHarmlessWithoutAProject() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val real = FirebaseTopicSubscriber(context)

        assertFalse(real.available)
        PushSubscription(real, prefix = "", SharedPreferencesJoinedMemory(context)).sync(following = true, notificationsAllowed = true)
        PushSubscription(real, prefix = "", SharedPreferencesJoinedMemory(context)).sync(following = false, notificationsAllowed = true)
    }

    @Test
    fun theMemoryOnThePhoneKeepsWhatWasJoinedAcrossStarts() {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("push", Context.MODE_PRIVATE).edit().clear().commit()
        assertFalse("a fresh install has joined nothing", SharedPreferencesJoinedMemory(context).joined)

        SharedPreferencesJoinedMemory(context).joined = true
        assertTrue(SharedPreferencesJoinedMemory(context).joined)

        SharedPreferencesJoinedMemory(context).joined = false
        assertFalse(SharedPreferencesJoinedMemory(context).joined)
    }

    /** An install from before #171 joined at every start and wrote nothing down: it is looked at once, and leaves if it follows nothing. */
    @Test
    fun anUpdatedInstallThatNeverWroteItDownIsTreatedAsJoinedSoItLeavesWhenItFollowsNothing() {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("push", Context.MODE_PRIVATE).edit().clear().commit()
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.firstInstallTime = 1_000
        info.lastUpdateTime = 2_000
        shadowOf(context.packageManager).installPackage(info)
        val topics = FakeTopics()

        PushSubscription(topics, prefix = "", SharedPreferencesJoinedMemory(context)).sync(following = false, notificationsAllowed = true)

        assertEquals(listOf("leave all", "leave events"), topics.calls)
        assertFalse("and it has now been written down", SharedPreferencesJoinedMemory(context).joined)
    }
}
