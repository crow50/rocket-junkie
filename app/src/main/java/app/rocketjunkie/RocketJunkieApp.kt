package app.rocketjunkie

import android.app.Application
import android.os.SystemClock
import app.rocketjunkie.about.AppAbout
import app.rocketjunkie.about.HttpServerVersion
import app.rocketjunkie.ads.AdMobSource
import app.rocketjunkie.ads.AdsController
import app.rocketjunkie.ads.AdsRemovedStore
import app.rocketjunkie.ads.NativeAdSource
import app.rocketjunkie.ads.SharedPreferencesAdsRemoved
import app.rocketjunkie.alerts.AndroidExactAlarmSetup
import app.rocketjunkie.alerts.DetailStreamsOfLaunch
import app.rocketjunkie.alerts.LaunchAlerts
import app.rocketjunkie.alerts.NotificationAlertScheduler
import app.rocketjunkie.alerts.PushMessages
import app.rocketjunkie.alerts.QuietHoursGate
import app.rocketjunkie.alerts.QuietHoursStore
import app.rocketjunkie.alerts.SharedPreferencesQuietHoursStore
import app.rocketjunkie.alerts.SharedPreferencesLaunchMemory
import app.rocketjunkie.alerts.SharedPreferencesStreamLedger
import app.rocketjunkie.alerts.StreamAlerts
import app.rocketjunkie.events.DetailStreamsOfEvent
import app.rocketjunkie.events.EventAlerts
import app.rocketjunkie.events.EventSource
import app.rocketjunkie.events.EventsStore
import app.rocketjunkie.events.SharedPreferencesEventsCache
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.visibilityAtHome
import app.rocketjunkie.follow.SharedPreferencesFollowPersistence
import app.rocketjunkie.home.HomeStore
import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.HttpLaunchSource
import app.rocketjunkie.launchlist.LaunchListEnvironment
import app.rocketjunkie.launchlist.LaunchListJson
import app.rocketjunkie.launchlist.LaunchListSettingsStore
import app.rocketjunkie.launchlist.SharedPreferencesLaunchCache
import app.rocketjunkie.launchlist.TimelineSource
import app.rocketjunkie.launchpage.LaunchDetailJson
import app.rocketjunkie.launchpage.LaunchDetailSource
import app.rocketjunkie.launchpage.LaunchPageEnvironment
import app.rocketjunkie.launchpage.SharedPreferencesLaunchDetailCache
import app.rocketjunkie.push.FirebaseTopicSubscriber
import app.rocketjunkie.push.PushSubscription
import app.rocketjunkie.push.SharedPreferencesJoinedMemory
import app.rocketjunkie.supporter.BillingGateway
import app.rocketjunkie.supporter.PlayBilling
import app.rocketjunkie.supporter.SupporterController
import app.rocketjunkie.telemetry.AppSessions
import app.rocketjunkie.telemetry.AppVersion
import app.rocketjunkie.telemetry.ErrorReportsStore
import app.rocketjunkie.telemetry.CompositeReporter
import app.rocketjunkie.telemetry.ErrorReporting
import app.rocketjunkie.telemetry.Reporter
import app.rocketjunkie.telemetry.SentryReporter
import app.rocketjunkie.telemetry.UmamiClient
import app.rocketjunkie.telemetry.UmamiConfig
import app.rocketjunkie.telemetry.UmamiReporter
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.visibility.SharedPreferencesSightingPersistence
import app.rocketjunkie.visibility.Visibility
import app.rocketjunkie.weather.HttpGet
import app.rocketjunkie.weather.HttpSkyFetcher
import app.rocketjunkie.weather.OwnSky
import app.rocketjunkie.weather.SharedPreferencesOwnSkyPersistence
import app.rocketjunkie.visibility.SightingStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/**
 * Builds what the screens depend on. Tests run a subclass (Robolectric's `@Config(application = ...)`)
 * that swaps the network and the clocks for fixtures, so no global state needs swapping back.
 */
open class RocketJunkieApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Crash reports run only for someone who turned them on, in a build that has a DSN (docs/error-reporting.md).
        errorReporting.start()
    }

    /**
     * The push topics (#171). Not joined at start: MainActivity joins them once something is followed and
     * notifications are allowed, and leaves them when nothing is followed. Does nothing, harmlessly, without a Firebase project.
     */
    open val push: PushSubscription by lazy {
        PushSubscription(FirebaseTopicSubscriber(this), BuildConfig.PUSH_TOPIC_PREFIX, SharedPreferencesJoinedMemory(this))
    }

    /**
     * Opt-in crash reports and usage events. Off until the user turns them on. Crashes and the reminder counts go
     * to GlitchTip (needs a DSN), every usage event to Umami (needs its address and site); a build with neither
     * has nothing to send and no control for it.
     */
    open val errorReporting: ErrorReporting by lazy {
        val dsn = BuildConfig.SENTRY_DSN
        val version = AppVersion.of(BuildConfig.VERSION_NAME, BuildConfig.BUILD_ID)
        val release = "app.rocketjunkie@$version"
        val environment = if (BuildConfig.DEBUG) "debug" else "release"
        val umami = UmamiConfig.of(BuildConfig.UMAMI_URL, BuildConfig.UMAMI_WEBSITE_ID)
        val reporters = buildList<Reporter> {
            if (dsn.isNotBlank()) add(SentryReporter(this@RocketJunkieApp, dsn, release, environment))
            if (umami != null) {
                add(UmamiReporter(umami, UmamiClient.of(this@RocketJunkieApp, version, BuildConfig.DEBUG)))
            }
        }
        ErrorReporting(ErrorReportsStore(this), CompositeReporter(reporters), available = reporters.isNotEmpty())
    }

    /** When a session begins, for `app_opened`. One per process, so a recreated screen cannot count itself again. */
    open val appSessions: AppSessions by lazy { AppSessions(SystemClock::elapsedRealtime) }

    /** What the stores below tell the reporting about, if the user opted in. Never which Launch or where. */
    private fun recordUsage(event: UsageEvent) = errorReporting.record(event)

    /** Which build this is and which the server runs, for Settings. The server is asked only when that is opened. */
    open val about: AppAbout by lazy {
        val server = HttpServerVersion(BuildConfig.API_BASE_URL, userAgent = "RocketJunkie/${BuildConfig.VERSION_NAME}")
        AppAbout(AppAbout.version(BuildConfig.BUILD_DATE, BuildConfig.BUILD_ID)) {
            withContext(Dispatchers.IO) { server.fetch() }
        }
    }

    /** The published privacy policy, or null in a build that was given none (or not an https one). */
    open val privacyPolicyUrl: String? by lazy { BuildConfig.PRIVACY_POLICY_URL.takeIf { it.startsWith("https://") } }

    private val settings by lazy { LaunchListSettingsStore(this) }

    /** The kinds of Event the list shows, kept between visits (#200). */
    val eventKinds: app.rocketjunkie.events.EventKindStore by lazy { app.rocketjunkie.events.EventKindStore(app.rocketjunkie.events.SharedPreferencesEventKinds(this)) }

    /** What the person chose at the notice before the first video plays in the app (#172). Kept only on this phone. */
    val watchChoices: app.rocketjunkie.watch.WatchChoices by lazy { app.rocketjunkie.watch.WatchChoices(app.rocketjunkie.watch.SharedPreferencesWatchChoice(this)) }

    /** Whether the Supporter pack has removed the ads (#22). Kept only on this phone. */
    open val adsRemoved: AdsRemovedStore by lazy { SharedPreferencesAdsRemoved(this) }

    /** The AdMob SDK, which starts only when asked (#21). Tests swap it for one that never touches Google. */
    open val nativeAdSource: NativeAdSource by lazy { AdMobSource(this, BuildConfig.ADMOB_NATIVE_UNIT_ID, BuildConfig.ADMOB_TEST_DEVICE_ID) }

    /** Google Play Billing for the Supporter pack (#22). Tests swap it for a fake. */
    open val billing: BillingGateway by lazy { PlayBilling(this) }

    /** The Supporter pack's entitlement: the `adsRemoved` flag, checked against Play when the app starts and resumes. */
    val supporter: SupporterController by lazy {
        val flag = adsRemoved
        SupporterController(
            billing,
            adsRemoved = { flag.adsRemoved },
            setAdsRemoved = { (flag as SharedPreferencesAdsRemoved).set(it) },
            onRemoved = { ads.remove() },
        )
    }

    /** The list's one ad: asked for after the consent form, and never when the ads are removed. */
    val ads: AdsController by lazy { AdsController(adsRemoved, nativeAdSource, CoroutineScope(SupervisorJob() + Dispatchers.Main), enabled = BuildConfig.ADS_ENABLED) }

    /** What the user follows, and Home, both kept only on this device. */
    private val follows by lazy { FollowStore(SharedPreferencesFollowPersistence(this), onEvent = ::recordUsage) }
    val homeStore by lazy { HomeStore(this, onEvent = ::recordUsage) }

    /** Answers to "Did you see it?" and the thresholds they tune: on this phone only. */
    private val sightings by lazy { SightingStore(SharedPreferencesSightingPersistence(this), onEvent = ::recordUsage) }

    /** The Events beside the Launches in the list (#28): read from the same Worker, kept on this phone. */
    private val events by lazy { EventsStore(EventSource { etag -> source.fetchEvents(etag) }, SharedPreferencesEventsCache(this)) }

    /** The base URL is the `rocketjunkie.apiBaseUrl` build setting, so a build can point at a fixture server. */
    private val source by lazy {
        HttpLaunchSource(BuildConfig.API_BASE_URL, userAgent = "RocketJunkie/${BuildConfig.VERSION_NAME}")
    }

    private val exactAlarms by lazy { AndroidExactAlarmSetup(this) }

    /**
     * "Weather where you are" (#16): off until the user turns it on. It is the one thing that sends anything about the
     * user: Home, rounded to one decimal, to a weather service, with a User-Agent that names the app and project.
     */
    val ownSky by lazy {
        OwnSky(
            SharedPreferencesOwnSkyPersistence(this),
            HttpSkyFetcher(HttpGet.Real("RocketJunkie/${BuildConfig.VERSION_NAME} (https://github.com/crow50/rocket-junkie)")),
        )
    }

    /** The user's quiet hours, and the rule that holds an alert inside them unless the Launch is Likely or Possible to be seen (#39). */
    val quietHoursStore: QuietHoursStore by lazy { SharedPreferencesQuietHoursStore(this) }
    val quietHoursGate by lazy {
        QuietHoursGate(quietHoursStore) { launchId ->
            // What the phone last read of the list, from Home, with the thresholds the user's answers have tuned.
            val cached = SharedPreferencesLaunchCache(this).load() ?: return@QuietHoursGate false
            val launch = runCatching { LaunchListJson.parse(cached.body, cached.freshness.serverTime) }.getOrNull()
                ?.launches?.firstOrNull { it.id == launchId } ?: return@QuietHoursGate false
            val seen = visibilityAtHome(launch, homeStore.home(), sightings.config.value, ownSky.forecast.value)
            seen == Visibility.Likely || seen == Visibility.Possible
        }
    }
    private val alerts by lazy {
        LaunchAlerts(follows, NotificationAlertScheduler(this, exactAlarms = exactAlarms, quietHours = quietHoursGate), SharedPreferencesLaunchMemory(this)) {
            settings.settings().reminderPoints
        }
    }

    /** Reminders and date-change alerts for followed Events (#116), kept apart from the Launches' so neither cancels the other's. */
    private val eventAlerts by lazy {
        LaunchAlerts(
            follows,
            NotificationAlertScheduler(this, exactAlarms = exactAlarms, quietHours = quietHoursGate),
            SharedPreferencesLaunchMemory(this, "event_memory"),
        ) { EventAlerts.REMINDER_POINTS }
    }

    /**
     * Where a push data message goes (docs/push.md): the Firebase messaging service ([app.rocketjunkie.push.PushService])
     * hands each message to this.
     */
    open val pushMessages: PushMessages by lazy { PushMessages(alerts, streamAlerts, eventAlerts, eventStreamAlerts) { recordUsage(UsageEvent.PushReceived) } }

    /**
     * "Stream is live" and "Stream ended" alerts (#19). They follow the same quiet hours and Visible override as the rest.
     */
    private val streamAlerts by lazy {
        StreamAlerts(
            follows,
            DetailStreamsOfLaunch(source),
            SharedPreferencesStreamLedger(this),
            NotificationAlertScheduler(this, exactAlarms = exactAlarms, quietHours = quietHoursGate),
        )
    }

    /** "Stream is live" and "Stream ended" for followed Events (#116): the same alerts, reading the Event's Streams. */
    private val eventStreamAlerts by lazy {
        StreamAlerts(
            follows,
            DetailStreamsOfEvent(LaunchDetailSource { id, etag -> source.fetchEvent(id, etag) }),
            SharedPreferencesStreamLedger(this),
            NotificationAlertScheduler(this, exactAlarms = exactAlarms, quietHours = quietHoursGate),
        )
    }

    /** The Launch list's network, cache, settings and clocks. */
    open fun launchListEnvironment() = LaunchListEnvironment(
        source = source,
        cache = SharedPreferencesLaunchCache(this),
        settings = settings::settings,
        follows = follows,
        home = homeStore.updates,
        alerts = alerts,
        eventAlerts = eventAlerts,
        exactAlarms = exactAlarms,
        sightings = sightings,
        ownSky = ownSky,
        events = events,
        eventKinds = eventKinds,
        timelines = TimelineSource { id ->
            (source.fetch(id, null) as? FetchResult.Fresh)?.let { LaunchDetailJson.parse(it.body, java.time.Instant.now()).detail.timeline?.steps }
        },
    )

    /** The same for a Launch page, which also reads the list's cache to show something at once. */
    open fun launchPageEnvironment() = LaunchPageEnvironment(
        source = source,
        cache = SharedPreferencesLaunchDetailCache(this),
        listCache = SharedPreferencesLaunchCache(this),
        settings = settings::settings,
        follows = follows,
        home = homeStore.updates,
        sightings = sightings,
        ownSky = ownSky,
        eventSource = LaunchDetailSource { id, etag -> source.fetchEvent(id, etag) },
    )
}
