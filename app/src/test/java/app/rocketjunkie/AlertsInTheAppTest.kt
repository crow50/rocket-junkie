package app.rocketjunkie

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.platform.app.InstrumentationRegistry
import app.rocketjunkie.alerts.FakeAlertScheduler
import app.rocketjunkie.alerts.FakeExactAlarmSetup
import app.rocketjunkie.alerts.InMemoryLaunchMemory
import app.rocketjunkie.alerts.LaunchAlerts
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.InMemoryFollowPersistence
import app.rocketjunkie.launchlist.LaunchListEnvironment
import java.time.Duration
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Seam: what alerts ask of the screen: the permission to notify once something is followed, and the
 * Launch page that a tap on an alert opens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = AlertingApp::class, qualifiers = "w411dp-h5000dp")
class AlertsInTheAppTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun waitFor(text: String) =
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun requested() = shadowOf(composeRule.activity).lastRequestedPermission?.requestedPermissions

    private fun tapAnAlertFor(launchId: String, streamId: String? = null) = composeRule.runOnUiThread {
        val tap = Intent(composeRule.activity, MainActivity::class.java).putExtra(MainActivity.EXTRA_LAUNCH_ID, launchId)
            .apply { if (streamId != null) putExtra(MainActivity.EXTRA_STREAM_ID, streamId) }
        InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(composeRule.activity, tap)
    }

    @Test
    fun notificationsAreExplainedOnceSomethingIsFollowedAndAndroidIsAskedOnlyAfterContinue() {
        waitFor("Hour precision, Go")
        composeRule.waitForIdle()
        assertNull(requested())
        composeRule.onAllNodesWithText("Allow notifications?").assertCountEquals(0)

        composeRule.onNodeWithContentDescription("Follow Hour precision, Go").performClick()

        waitFor("Allow notifications so reminders and alerts")
        assertNull(requested())

        pressInTheSheet("Continue")

        composeRule.waitUntil(5_000) { requested() != null }
        assertArrayEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS), requested())
    }

    /** A sheet's buttons are pressed by their action: a touch may land while it is still sliding in. */
    private fun pressInTheSheet(label: String) {
        composeRule.waitForIdle()
        composeRule.onNodeWithText(label).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    /** Notifications off from the start, as on a phone that has not allowed them: the app reads that on coming to the foreground. */
    private fun notificationsOff() {
        val manager = composeRule.activity.getSystemService(android.app.NotificationManager::class.java)
        shadowOf(manager).setNotificationsEnabled(false)
        returnToTheApp()
    }

    private fun returnToTheApp() {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
    }

    @Test
    fun maybeLaterAsksAndroidNothingAndTheListSaysNotificationsAreOffWithAWayToTurnThemOn() {
        notificationsOff()
        follow()
        waitFor("Allow notifications so reminders and alerts")
        composeRule.onAllNodesWithText("Notifications are off").assertCountEquals(0)

        pressInTheSheet("Maybe later")

        assertNull(requested())
        waitFor("Notifications are off")
        waitFor("Reminders for the launches you follow will not arrive.")
        composeRule.onNodeWithText("Open settings").performClick()
        val started = shadowOf(composeRule.activity).nextStartedActivity
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, started.action)
        assertEquals(composeRule.activity.packageName, started.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test
    fun theNoticeGoesWhenNotificationsAreAllowedAndTheAppIsReturnedTo() {
        notificationsOff()
        follow()
        waitFor("Allow notifications so reminders and alerts")
        pressInTheSheet("Maybe later")
        waitFor("Notifications are off")

        val manager = composeRule.activity.getSystemService(android.app.NotificationManager::class.java)
        shadowOf(manager).setNotificationsEnabled(true)
        returnToTheApp()

        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText("Notifications are off")).fetchSemanticsNodes().isEmpty() }
    }

    /** Without this, the app's icon after an alert opened it starts a second copy on top of the first. */
    @Test
    fun theAppStaysOneScreenWhicheverWayItWasOpened() {
        val info = composeRule.activity.packageManager.getActivityInfo(composeRule.activity.componentName, 0)

        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
    }

    private fun follow() {
        waitFor("Hour precision, Go")
        composeRule.onNodeWithContentDescription("Follow Hour precision, Go").performClick()
    }

    @Test
    fun remindersAreOnlyCalledLateOnceSomethingIsFollowed() {
        waitFor("Hour precision, Go")
        composeRule.onAllNodesWithText("Reminders can be late").assertCountEquals(0)

        follow()

        waitFor("Reminders can be late")
    }

    @Test
    fun theNoticeOpensTheSettingsScreenForThisApp() {
        follow()
        waitFor("Reminders can be late")

        composeRule.onNodeWithText("Reminders can be late").performClick()

        val started = shadowOf(composeRule.activity).nextStartedActivity
        assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, started.action)
    }

    @Test
    fun afterNotNowExactRemindersCanStillBeTurnedOnFromTheHeader() {
        follow()
        waitFor("Reminders can be late")
        composeRule.onNodeWithText("Not now").performClick()
        composeRule.onAllNodesWithText("Reminders can be late").assertCountEquals(0)

        composeRule.onNodeWithContentDescription("Allow exact reminders").performClick()

        val started = shadowOf(composeRule.activity).nextStartedActivity
        assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, started.action)
    }

    @Test
    fun theHeaderButtonIsThereBeforeAnythingIsFollowedAndGoneOncePermissionIsGiven() {
        waitFor("Hour precision, Go")
        composeRule.onNodeWithContentDescription("Allow exact reminders").assertExists()

        AlertingApp.alarmSetup.allowed = true
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithContentDescription("Allow exact reminders").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun theNoticeGoesOncePermissionIsGivenAndTheAppIsReturnedTo() {
        follow()
        waitFor("Reminders can be late")

        AlertingApp.alarmSetup.allowed = true
        // Away to the system's switch and back.
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText("Reminders can be late")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun notNowIsRemembered() {
        follow()
        waitFor("Reminders can be late")

        composeRule.onNodeWithText("Not now").performClick()

        composeRule.onAllNodesWithText("Reminders can be late").assertCountEquals(0)
        assertTrue(AlertingApp.alarmSetup.promptDismissed)
    }

    @Test
    fun tappingAnAlertOpensThatLaunchsPage() {
        waitFor("Hour precision, Go")

        tapAnAlertFor("1")

        waitFor("A synthetic batch of test satellites.")
    }

    /** Which Stream is then selected is the page's own, tested in WatchFromStripTest. */
    @Test
    fun tappingAStreamLiveAlertOpensThatLaunchsPageToWatchIt() {
        waitFor("Hour precision, Go")

        tapAnAlertFor("1", streamId = "1")

        waitFor("A synthetic batch of test satellites.")
        waitFor("Agency webcast")
    }
}

/** [FixtureApp] with alerts, which go to a fake scheduler. */
class AlertingApp : FixtureApp() {
    private val follows = FollowStore(InMemoryFollowPersistence())

    companion object {
        /** Without permission to set exact alarms, until a test gives it. */
        val alarmSetup = FakeExactAlarmSetup()
    }

    override fun onCreate() {
        alarmSetup.allowed = false
        alarmSetup.promptDismissed = false
        super.onCreate()
    }

    override fun launchListEnvironment(): LaunchListEnvironment {
        val base = super.launchListEnvironment()
        val alerts = LaunchAlerts(follows, FakeAlertScheduler(), InMemoryLaunchMemory()) { listOf(Duration.ofHours(1)) }
        return LaunchListEnvironment(
            base.source, base.cache, base.settings, base.wallClock, base.elapsedRealtime, follows, base.home, alerts, alarmSetup,
        )
    }
}
