package app.rocketjunkie.follow

import android.content.Context
import app.rocketjunkie.alerts.Follows
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.visibility.Visibility
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How a Launch came to be followed: the user said so, or its Visibility did. */
enum class FollowSource { Manual, Auto }

/**
 * What the device remembers about the user and one Launch. An unfollow is kept as [dismissed] rather
 * than forgotten, so the rule that follows Launches whose Visibility is Likely or Possible does not follow it again.
 */
data class FollowRecord(val source: FollowSource, val dismissed: Boolean = false) {
    val following: Boolean get() = !dismissed
}

/**
 * Whether a Launch should be followed for the user now. Only a Launch the user has not decided
 * about is ever auto-followed, and only if it is Likely or Possible to be seen; [visibility] is
 * null for a Launch with none (Date TBD, Time TBD, no Home, no pad position).
 */
fun shouldAutoFollow(visibility: Visibility?, record: FollowRecord?): Boolean =
    record == null && (visibility == Visibility.Likely || visibility == Visibility.Possible)

/** Where the Follows are kept between runs. */
interface FollowPersistence {
    fun load(): Map<String, FollowRecord>

    fun save(records: Map<String, FollowRecord>)
}

/** Follows that last only as long as the process, for a screen or test that needs no storage. */
class InMemoryFollowPersistence : FollowPersistence {
    private var saved = emptyMap<String, FollowRecord>()

    override fun load() = saved

    override fun save(records: Map<String, FollowRecord>) {
        saved = records
    }
}

/**
 * The Launches the user follows, kept only on this device (a Follow is an opt-in to alerts, and
 * nothing about it goes to our server). Also what the alerts ask whether a Launch is followed.
 */
class FollowStore(
    private val persistence: FollowPersistence,
    /** Told that a Follow changed, never which Launch ([UsageEvent]); a no-op unless the app wires it. */
    private val onEvent: (UsageEvent) -> Unit = {},
) : Follows {
    private val lock = Any()
    private var records: Map<String, FollowRecord> = persistence.load()
    private val _followed = MutableStateFlow(followedIn(records))

    /** The ids of the followed Launches. */
    val followed: StateFlow<Set<String>> = _followed.asStateFlow()

    override fun isFollowed(launchId: String): Boolean = synchronized(lock) { records[launchId]?.following == true }

    /**
     * The next try of a scrubbed Launch is followed as the scrubbed one was (#102), once: if the user already decided about it
     * (followed it, unfollowed it, dismissed it) nothing changes. A scrubbed Launch the user unfollowed or dismissed does not carry.
     */
    override fun carryOver(from: String, to: String): Boolean {
        var carried = false
        change { current ->
            val previous = current[from]
            if (previous?.following != true || to in current) {
                current
            } else {
                carried = true
                current + (to to FollowRecord(previous.source))
            }
        }
        return carried
    }

    /** Follows by hand. A Launch the user had unfollowed is followed again. */
    fun follow(launchId: String) = change(UsageEvent.Followed) { it + (launchId to FollowRecord(FollowSource.Manual)) }

    /** Follows by hand when [following] is true, otherwise unfollows. */
    fun set(launchId: String, following: Boolean) = if (following) follow(launchId) else unfollow(launchId)

    /** Unfollows, and remembers it, so the Launch is not followed again by itself. */
    fun unfollow(launchId: String) = change(UsageEvent.Unfollowed) { current ->
        val record = current[launchId] ?: return@change current
        current + (launchId to record.copy(dismissed = true))
    }

    /**
     * Follows each Launch that [visibilities] (null for none) says is Likely or Possible and the
     * user has not decided about. Never unfollows. Returns the ids it newly followed.
     */
    fun autoFollow(visibilities: Map<String, Visibility?>): Set<String> {
        var newlyFollowed = emptySet<String>()
        change { current ->
            val chosen = visibilities.filter { (id, visibility) -> shouldAutoFollow(visibility, current[id]) }.keys
            newlyFollowed = chosen
            current + chosen.associateWith { FollowRecord(FollowSource.Auto) }
        }
        if (newlyFollowed.isNotEmpty()) {
            onEvent(UsageEvent.AutoFollowed)
            onEvent(if (newlyFollowed.size <= 3) UsageEvent.AutoFollowedFew else UsageEvent.AutoFollowedMany)
        }
        return newlyFollowed
    }

    private fun change(event: UsageEvent? = null, edit: (Map<String, FollowRecord>) -> Map<String, FollowRecord>): Unit = synchronized(lock) {
        val updated = edit(records)
        if (updated == records) return
        persistence.save(updated)
        records = updated
        _followed.value = followedIn(updated)
        if (event != null) onEvent(event)
    }

    private fun followedIn(records: Map<String, FollowRecord>): Set<String> =
        records.filterValues { it.following }.keys
}

/** Keeps the Follows in the app's private preferences, which are excluded from backup. */
class SharedPreferencesFollowPersistence(context: Context) : FollowPersistence {
    private val prefs = context.getSharedPreferences("follows", Context.MODE_PRIVATE)

    override fun load(): Map<String, FollowRecord> = prefs.all.mapNotNull { (id, value) ->
        val (source, dismissed) = (value as? String)?.split(':', limit = 2)?.takeIf { it.size == 2 } ?: return@mapNotNull null
        val followSource = FollowSource.entries.firstOrNull { it.name == source } ?: return@mapNotNull null
        id to FollowRecord(followSource, dismissed == "dismissed")
    }.toMap()

    override fun save(records: Map<String, FollowRecord>) {
        val edit = prefs.edit().clear()
        records.forEach { (id, record) ->
            edit.putString(id, "${record.source.name}:${if (record.dismissed) "dismissed" else "following"}")
        }
        edit.apply()
    }
}
