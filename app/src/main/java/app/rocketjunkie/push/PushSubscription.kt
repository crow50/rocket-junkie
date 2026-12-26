package app.rocketjunkie.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging

/** Joins topics. The real one is Firebase; a test swaps in a fake. */
interface TopicSubscriber {
    /** False while the app has no Firebase project (no app/google-services.json at build time). */
    val available: Boolean

    fun subscribe(topic: String)
}

/**
 * Which topics the phone is on. It joins `all`, which every Launch's message is published to, with the
 * build's topic prefix (the backend's PUSH_TOPIC_PREFIX), and `events`, which every Event's message goes to. Per-Pad and per-agency topics (docs/push.md)
 * are for choosing a Pad or an agency later.
 */
class PushSubscription(private val topics: TopicSubscriber, private val prefix: String) {
    /** Safe to call on every start: joining a topic already joined changes nothing. */
    fun start() {
        if (!topics.available) return
        topics.subscribe("${prefix}all")
        // Event changes (#116) are published to this one topic; which Events matter is the phone's Follows.
        topics.subscribe("${prefix}events")
    }
}

/** Firebase's topics. Without a Firebase project it reports itself unavailable instead of failing. */
class FirebaseTopicSubscriber(private val context: Context) : TopicSubscriber {
    override val available: Boolean get() = FirebaseApp.getApps(context).isNotEmpty()

    override fun subscribe(topic: String) {
        FirebaseMessaging.getInstance().subscribeToTopic(topic)
    }
}
