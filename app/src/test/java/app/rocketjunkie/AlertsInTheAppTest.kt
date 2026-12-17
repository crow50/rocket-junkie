package app.rocketjunkie

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import app.rocketjunkie.alerts.FakeAlertScheduler
import app.rocketjunkie.alerts.InMemoryLaunchMemory
import app.rocketjunkie.alerts.LaunchAlerts
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.InMemoryFollowPersistence
import app.rocketjunkie.launchlist.LaunchListEnvironment
import java.time.Duration
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    private fun tapAnAlertFor(launchId: String) = composeRule.runOnUiThread {
        val tap = Intent(composeRule.activity, MainActivity::class.java).putExtra(MainActivity.EXTRA_LAUNCH_ID, launchId)
        InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(composeRule.activity, tap)
    }

    @Test
    fun notificationsAreAskedForOnceSomethingIsFollowedAndNotBefore() {
        waitFor("Hour precision, Go")
        composeRule.waitForIdle()
        assertNull(requested())

        composeRule.onNodeWithContentDescription("Follow Hour precision, Go").performClick()

        composeRule.waitUntil(5_000) { requested() != null }
        assertArrayEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS), requested())
    }

    /** Without this, the app's icon after an alert opened it starts a second copy on top of the first. */
    @Test
    fun theAppStaysOneScreenWhicheverWayItWasOpened() {
        val info = composeRule.activity.packageManager.getActivityInfo(composeRule.activity.componentName, 0)

        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
    }

    @Test
    fun tappingAnAlertOpensThatLaunchsPage() {
        waitFor("Hour precision, Go")

        tapAnAlertFor("1")

        waitFor("A synthetic batch of test satellites.")
    }
}

/** [FixtureApp] with alerts, which go to a fake scheduler. */
class AlertingApp : FixtureApp() {
    private val follows = FollowStore(InMemoryFollowPersistence())

    override fun launchListEnvironment(): LaunchListEnvironment {
        val base = super.launchListEnvironment()
        val alerts = LaunchAlerts(follows, FakeAlertScheduler(), InMemoryLaunchMemory()) { listOf(Duration.ofHours(1)) }
        return LaunchListEnvironment(
            base.source, base.cache, base.settings, base.wallClock, base.elapsedRealtime, follows, base.home, alerts,
        )
    }
}
