package app.rocketjunkie

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.rocketjunkie.alerts.NotificationPermissionPrompt
import app.rocketjunkie.alerts.NotificationsExplainer
import app.rocketjunkie.alerts.NotificationsOff
import app.rocketjunkie.home.HomeRoute
import app.rocketjunkie.launchlist.LaunchListRoute
import app.rocketjunkie.launchlist.LaunchListViewModel
import app.rocketjunkie.events.EventPageRoute
import app.rocketjunkie.events.isEventPageKey
import app.rocketjunkie.launchpage.LaunchPageRoute
import app.rocketjunkie.settings.OwnSkyOption
import app.rocketjunkie.settings.QuietHoursOption
import app.rocketjunkie.ads.AdConsent
import app.rocketjunkie.ads.AndroidAdSettings
import app.rocketjunkie.ads.PrivacyChoice
import app.rocketjunkie.ads.privacyChoice
import app.rocketjunkie.ads.AdSlotState
import app.rocketjunkie.ads.LocalListAd
import app.rocketjunkie.ads.UmpConsent
import app.rocketjunkie.settings.SettingsScreen
import app.rocketjunkie.settings.PrivacyChoicesOption
import app.rocketjunkie.settings.WatchNoticeOption
import app.rocketjunkie.settings.SupporterOption
import app.rocketjunkie.telemetry.ErrorReportsOption
import app.rocketjunkie.telemetry.LocalUsage
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.theme.RocketJunkieTheme
import app.rocketjunkie.theme.ThemeStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

open class MainActivity : ComponentActivity() {
    companion object {
        /** Id of the Launch whose page to open, set when the user taps an alert. */
        const val EXTRA_LAUNCH_ID = "app.rocketjunkie.LAUNCH_ID"

        /** With [EXTRA_LAUNCH_ID], the Stream a "Stream is live" alert asks to watch. */
        const val EXTRA_STREAM_ID = "app.rocketjunkie.STREAM_ID"

        /** The list's key among the screens whose state is held; no Launch id is empty. */
        private const val LIST = ""

        /** The same for Settings; no Launch id is a word. */
        private const val SETTINGS = "settings"
    }

    private val viewModel: LaunchListViewModel by viewModels {
        LaunchListViewModel.Factory((application as RocketJunkieApp).launchListEnvironment())
    }

    /** The Launch a tapped alert asks for, until its page has been opened. */
    private var alertedId by mutableStateOf<String?>(null)

    /** The Stream to watch on that Launch, when the alert was for one going live. */
    private var alertedStreamId by mutableStateOf<String?>(null)

    /** Reminders are set either way and show once allowed; the push topics are joined only if the answer is yes (#171). */
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Counted only if the user opted in.
        (application as RocketJunkieApp).errorReporting.record(if (granted) UsageEvent.NotificationsAllowed else UsageEvent.NotificationsDenied)
        syncPush(following = viewModel.environment.follows.followed.value.isNotEmpty())
    }

    /** Joins the push topics once something is followed and notifications are allowed, and leaves them when nothing is (#171). */
    private fun syncPush(following: Boolean) {
        (application as RocketJunkieApp).push.sync(following, NotificationManagerCompat.from(this).areNotificationsEnabled())
    }

    /**
     * Firebase makes a push token for this phone only when the topics are joined, so that waits for the first Follow.
     * Checked at each return to the app too, so a person who allows notifications in the system settings is joined then.
     */
    private fun keepPushInStepWithFollows() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.environment.follows.followed.collect { syncPush(following = it.isNotEmpty()) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeAlert(intent)
    }

    private fun takeAlert(intent: Intent) {
        // Reopening from Recents replays the intent; the alert was answered the first time.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        alertedStreamId = intent.getStringExtra(EXTRA_STREAM_ID)?.takeIf { it.isNotBlank() }
        alertedId = intent.getStringExtra(EXTRA_LAUNCH_ID)?.takeIf { it.isNotBlank() } ?: return
        // Counted only if the user opted in; never which Launch.
        (application as RocketJunkieApp).errorReporting.record(
            if (alertedStreamId != null) UsageEvent.StreamAlertOpened else UsageEvent.AlertOpened,
        )
    }

    /** Whether the app's own line before Android's notification question is showing (#91). */
    private var explainingNotifications by mutableStateOf(false)

    /** Bumped when the person has had their say, so the "notifications are off" notice is worked out again. */
    private var notificationsAnswers by mutableStateOf(0)

    /** What was followed when last looked at, so only a Follow added since asks again. Null until the first look. */
    private var followedBefore: Set<String>? = null

    /**
     * Explains notifications once there is something to notify about: a followed Launch (#91). Android's own question follows only
     * when the person goes on; "Maybe later" asks again at the next Follow, once more at most.
     */
    private fun askForNotificationsWhenFollowing() {
        if (viewModel.environment.alerts == null) return
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.environment.follows.followed.collect { now ->
                    val before = followedBefore
                    followedBefore = now
                    val added = if (before == null) now.isNotEmpty() else (now - before).isNotEmpty()
                    if (added && !explainingNotifications && NotificationPermissionPrompt(this@MainActivity).shouldExplain()) {
                        explainingNotifications = true
                    }
                }
            }
        }
    }

    @SuppressLint("InlinedApi") // only asked from Android 13, where the permission exists
    private fun continueToNotificationQuestion() {
        explainingNotifications = false
        NotificationPermissionPrompt(this).markAsked()
        notificationsAnswers++
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun notificationsMaybeLater() {
        explainingNotifications = false
        NotificationPermissionPrompt(this).declined()
        notificationsAnswers++
    }

    /** The notice that notifications are off, while something is followed and the person has had their say. Read again on each return to the app. */
    @Composable
    private fun rememberNotificationsOff(following: Boolean): NotificationsOff? {
        var enabled by remember { mutableStateOf(NotificationManagerCompat.from(this).areNotificationsEnabled()) }
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        androidx.compose.runtime.DisposableEffect(lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) enabled = NotificationManagerCompat.from(this@MainActivity).areNotificationsEnabled()
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        val answered = notificationsAnswers >= 0 && NotificationPermissionPrompt(this).answered()
        if (enabled || !following || !answered || explainingNotifications) return null
        return NotificationsOff {
            try {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                )
            } catch (e: ActivityNotFoundException) {
                try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                } catch (ignored: Throwable) {
                    // Nothing left to try.
                }
            }
        }
    }

    /** Google's consent flow for this screen. Open so a test can use one that never reaches Google. */
    protected open fun createAdConsent(): AdConsent = UmpConsent(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val consent = createAdConsent()
        // Visible means refreshing: on coming to the foreground, then on the refresh interval.
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                val app = application as RocketJunkieApp
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        viewModel.onVisible()
                        // A session, not a creation of this screen (#84): a process restored after Android killed it
                        // still starts one, and a return to the app after a while does too, without a new screen.
                        if (app.appSessions.onStart()) app.errorReporting.record(UsageEvent.AppOpened)
                        // What Play says is owned, before any ad (#22): a reinstalled Supporter gets the flag back here, so the consent form
                        // and the SDK never start for them, and a refund takes it away at the next resume. The ad's own start (#21) runs once
                        // for the process, so calling it on every start is harmless; with no Play it follows the check's 8 second timeout.
                        lifecycleScope.launch {
                            app.supporter.refresh()
                            app.ads.start(consent)
                        }
                    }
                    Lifecycle.Event.ON_STOP -> {
                        viewModel.onHidden()
                        app.appSessions.onStop()
                    }
                    else -> Unit
                }
            },
        )
        // Once only: a recreated screen restores its pages, including any an alert opened.
        if (savedInstanceState == null) takeAlert(intent)
        askForNotificationsWhenFollowing()
        keepPushInStepWithFollows()
        val pages = (application as RocketJunkieApp).launchPageEnvironment()
        // Read before the first frame, so the app never flashes the wrong theme.
        val themes = ThemeStore(this)
        val reporting = (application as RocketJunkieApp).errorReporting
        setContent {
            var theme by remember { mutableStateOf(themes.choice()) }
            var reportsOn by remember { mutableStateOf(reporting.enabled) }
            var ownSkyOn by remember { mutableStateOf((application as RocketJunkieApp).ownSky.enabled.value) }
            var quietHours by remember { mutableStateOf((application as RocketJunkieApp).quietHoursStore.settings()) }
            val dark = theme.isDark(isSystemInDarkTheme())
            // Android 15 draws every app under the system bars. Do the same on older versions, with
            // bar icons that show against the theme's background.
            LaunchedEffect(dark) {
                val bars = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            RocketJunkieTheme(dark) {
                // Screens count what only they can see (a stream starting) through this, like everything else here: only if the user opted in.
                val adState by (application as RocketJunkieApp).ads.state.collectAsState()
                CompositionLocalProvider(
                    LocalUsage provides reporting::record,
                    LocalListAd provides (adState as? AdSlotState.Ready)?.ad,
                    app.rocketjunkie.watch.LocalWatchChoices provides (application as RocketJunkieApp).watchChoices,
                ) {
                    if (explainingNotifications) {
                        NotificationsExplainer(onContinue = ::continueToNotificationQuestion, onMaybeLater = ::notificationsMaybeLater)
                    }
                    // The background reaches the screen's edges; what is on it keeps clear of the bars.
                    Surface(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.safeDrawingPadding()) {
                            // Few kinds of screen, so a saved stack of ids and a flag stand in for a navigation library.
                            var openPages by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
                            // The Stream a tap on a live item of the list chose: (Launch id, Stream id).
                            var watchStream by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
                            // Only a visit to Home returns to a screen as it was; going to another starts it afresh.
                            val beneathHome = rememberSaveableStateHolder()
                            // A page already open is returned to, so following a scrub chain back and forth
                            // does not pile up copies.
                            fun open(id: String) {
                                watchStream = null
                                beneathHome.removeState(id)
                                val at = openPages.indexOf(id)
                                openPages = ArrayList(if (at >= 0) openPages.take(at + 1) else openPages + id)
                            }
                            fun watch(id: String, streamId: String) {
                                open(id)
                                watchStream = id to streamId
                            }
                            fun back() {
                                openPages = ArrayList(openPages.dropLast(1))
                                // A page returned to starts afresh, as above. The list does not (#157): Back returns to it as it was, with its
                                // chips (Followed, Launches, Events, Press events) and its place in it. They last as long as this screen does,
                                // so a new session of the app still starts clean.
                                openPages.lastOrNull()?.let { beneathHome.removeState(it) }
                            }
                            // Set where Home is asked for; the screen beneath is returned to.
                            var settingHome by rememberSaveable { mutableStateOf(false) }
                            fun setHome() {
                                settingHome = true
                            }
                            var inSettings by rememberSaveable { mutableStateOf(false) }
                            fun leaveSettings() {
                                inSettings = false
                                beneathHome.removeState(SETTINGS)
                            }
                            LaunchedEffect(alertedId) {
                                val alerted = alertedId ?: return@LaunchedEffect
                                settingHome = false
                                leaveSettings()
                                alertedStreamId?.let { watch(alerted, it) } ?: open(alerted)
                                alertedId = null
                                alertedStreamId = null
                            }
                            val id = openPages.lastOrNull()
                            // Which kind of screen is showing, for the usage events: never which Launch.
                            val screen = when {
                                settingHome -> UsageEvent.ScreenHomeSetup
                                inSettings -> UsageEvent.ScreenSettings
                                id == null -> UsageEvent.ScreenList
                                isEventPageKey(id) -> UsageEvent.ScreenEventPage
                                watchStream?.first == id -> UsageEvent.ScreenWatch
                                else -> UsageEvent.ScreenLaunchPage
                            }
                            LaunchedEffect(screen, id) { reporting.record(screen) }
                            if (settingHome) {
                                BackHandler { settingHome = false }
                                HomeRoute((application as RocketJunkieApp).homeStore, onDone = { settingHome = false })
                            } else if (inSettings) {
                                BackHandler(onBack = ::leaveSettings)
                                beneathHome.SaveableStateProvider(SETTINGS) {
                                    val app = application as RocketJunkieApp
                                    val home by app.homeStore.updates.collectAsState()
                                    val supporter by app.supporter.state.collectAsState()
                                    val watchChoice by app.watchChoices.choice.collectAsState()
                                    val settingsScope = rememberCoroutineScope()
                                    // The price comes from Play each time Settings opens: it varies by region and is never written here.
                                    LaunchedEffect(Unit) { app.supporter.loadPrice() }
                                    SettingsScreen(
                                        locationSaved = home != null,
                                        onLocation = ::setHome,
                                        theme = theme,
                                        onTheme = {
                                            theme = it
                                            themes.save(it)
                                            reporting.record(UsageEvent.ThemeChanged)
                                        },
                                        // No control in a build without a DSN: there would be nothing for it to do.
                                        errorReports = if (reporting.available) {
                                            ErrorReportsOption(enabled = reportsOn, onChange = {
                                                reportsOn = it
                                                reporting.setEnabled(it)
                                                if (it) {
                                                    reporting.record(UsageEvent.ReportingTurnedOn)
                                                    // The screen already showing would otherwise never be counted: its event was dropped while off.
                                                    reporting.record(screen)
                                                }
                                            })
                                        } else {
                                            null
                                        },
                                        about = app.about,
                                        privacyPolicyUrl = app.privacyPolicyUrl,
                                        onBack = ::leaveSettings,
                                        ownSky = OwnSkyOption(ownSkyOn) {
                                            ownSkyOn = it
                                            app.ownSky.setEnabled(it)
                                        },
                                        quietHours = QuietHoursOption(quietHours) {
                                            quietHours = it
                                            app.quietHoursStore.save(it)
                                        },
                                        // For everyone who sees ads (#170): Google's form where its consent flow says one is required, Android's ad settings elsewhere.
                                        privacyChoices = privacyChoice(adsRemoved = supporter.supporter || !BuildConfig.ADS_ENABLED, formRequired = consent.privacyOptionsRequired)?.let { choice ->
                                            PrivacyChoicesOption(choice) {
                                                if (choice == PrivacyChoice.GOOGLE_FORM) {
                                                    consent.showPrivacyOptions()
                                                    true
                                                } else {
                                                    AndroidAdSettings(this@MainActivity).open()
                                                }
                                            }
                                        },
                                        watchNotice = WatchNoticeOption(watchChoice) { app.watchChoices.forget() },
                                        supporter = SupporterOption(
                                            supporter = supporter.supporter,
                                            price = supporter.price,
                                            notice = supporter.notice,
                                            busy = supporter.busy,
                                            onBuy = { settingsScope.launch { app.supporter.buy(this@MainActivity) } },
                                            onRestore = { settingsScope.launch { app.supporter.restore() } },
                                        ),
                                    )
                                }
                            } else if (id == null) {
                                beneathHome.SaveableStateProvider(LIST) {
                                    val followedNow by viewModel.environment.follows.followed.collectAsState()
                                    LaunchListRoute(
                                        viewModel, onOpen = ::open, onWatch = ::watch, onSetHome = ::setHome,
                                        onSettings = { inSettings = true },
                                        notificationsOff = rememberNotificationsOff(followedNow.isNotEmpty()),
                                    )
                                }
                            } else {
                                BackHandler(onBack = ::back)
                                // Keyed, so nothing of one Launch's page (scroll, open sheet) carries to another.
                                key(id) {
                                    beneathHome.SaveableStateProvider(id) {
                                        when (val subject = app.rocketjunkie.alerts.SubjectKey.parse(id)) {
                                            is app.rocketjunkie.alerts.SubjectKey.Event -> EventPageRoute(
                                                pages, subject.id, onBack = ::back, onOpenLaunch = ::open,
                                                watchStreamId = watchStream?.takeIf { it.first == id }?.second,
                                            )
                                            is app.rocketjunkie.alerts.SubjectKey.Launch -> LaunchPageRoute(
                                                pages, subject.id, onBack = ::back, onOpenLaunch = ::open,
                                                watchStreamId = watchStream?.takeIf { it.first == id }?.second,
                                                onSetHome = ::setHome,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
