package app.rocketjunkie.events

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The kinds of Event the list can be filtered by (#200): a few plain names over Launch Library 2's many type names, so the sheet stays
 * short and a type the app has not seen lands in [OTHER] instead of needing a release.
 */
enum class EventKind {
    SPACEWALK,
    DOCKING,
    LANDING,
    PRESS,
    TEST,
    OTHER,
    ;

    companion object {
        /**
         * What the list shows until the person chooses: every kind but press events. They are one tick away in the sheet, but a first view is
         * not narrowed by anything the person did not choose (EJ, 27 Dec).
         */
        val DEFAULT: Set<EventKind> = entries.toSet() - PRESS

        fun of(event: ApiEvent): EventKind {
            if (event.group == EventGroup.PRESS) return PRESS
            val t = event.typeName?.lowercase().orEmpty()
            return when {
                t == "eva" || "spacewalk" in t -> SPACEWALK
                "dock" in t || "berth" in t || "relocat" in t -> DOCKING
                "landing" in t || "splashdown" in t -> LANDING
                "press" in t || "conference" in t || "briefing" in t -> PRESS
                "test" in t || "static fire" in t || "rehearsal" in t || "rollout" in t -> TEST
                else -> OTHER
            }
        }
    }
}

/** Where the choice is kept between visits. */
interface EventKindPersistence {
    fun load(): Set<EventKind>?

    fun save(kinds: Set<EventKind>)
}

class InMemoryEventKindPersistence(private var saved: Set<EventKind>? = null) : EventKindPersistence {
    override fun load() = saved

    override fun save(kinds: Set<EventKind>) {
        saved = kinds
    }
}

class SharedPreferencesEventKinds(context: Context) : EventKindPersistence {
    private val prefs = context.getSharedPreferences("event_kinds", Context.MODE_PRIVATE)

    override fun load(): Set<EventKind>? =
        prefs.getStringSet(KEY, null)?.mapNotNull { name -> EventKind.entries.firstOrNull { it.name == name } }?.toSet()?.takeIf { it.isNotEmpty() }

    override fun save(kinds: Set<EventKind>) {
        prefs.edit().putStringSet(KEY, kinds.map { it.name }.toSet()).apply()
    }

    private companion object {
        const val KEY = "kinds"
    }
}

/** The kinds of Event the list shows, as the person chose them (#200), kept on this phone. At least one is always on. */
class EventKindStore(private val persistence: EventKindPersistence = InMemoryEventKindPersistence()) {
    private val _kinds = MutableStateFlow(persistence.load() ?: EventKind.DEFAULT)
    val kinds: StateFlow<Set<EventKind>> = _kinds.asStateFlow()

    fun set(kinds: Set<EventKind>) {
        if (kinds.isEmpty()) return
        persistence.save(kinds)
        _kinds.value = kinds
    }
}
