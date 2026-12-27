package app.rocketjunkie.watch

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the person chose when told that watching in the app loads YouTube's player (#172). */
enum class WatchChoice {
    /** "Watch here": videos play in the app, and the notice is not shown again. */
    WATCH_HERE,

    /** "Open in YouTube instead": every video opens outside the app, and the notice is not shown again. */
    OPEN_IN_YOUTUBE,
}

/** What asking to watch an embeddable video does now. */
enum class WatchDecision {
    /** Show the notice first: nothing has been chosen. */
    ASK,

    PLAY_HERE,

    /** Open it outside the app, as the person chose. */
    OPEN_IN_YOUTUBE,
}

/** Where the answer is kept: on this phone only. */
interface WatchChoicePersistence {
    fun load(): WatchChoice?

    fun save(choice: WatchChoice?)
}

class InMemoryWatchChoicePersistence(private var choice: WatchChoice? = null) : WatchChoicePersistence {
    override fun load() = choice

    override fun save(choice: WatchChoice?) {
        this.choice = choice
    }
}

class SharedPreferencesWatchChoice(context: Context) : WatchChoicePersistence {
    private val prefs = context.getSharedPreferences("watch", Context.MODE_PRIVATE)

    override fun load(): WatchChoice? = prefs.getString(KEY, null)?.let { name -> WatchChoice.entries.firstOrNull { it.name == name } }

    override fun save(choice: WatchChoice?) {
        prefs.edit().apply { if (choice == null) remove(KEY) else putString(KEY, choice.name) }.apply()
    }

    private companion object {
        const val KEY = "choice"
    }
}

/**
 * The answer to the notice before the first video (#172): "Watching loads YouTube's player. YouTube (Google) can see your IP
 * address and may store cookies on your phone." Asked once, kept on this phone only (nothing about it is sent to us or counted),
 * and forgotten from Settings so the notice can show again.
 */
class WatchChoices(private val persistence: WatchChoicePersistence) {
    private val _choice = MutableStateFlow(persistence.load())

    /** What was chosen, or null while the notice has not been answered. */
    val choice: StateFlow<WatchChoice?> = _choice.asStateFlow()

    fun decide(): WatchDecision = when (_choice.value) {
        null -> WatchDecision.ASK
        WatchChoice.WATCH_HERE -> WatchDecision.PLAY_HERE
        WatchChoice.OPEN_IN_YOUTUBE -> WatchDecision.OPEN_IN_YOUTUBE
    }

    fun answer(choice: WatchChoice) {
        persistence.save(choice)
        _choice.value = choice
    }

    /** So the notice shows again before the next video. */
    fun forget() {
        persistence.save(null)
        _choice.value = null
    }
}

/**
 * The answers screens read. The app provides the real one. Where nothing does (a test of a screen that is not about this) it is
 * already answered "Watch here", so a screen plays as it always did.
 */
val LocalWatchChoices = staticCompositionLocalOf { WatchChoices(InMemoryWatchChoicePersistence(WatchChoice.WATCH_HERE)) }
