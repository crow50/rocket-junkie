package app.rocketjunkie.push

import android.content.Context
import android.content.pm.PackageManager
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging

/** Joins and leaves topics. The real one is Firebase; a test swaps in a fake. */
interface TopicSubscriber {
    /** False while the app has no Firebase project (no app/google-services.json at build time). */
    val available: Boolean

    fun subscribe(topic: String)

    fun unsubscribe(topic: String)
}

/** Whether this phone has joined the topics, kept on the phone so a fresh install never has to ask Firebase. */
interface JoinedMemory {
    var joined: Boolean
}

class InMemoryJoinedMemory(override var joined: Boolean = false) : JoinedMemory

/**
 * Which topics the phone is on (#171). It joins `all`, which every Launch's message is published to, with the
 * build's topic prefix (the backend's PUSH_TOPIC_PREFIX), and `events`, which every Event's message goes to.
 * Per-Pad and per-agency topics (docs/push.md) are for choosing a Pad or an agency later.
 *
 * Joining is what makes Firebase create an installation ID and a push token and register them with Google, so
 * the phone does it only once the person has something to be alerted about: it follows a Launch or an Event and
 * notifications are allowed. A phone that follows nothing makes no Firebase call at all.
 */
class PushSubscription(
    private val topics: TopicSubscriber,
    private val prefix: String,
    private val memory: JoinedMemory = InMemoryJoinedMemory(),
) {
    private val all get() = "${prefix}all"

    // Event changes (#116) are published to this one topic; which Events matter is the phone's Follows.
    private val events get() = "${prefix}events"

    /**
     * Brings the topics in step with what the person has chosen. Safe to call whenever either input may have
     * changed, and at every start: joining a topic already joined changes nothing, and with nothing to join or
     * leave it does not touch Firebase.
     *
     * @param following the person follows at least one Launch or Event.
     * @param notificationsAllowed the phone will show notifications from this app.
     */
    fun sync(following: Boolean, notificationsAllowed: Boolean) {
        if (!topics.available) return
        val wanted = following && notificationsAllowed
        if (wanted == memory.joined) return
        if (wanted) {
            topics.subscribe(all)
            topics.subscribe(events)
        } else {
            topics.unsubscribe(all)
            topics.unsubscribe(events)
        }
        memory.joined = wanted
    }
}

/**
 * [JoinedMemory] in the app's own preferences. An install from before #171 joined at every start and never
 * wrote this down, so for it, an updated install, "not written" means it may be on the topics and must be
 * looked at once; a fresh install is known not to be.
 */
class SharedPreferencesJoinedMemory(private val context: Context) : JoinedMemory {
    private val prefs = context.getSharedPreferences("push", Context.MODE_PRIVATE)

    override var joined: Boolean
        get() = if (prefs.contains(JOINED)) prefs.getBoolean(JOINED, false) else wasInstalledBefore()
        set(value) = prefs.edit().putBoolean(JOINED, value).apply()

    /** An install that has been updated at least once may be one that joined at start, before this rule. */
    private fun wasInstalledBefore(): Boolean = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.lastUpdateTime != info.firstInstallTime
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private companion object {
        const val JOINED = "joined"
    }
}

/** Firebase's topics. Without a Firebase project it reports itself unavailable instead of failing. */
class FirebaseTopicSubscriber(private val context: Context) : TopicSubscriber {
    override val available: Boolean get() = FirebaseApp.getApps(context).isNotEmpty()

    override fun subscribe(topic: String) {
        FirebaseMessaging.getInstance().subscribeToTopic(topic)
    }

    override fun unsubscribe(topic: String) {
        FirebaseMessaging.getInstance().unsubscribeFromTopic(topic)
    }
}
