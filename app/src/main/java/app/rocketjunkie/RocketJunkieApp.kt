package app.rocketjunkie

import android.app.Application
import app.rocketjunkie.alerts.AndroidExactAlarmSetup
import app.rocketjunkie.alerts.DetailStreamsOfLaunch
import app.rocketjunkie.alerts.LaunchAlerts
import app.rocketjunkie.alerts.NotificationAlertScheduler
import app.rocketjunkie.alerts.PushMessages
import app.rocketjunkie.alerts.SharedPreferencesLaunchMemory
import app.rocketjunkie.alerts.SharedPreferencesStreamLedger
import app.rocketjunkie.alerts.StreamAlerts
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.SharedPreferencesFollowPersistence
import app.rocketjunkie.home.HomeStore
import app.rocketjunkie.launchlist.HttpLaunchSource
import app.rocketjunkie.launchlist.LaunchListEnvironment
import app.rocketjunkie.launchlist.LaunchListSettingsStore
import app.rocketjunkie.launchlist.SharedPreferencesLaunchCache
import app.rocketjunkie.launchpage.LaunchPageEnvironment
import app.rocketjunkie.launchpage.SharedPreferencesLaunchDetailCache
import app.rocketjunkie.push.FirebaseTopicSubscriber
import app.rocketjunkie.push.PushSubscription
import app.rocketjunkie.telemetry.ErrorReportsStore
import app.rocketjunkie.telemetry.ErrorReporting
import app.rocketjunkie.telemetry.SentryReporter
import app.rocketjunkie.visibility.SharedPreferencesSightingPersistence
import app.rocketjunkie.visibility.SightingStore

/**
 * Builds what the screens depend on. Tests run a subclass (Robolectric's `@Config(application = ...)`)
 * that swaps the network and the clocks for fixtures, so no global state needs swapping back.
 */
open class RocketJunkieApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Crash reports run only for someone who turned them on, in a build that has a DSN (docs/error-reporting.md).
        errorReporting.start()
        // Joins the push topic when the app has a Firebase project; does nothing, harmlessly, without one.
        PushSubscription(FirebaseTopicSubscriber(this), BuildConfig.PUSH_TOPIC_PREFIX).start()
    }

    /** Opt-in crash reports. Off until the user turns them on; unavailable in a build without a DSN. */
    open val errorReporting: ErrorReporting by lazy {
        val dsn = BuildConfig.SENTRY_DSN
        val release = "app.rocketjunkie@${BuildConfig.VERSION_NAME}"
        val environment = if (BuildConfig.DEBUG) "debug" else "release"
        ErrorReporting(ErrorReportsStore(this), SentryReporter(this, dsn, release, environment), available = dsn.isNotBlank())
    }

    private val settings by lazy { LaunchListSettingsStore(this) }

    /** What the user follows, and Home, both kept only on this device. */
    private val follows by lazy { FollowStore(SharedPreferencesFollowPersistence(this)) }
    val homeStore by lazy { HomeStore(this) }

    /** Answers to "Did you see it?" and the thresholds they tune: on this phone only. */
    private val sightings by lazy { SightingStore(SharedPreferencesSightingPersistence(this)) }

    /** The base URL is the `rocketjunkie.apiBaseUrl` build setting, so a build can point at a fixture server. */
    private val source by lazy {
        HttpLaunchSource(BuildConfig.API_BASE_URL, userAgent = "RocketJunkie/${BuildConfig.VERSION_NAME}")
    }

    private val exactAlarms by lazy { AndroidExactAlarmSetup(this) }
    private val alerts by lazy {
        LaunchAlerts(follows, NotificationAlertScheduler(this, exactAlarms = exactAlarms), SharedPreferencesLaunchMemory(this)) {
            settings.settings().reminderPoints
        }
    }

    /**
     * Where a push data message goes (docs/push.md): the Firebase messaging service ([app.rocketjunkie.push.PushService])
     * hands each message to this.
     */
    open val pushMessages: PushMessages by lazy { PushMessages(alerts, streamAlerts) }

    /**
     * "Stream is live" and "Stream ended" alerts (#19). Quiet hours and the Visible override are #39, so
     * nothing is quiet yet.
     */
    private val streamAlerts by lazy {
        StreamAlerts(
            follows,
            DetailStreamsOfLaunch(source),
            SharedPreferencesStreamLedger(this),
            NotificationAlertScheduler(this, exactAlarms = exactAlarms),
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
        exactAlarms = exactAlarms,
        sightings = sightings,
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
    )
}
