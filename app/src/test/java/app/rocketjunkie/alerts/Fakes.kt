package app.rocketjunkie.alerts

/** Records what would be on the phone: reminders still pending, and alerts already shown. */
class FakeAlertScheduler : AlertScheduler {
    private val pending = mutableMapOf<String, Set<Reminder>>()
    val posted = mutableListOf<ChangeAlert>()

    fun pendingReminders(launchId: String): Set<Reminder> = pending[launchId].orEmpty()

    override fun replaceReminders(launchId: String, reminders: Set<Reminder>) {
        pending[launchId] = reminders
    }

    override fun post(alert: ChangeAlert) {
        posted += alert
    }
}

class FakeFollows(vararg followed: String) : Follows {
    val ids = followed.toMutableSet()
    override fun isFollowed(launchId: String) = launchId in ids
}

class InMemoryLaunchMemory : LaunchMemory {
    private val known = mutableMapOf<String, LaunchUpdate>()
    override fun lastKnown(launchId: String) = known[launchId]
    override fun remember(update: LaunchUpdate) {
        known[update.launchId] = update
    }
    override fun rememberedIds(): Set<String> = known.keys.toSet()
    override fun forget(launchId: String) {
        known.remove(launchId)
    }
}

/** Permission to set exact alarms that a test gives or takes away. */
class FakeExactAlarmSetup(var allowed: Boolean = false) : ExactAlarmSetup {
    override var promptDismissed = false
    override fun canSetExactAlarms() = allowed
    override fun settingsIntent(): android.content.Intent =
        android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
}
