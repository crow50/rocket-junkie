package app.rocketjunkie.watch

import android.os.LocaleList
import java.util.Locale

/**
 * Puts the phone's language first among a Launch's Streams (#7). The API ranks Streams for everyone;
 * its copies are shared by every phone and the language never leaves this one, so the phone reorders.
 *
 * Groups, in order: Streams in the phone's first language, then its second, and so on; then Streams
 * with no language given; then all the rest (including a language name no device language matches).
 * Inside a group the API's order is kept.
 */
object StreamLanguage {
    /** The device's preferred languages, in order. Read here and never sent anywhere. */
    fun phoneLanguages(): List<Locale> = try {
        val list = LocaleList.getAdjustedDefault()
        List(list.size()) { list[it] }
    } catch (e: RuntimeException) {
        // Plain JVM unit tests have only a stub of Android's LocaleList.
        listOf(Locale.getDefault())
    }

    /** [items] with the phone's languages first. [languageOf] gives LL2's English language name ("English", "French"). */
    fun <T> order(items: List<T>, phone: List<Locale> = phoneLanguages(), languageOf: (T) -> String?): List<T> {
        val names = phone.map { it.getDisplayLanguage(Locale.ENGLISH).trim() }
        // sortedBy is stable, which keeps the API's order inside each group.
        return items.sortedBy { item ->
            val language = languageOf(item)?.trim().orEmpty()
            when {
                language.isEmpty() -> names.size
                else -> names.indexOfFirst { it.isNotEmpty() && it.equals(language, ignoreCase = true) }
                    .let { if (it >= 0) it else names.size + 1 }
            }
        }
    }
}
