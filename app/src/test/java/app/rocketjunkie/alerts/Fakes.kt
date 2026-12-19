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

/** Which Streams were told of, in memory. */
class InMemoryStreamLedger : StreamLedger {
    private val told = mutableMapOf<String, Set<String>>()
    private val open = mutableMapOf<String, Set<String>>()
    override fun told(launchId: String) = told[launchId].orEmpty()
    override fun open(launchId: String) = open[launchId].orEmpty()
    override fun save(launchId: String, told: Set<String>, open: Set<String>) {
        this.told[launchId] = told
        this.open[launchId] = open
    }
}

/** The Streams the read API would give for each Launch; null for one that cannot be read. */
class FakeStreams : StreamsOfLaunch {
    val byLaunch = mutableMapOf<String, List<app.rocketjunkie.launchpage.ApiStream>?>()
    var reads = 0
    override fun streamsOf(launchId: String): List<app.rocketjunkie.launchpage.ApiStream>? {
        reads++
        return byLaunch[launchId]
    }
}

fun apiStream(
    id: String,
    live: Boolean = false,
    hidden: Boolean = false,
    playbackKind: String? = "youtube",
    title: String? = "SpaceX webcast",
    derived: Boolean = false,
) = app.rocketjunkie.launchpage.ApiStream(
    id = id,
    url = "https://www.youtube.com/watch?v=abcdefghijk",
    title = title,
    publisher = "SpaceX",
    language = "English",
    playbackKind = playbackKind,
    hidden = hidden,
    live = live,
    provenance = app.rocketjunkie.launchpage.Provenance(
        if (derived) app.rocketjunkie.launchpage.ProvenanceClass.DERIVED else app.rocketjunkie.launchpage.ProvenanceClass.ASSERTED,
        "Launch Library 2", null, null, null, null, emptyList(),
    ),
)
