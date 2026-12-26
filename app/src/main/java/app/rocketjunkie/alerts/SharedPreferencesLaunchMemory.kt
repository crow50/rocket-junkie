package app.rocketjunkie.alerts

import android.content.Context
import java.time.Instant
import org.json.JSONObject

/** Keeps the last update seen for each Launch in the app's private storage. */
class SharedPreferencesLaunchMemory(context: Context, name: String = "launch_memory") : LaunchMemory {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun lastKnown(launchId: String): LaunchUpdate? {
        val json = JSONObject(prefs.getString(launchId, null) ?: return null)
        return LaunchUpdate(
            launchId = launchId,
            name = json.getString("name"),
            status = json.getString("status"),
            targetTime = json.optString("targetTime").takeIf { it.isNotEmpty() }?.let(Instant::parse),
            targetTimePrecision = json.optString("targetTimePrecision").takeIf { it.isNotEmpty() },
            noun = json.optString("noun").takeIf { it.isNotEmpty() },
        )
    }

    override fun remember(update: LaunchUpdate) {
        val json = JSONObject()
            .put("name", update.name)
            .put("status", update.status)
            .put("targetTime", update.targetTime?.toString() ?: "")
            .put("targetTimePrecision", update.targetTimePrecision ?: "")
            .put("noun", update.noun ?: "")
        prefs.edit().putString(update.launchId, json.toString()).apply()
    }

    override fun rememberedIds(): Set<String> = prefs.all.keys.toSet()

    override fun forget(launchId: String) {
        prefs.edit().remove(launchId).apply()
    }
}
