package app.rocketjunkie.telemetry

import android.content.Context
import io.sentry.ITransportFactory
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import io.sentry.android.core.SentryAndroidOptions
import io.sentry.protocol.App
import io.sentry.protocol.Device
import io.sentry.protocol.OperatingSystem
import io.sentry.protocol.SentryException
import io.sentry.protocol.SentryRuntime
import io.sentry.protocol.SentryStackFrame

/**
 * Crash reports (docs/error-reporting.md): off until the user turns them on, kept only on this phone, and
 * sent only to the owner's own GlitchTip. What a report holds is fixed by [scrubEvent] and [configureReporting].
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

/** Starts and stops the thing that sends reports. A fake in tests, [SentryReporter] in the app. */
interface Reporter {
    fun start()

    fun stop()
}

/**
 * The user's choice, and what it does. [available] is false in a build with no DSN (the CI build, for one):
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
    // No user, IP address, device name or device id from the SDK.
    options.isSendDefaultPii = false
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
 * version, and the phone's model and Android version. The rest is removed after the SDK has added its own, so
 * an SDK update that collects more cannot widen what is sent.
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
    event.message = null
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
    device?.let {
        contexts.setDevice(
            Device().apply {
                manufacturer = it.manufacturer
                brand = it.brand
                family = it.family
                model = it.model
                modelId = it.modelId
                archs = it.archs
                isSimulator = it.isSimulator
            },
        )
    }
    os?.let {
        contexts.setOperatingSystem(
            OperatingSystem().apply {
                name = it.name
                version = it.version
                build = it.build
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
