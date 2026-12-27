package app.rocketjunkie.telemetry

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import io.sentry.ITransportFactory
import io.sentry.KeyValueCollectionBehavior
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import io.sentry.android.core.SentryAndroidOptions
import io.sentry.protocol.App
import io.sentry.protocol.Device
import io.sentry.protocol.Message
import io.sentry.protocol.OperatingSystem
import io.sentry.protocol.SentryException
import io.sentry.protocol.SentryRuntime
import io.sentry.protocol.SentryStackFrame
import java.time.Duration

/**
 * Crash reports and a few usage events (docs/error-reporting.md): off until the user turns them on, kept only
 * on this phone, and sent only to the owner's own GlitchTip. What a report holds is fixed by [scrubEvent] and
 * [configureReporting].
 */
class ErrorReportsStore(context: Context) {
    private val prefs = context.getSharedPreferences("error_reports", Context.MODE_PRIVATE)

    /** Never on by default: only a choice the user made. */
    fun enabled(): Boolean = prefs.getBoolean(ENABLED, false)

    fun save(enabled: Boolean) {
        prefs.edit().putBoolean(ENABLED, enabled).apply()
    }

    private companion object {
        const val ENABLED = "enabled"
    }
}

/**
 * What the app counts besides crashes. A closed list: an event is one of these names and nothing else, with no
 * Launch, ID, place or time attached, so it can say that something happened but never to whom or where.
 * [scrubEvent] drops any message that is not one of these.
 *
 * Every event goes to Umami ([UmamiReporter]). Only the ones with [toGlitchTip] also go to GlitchTip, which is an
 * error tracker and keeps each one: the reminder counts, which are few and answer a question about delivery.
 * An event with a [page] is a page view in Umami (a screen), not a named event.
 */
enum class UsageEvent(val eventName: String, val toGlitchTip: Boolean = false, val page: String? = null) {
    /** A reminder went off within a minute of its time. The count that makes the late ones mean something. */
    ReminderOnTime("reminder_on_time", toGlitchTip = true),
    ReminderLate1To5Min("reminder_late_1_to_5_min", toGlitchTip = true),
    ReminderLate5To30Min("reminder_late_5_to_30_min", toGlitchTip = true),
    ReminderLateOver30Min("reminder_late_over_30_min", toGlitchTip = true),

    /**
     * A session began (#84, [AppSessions]): the screen started in a process that had not shown one, or after the app was
     * out of sight for more than five minutes. A rotation or a quick return from another app is not one, and a
     * push that starts the process without a screen is not one.
     */
    AppOpened("app_opened"),

    /** The user has just turned the switch on, so this is the first event of a run of them. */
    ReportingTurnedOn("reporting_turned_on"),

    // The screens. Which Launch is never said, only which kind of screen.
    ScreenList("screen_list", page = "/list"),
    ScreenLaunchPage("screen_launch_page", page = "/launch"),
    ScreenEventPage("screen_event_page", page = "/event"),
    ScreenWatch("screen_watch", page = "/watch"),
    ScreenHomeSetup("screen_home_setup", page = "/home"),
    ScreenSettings("screen_settings", page = "/settings"),

    /** A tap on an alert opened a Launch's page. */
    AlertOpened("alert_opened"),

    /** A tap on a "Stream is live" alert opened the Stream. */
    StreamAlertOpened("stream_alert_opened"),

    // Streams (#82). `screen_watch` only says the Watch screen was shown, not that anything played, so a start is
    // counted where it happens, in one of two kinds, with the two things that can go wrong after it. Never which
    // Launch, Stream, publisher or video.
    /** The in-app player was asked to play a Stream: a tap on the Watch panel or on another Stream, or a page opened already playing one. */
    StreamStartedInApp("stream_started_in_app"),

    /** A Stream was opened outside the app (the YouTube app or a browser): the Next up card, or a Stream the app cannot play itself. */
    StreamStartedExternal("stream_started_external"),

    /** The in-app player reported that it cannot play the Stream, so the panel offers "Open in YouTube". */
    StreamFailed("stream_failed"),

    /** "Open in YouTube" was tapped under the player or on the failure message. */
    StreamOpenInYouTube("stream_open_in_youtube"),
    ThemeChanged("theme_changed"),

    /** A Launch was followed by hand, followed by itself (Likely or Possible), or unfollowed. Never which Launch. */
    Followed("followed"),
    AutoFollowed("auto_followed"),

    /** How many a round of auto-following followed, in buckets (#89), so the rule's effect can be judged. Never which Launches. */
    AutoFollowedFew("auto_followed_1_to_3"),
    AutoFollowedMany("auto_followed_4_or_more"),
    Unfollowed("unfollowed"),

    /** Home was set or cleared. Never where. */
    HomeSet("home_set"),
    HomeCleared("home_cleared"),

    // Outcomes (#87): does it work, and what do people meet. Fixed names, never a Launch, Stream, place or time.
    /** The system asked to allow notifications, and this was the answer. */
    NotificationsAllowed("notifications_allowed"),
    NotificationsDenied("notifications_denied"),

    /** The user turned on exact alarms, so reminders are no longer late by default. */
    ExactAlarmsTurnedOn("exact_alarms_turned_on"),

    /**
     * How Home was set, besides [HomeSet]: typed, or from the phone's location with how long the wait was
     * (#92). Never where.
     */
    HomeSetTyped("home_set_typed"),
    HomeSetPhoneUnder5s("home_set_phone_under_5s"),
    HomeSetPhone5To15s("home_set_phone_5_to_15s"),
    HomeSetPhone15To30s("home_set_phone_15_to_30s"),
    HomeSetPhoneOver30s("home_set_phone_over_30s"),

    /** What the user met on the list: no connection, a failed refresh or error screen, or the stale-data warning. Counted when it appears. */
    ListOffline("list_offline"),
    ListFailed("list_failed"),
    ListStale("list_stale"),

    /** A push data message about a Launch arrived and was readable. The other half of "did my alert come". */
    PushReceived("push_received"),

    // Where people look.
    /** "Why am I seeing this?" (the Provenance sheet) was opened. */
    ProvenanceSheetOpened("provenance_sheet_opened"),

    /** The Visibility explanation was opened. */
    VisibilitySheetOpened("visibility_sheet_opened"),

    /** The answers to "Did you see it?". */
    SightingSaw("sighting_saw"),
    SightingDidNotSee("sighting_did_not_see"),
    SightingSkipped("sighting_skipped"),
    ;

    companion object {
        fun named(name: String?): UsageEvent? = entries.firstOrNull { it.eventName == name }

        /** How a wait of [wait] for the phone's location, ending in a Home, is counted. */
        fun forPhoneLocationWait(wait: Duration): UsageEvent = when {
            wait < Duration.ofSeconds(5) -> HomeSetPhoneUnder5s
            wait < Duration.ofSeconds(15) -> HomeSetPhone5To15s
            wait < Duration.ofSeconds(30) -> HomeSetPhone15To30s
            else -> HomeSetPhoneOver30s
        }

        /** How a reminder that arrived [lateness] after its time is counted. Early (a clock change) counts as on time. */
        fun forReminder(lateness: Duration): UsageEvent = when {
            lateness < Duration.ofMinutes(1) -> ReminderOnTime
            lateness < Duration.ofMinutes(5) -> ReminderLate1To5Min
            lateness < Duration.ofMinutes(30) -> ReminderLate5To30Min
            else -> ReminderLateOver30Min
        }
    }
}

/**
 * Where a screen counts a [UsageEvent] that only it can see, such as a stream starting. [app.rocketjunkie.MainActivity]
 * provides the real one (which counts only if the user opted in); a screen drawn without it, as in a test, counts nothing.
 */
val LocalUsage = staticCompositionLocalOf<(UsageEvent) -> Unit> { {} }

/** Counts [event] when this enters the screen, once however often it is redrawn or turned (a sheet that was opened). */
@Composable
fun CountOnce(event: UsageEvent) {
    val usage = LocalUsage.current
    var counted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!counted) {
            counted = true
            usage(event)
        }
    }
}

/** Starts and stops the thing that sends reports. A fake in tests, [SentryReporter] in the app. */
interface Reporter {
    fun start()

    fun stop()

    /** Counts one [UsageEvent]. Only called while reporting is on. */
    fun record(event: UsageEvent)
}

/** Sends to each of [reporters]: GlitchTip for crashes and the reminder counts, Umami for the rest. */
class CompositeReporter(private val reporters: List<Reporter>) : Reporter {
    override fun start() = reporters.forEach { it.start() }

    override fun stop() = reporters.forEach { it.stop() }

    override fun record(event: UsageEvent) = reporters.forEach { it.record(event) }
}

/**
 * The user's choice, and what it does. [available] is false in a build with no DSN and no Umami address:
 * nothing is ever started and the app shows no control.
 */
class ErrorReporting(
    private val store: ErrorReportsStore,
    private val reporter: Reporter,
    val available: Boolean,
) {
    /** Whether reports are on now: opted in, in a build that can send them. */
    val enabled: Boolean get() = available && store.enabled()

    /** Called as the app starts: reports run only for someone who already opted in. */
    fun start() {
        if (enabled) reporter.start()
    }

    /** Counts a usage event, if the user opted in. Otherwise nothing happens: nothing is queued for later. */
    fun record(event: UsageEvent) {
        if (enabled) reporter.record(event)
    }

    /** The user's choice from the control. Turning off stops the SDK at once; nothing queued is sent later. */
    fun setEnabled(on: Boolean) {
        if (!available) return
        store.save(on)
        if (on) reporter.start() else reporter.stop()
    }
}

/** The Sentry SDK, started only through [ErrorReporting]. */
class SentryReporter(
    private val context: Context,
    private val dsn: String,
    private val release: String,
    private val environment: String,
) : Reporter {
    override fun start() {
        SentryAndroid.init(context) { options -> configureReporting(options, dsn, release, environment) }
    }

    override fun stop() {
        Sentry.close()
    }

    override fun record(event: UsageEvent) {
        if (!event.toGlitchTip || !Sentry.isEnabled()) return
        Sentry.captureEvent(
            SentryEvent().apply {
                level = SentryLevel.INFO
                message = Message().apply { formatted = event.eventName }
            },
        )
    }
}

/**
 * Everything the SDK may do. It is an allow-list in spirit: each automatic collector is named and turned off,
 * and [scrubEvent] then removes what the ones left on add. Public so a test can run the real SDK with it.
 * [transport] is for tests only, to see what would be sent.
 */
fun configureReporting(
    options: SentryAndroidOptions,
    dsn: String,
    release: String,
    environment: String,
    transport: ITransportFactory? = null,
) {
    options.dsn = dsn
    options.release = release
    options.environment = environment
    // No user, IP address, device name or device id from the SDK. The old `isSendDefaultPii = false` is
    // deprecated (removed in SDK 9) and `dataCollection` replaces it, but it is not a drop-in: as soon as any
    // one option is set, every category left unset falls back to collecting. So each one is set off by name.
    options.dataCollection.apply {
        userInfo = false
        cookies = KeyValueCollectionBehavior.off()
        urlQueryParams = KeyValueCollectionBehavior.off()
        httpHeaders.request = KeyValueCollectionBehavior.off()
        httpHeaders.response = KeyValueCollectionBehavior.off()
        httpBodies = emptySet()
        databaseQueryData = false
        filePaths = false
        graphql.document = false
        graphql.variables = false
    }
    options.isEnableAutoSessionTracking = false // sessions carry a device id
    options.isSendClientReports = false
    options.isSendModules = false
    options.isAttachThreads = false
    options.isAttachScreenshot = false
    options.isAttachViewHierarchy = false
    options.isEnableUserInteractionBreadcrumbs = false
    options.isEnableUserInteractionTracing = false
    options.isEnableActivityLifecycleBreadcrumbs = false
    options.isEnableAppLifecycleBreadcrumbs = false
    options.isEnableSystemEventBreadcrumbs = false
    options.isEnableNetworkEventBreadcrumbs = false
    options.isEnableAppComponentBreadcrumbs = false
    options.isEnableAnrWarningBreadcrumbs = false
    options.isEnableScopeSync = false
    options.isEnableNdk = false
    options.isCollectAdditionalContext = false
    options.isCollectExternalStorageContext = false
    // Crashes only: no hangs (ANR) or native tombstones, and nothing about performance.
    options.isAnrEnabled = false
    options.isTombstoneEnabled = false
    options.tracesSampleRate = null
    options.isEnableAutoActivityLifecycleTracing = false
    options.isEnableFramesTracking = false
    options.isEnableTimeToFullDisplayTracing = false
    options.isEnableSpotlight = false
    options.maxBreadcrumbs = 0
    options.beforeBreadcrumb = SentryOptions.BeforeBreadcrumbCallback { _, _ -> null }
    options.beforeSend = SentryOptions.BeforeSendCallback { event, _ -> scrubEvent(event) }
    if (transport != null) options.setTransportFactory(transport)
}

/**
 * What may leave the phone about a crash: the exception's class and where in the code it happened, the app's
 * version, and the phone's model and Android version. A usage event keeps its fixed name, the app version and
 * the Android version, and no phone model. The rest is removed after the SDK has added its own, so an SDK
 * update that collects more cannot widen what is sent.
 *
 * Exception messages go too: the code can put what it was given into one (a number that would not parse
 * quotes the text typed, which for Home is where the user lives).
 */
fun scrubEvent(event: SentryEvent): SentryEvent {
    event.user = null
    event.request = null
    event.breadcrumbs = null
    event.tags = null
    event.setExtras(null)
    event.serverName = null
    event.transaction = null
    // Only a usage event keeps a message, and only one of ours; a crash never does.
    val usage = if (event.throwable == null && event.exceptions.isNullOrEmpty()) UsageEvent.named(event.message?.formatted) else null
    event.message = usage?.let { Message().apply { formatted = it.eventName } }
    event.threads = null
    event.logger = null
    event.setModules(null)

    event.exceptions?.forEach { exception: SentryException ->
        exception.value = null
        exception.threadId = null
        exception.mechanism?.let {
            it.data = null
            it.meta = null
            it.description = null
            it.helpLink = null
        }
        exception.stacktrace?.frames?.forEach { frame: SentryStackFrame ->
            frame.vars = null
            frame.absPath = null
            frame.preContext = null
            frame.postContext = null
            frame.contextLine = null
            frame.`package` = null
        }
    }

    // Contexts is an allow-list: the SDK fills in much more (battery, storage, locale, time zone, boot time,
    // the permissions the app holds, a device id and name with PII on).
    val contexts = event.contexts
    val app = contexts.app
    val device = contexts.device
    val os = contexts.operatingSystem
    val runtime = contexts.runtime
    contexts.clear()
    app?.let {
        contexts.setApp(
            App().apply {
                appIdentifier = it.appIdentifier
                appName = it.appName
                appVersion = it.appVersion
                appBuild = it.appBuild
                buildType = it.buildType
            },
        )
    }
    // A usage event is about the app, not the phone: the model is kept for crashes only.
    device?.takeIf { usage == null }?.let {
        contexts.setDevice(
            // No `modelId`: it is a build id of the firmware, which the sheet's "model" does not say (#96).
            Device().apply {
                manufacturer = it.manufacturer
                brand = it.brand
                family = it.family
                model = it.model
                archs = it.archs
                isSimulator = it.isSimulator
            },
        )
    }
    os?.let {
        contexts.setOperatingSystem(
            // No `build`: it is the full firmware build string, more than the sheet's "Android version" says (#96).
            OperatingSystem().apply {
                name = it.name
                version = it.version
            },
        )
    }
    runtime?.let {
        contexts.setRuntime(
            SentryRuntime().apply {
                name = it.name
                version = it.version
            },
        )
    }
    return event
}
