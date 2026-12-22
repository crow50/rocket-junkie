package app.rocketjunkie

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import app.rocketjunkie.telemetry.AppSessions
import app.rocketjunkie.telemetry.ErrorReporting
import app.rocketjunkie.telemetry.ErrorReportsStore
import app.rocketjunkie.telemetry.Reporter
import app.rocketjunkie.telemetry.UsageEvent
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seam: what the real screen tells the usage events about being opened (#84). `app_opened` is a session: it was
 * missed when Android restored a killed process (saved state present) and on every return to the foreground.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = SessionTestApp::class, qualifiers = "w411dp-h5000dp")
class AppOpenedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val scenario get() = composeRule.activityRule.scenario

    private fun opened() = SessionTestApp.events.count { it == UsageEvent.AppOpened }

    @Test
    fun aFreshStartCountsOneOpen() {
        composeRule.waitForIdle()
        assertEquals(1, opened())
    }

    @Test
    fun aStartThatAndroidRestoredFromSavedStateInANewProcessStillCountsOne() {
        composeRule.waitForIdle()
        // A new process has no memory of a session, and the screen it recreates is handed the saved state, which
        // used to make the count skip it. The recreation below is that, with the process's memory wiped first.
        SessionTestApp.newProcess()
        scenario.recreate()
        composeRule.waitForIdle()
        assertEquals(2, opened())
    }

    @Test
    fun aRotationOrRecreationInTheSameProcessDoesNotCountAgain() {
        scenario.recreate()
        composeRule.waitForIdle()
        assertEquals(1, opened())
    }

    @Test
    fun comingBackFromAnotherAppWithinTheGapDoesNotCountAgain() {
        scenario.moveToState(Lifecycle.State.CREATED)
        SessionTestApp.elapsed += Duration.ofMinutes(2).toMillis()
        scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
        assertEquals(1, opened())
    }

    @Test
    fun comingBackAfterALongTimeCountsANewOpenEveryTime() {
        repeat(2) {
            scenario.moveToState(Lifecycle.State.CREATED)
            SessionTestApp.elapsed += Duration.ofMinutes(30).toMillis()
            scenario.moveToState(Lifecycle.State.RESUMED)
        }
        composeRule.waitForIdle()
        assertEquals(3, opened())
    }
}

/** The fixture app with a reporter that remembers the events (reporting is on) and a clock the test moves. */
class SessionTestApp : FixtureApp() {
    override fun onCreate() {
        events.clear()
        elapsed = 1_000_000L
        sessions = AppSessions({ elapsed })
        super.onCreate()
    }

    override val errorReporting: ErrorReporting by lazy {
        val store = ErrorReportsStore(this).also { it.save(true) }
        ErrorReporting(
            store,
            object : Reporter {
                override fun start() = Unit

                override fun stop() = Unit

                override fun record(event: UsageEvent) {
                    events += event
                }
            },
            available = true,
        )
    }

    override val appSessions: AppSessions get() = sessions

    companion object {
        val events = mutableListOf<UsageEvent>()
        var elapsed = 1_000_000L
        private var sessions = AppSessions({ elapsed })

        /** What a new process starts with: no session has been seen. */
        fun newProcess() {
            sessions = AppSessions({ elapsed })
        }
    }
}
