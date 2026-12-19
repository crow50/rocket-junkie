package app.rocketjunkie.alerts

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps which Streams were told of in the app's private storage (excluded from backup): public ids
 * only. Only the [keep] most recently changed Launches stay, so it cannot grow without end.
 */
class SharedPreferencesStreamLedger(context: Context, private val keep: Int = 100) : StreamLedger {
    private val prefs = context.getSharedPreferences("stream_alerts", Context.MODE_PRIVATE)

    override fun told(launchId: String) = read(launchId)?.let { strings(it.optJSONArray("told")) }.orEmpty()

    override fun open(launchId: String) = read(launchId)?.let { strings(it.optJSONArray("open")) }.orEmpty()

    override fun save(launchId: String, told: Set<String>, open: Set<String>) {
        val edit = prefs.edit()
        val order = prefs.getLong(ORDER, 0L) + 1L
        val json = JSONObject().put("told", JSONArray(told.toList())).put("open", JSONArray(open.toList())).put("n", order)
        edit.putLong(ORDER, order).putString(launchId, json.toString())
        val others = prefs.all.keys.filter { it != launchId && it != ORDER }
        others.sortedByDescending { read(it)?.optLong("n") ?: 0L }.drop(keep - 1).forEach(edit::remove)
        edit.apply()
    }

    private fun read(launchId: String): JSONObject? = prefs.getString(launchId, null)?.let(::JSONObject)

    private fun strings(array: JSONArray?): Set<String> =
        if (array == null) emptySet() else (0 until array.length()).mapTo(HashSet()) { array.getString(it) }

    private companion object {
        const val ORDER = "#order"
    }
}
