package app.rocketjunkie.push

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: which topics the phone joins, and that nothing breaks while there is no Firebase project
 * (app/google-services.json is the owner's, issue #17). Observed through a fake [TopicSubscriber].
 */
@RunWith(RobolectricTestRunner::class)
class PushSubscriptionTest {
    private class FakeTopics(override val available: Boolean = true) : TopicSubscriber {
        val joined = mutableListOf<String>()
        override fun subscribe(topic: String) {
            joined += topic
        }
    }

    @Test
    fun joinsTheAllTopicWhenFirebaseIsThere() {
        val topics = FakeTopics()

        PushSubscription(topics, prefix = "").start()

        assertEquals(listOf("all", "events"), topics.joined)
    }

    @Test
    fun puttingThePrefixOnItLikeTheBackendDoes() {
        val topics = FakeTopics()

        PushSubscription(topics, prefix = "test-").start()

        assertEquals(listOf("test-all", "test-events"), topics.joined)
    }

    @Test
    fun doesNothingWhileThereIsNoFirebaseProject() {
        val topics = FakeTopics(available = false)

        PushSubscription(topics, prefix = "").start()

        assertTrue(topics.joined.isEmpty())
    }

    /** The test build has no google-services.json, so this is the real "no project" case. */
    @Test
    fun theRealSubscriberSaysItIsUnavailableAndIsHarmlessWithoutAProject() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val real = FirebaseTopicSubscriber(context)

        assertFalse(real.available)
        PushSubscription(real, prefix = "").start()
    }
}
