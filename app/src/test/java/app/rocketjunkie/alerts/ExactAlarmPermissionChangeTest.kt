package app.rocketjunkie.alerts

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.rocketjunkie.follow.FollowStore
import app.rocketjunkie.follow.InMemoryFollowPersistence
import app.rocketjunkie.launchlist.CachedLaunches
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.LaunchListEnvironment
import app.rocketjunkie.launchlist.LaunchListSettings
import app.rocketjunkie.launchlist.MemoryCache
import app.rocketjunkie.launchlist.MutableClock
import app.rocketjunkie.launchlist.MutableElapsed
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fixture
import app.rocketjunkie.launchlist.parsedFixture
import app.rocketjunkie.launchlist.resyncAlertsFromSavedList
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: when the user gives the permission on the system's screen, reminders are set again from the
 * list the phone saved, without the app being opened.
 */
@RunWith(RobolectricTestRunner::class)
class ExactAlarmPermissionChangeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun environment(cache: MemoryCache, scheduler: FakeAlertScheduler, follows: FollowStore): LaunchListEnvironment {
        val alerts = LaunchAlerts(follows, scheduler, InMemoryLaunchMemory()) { listOf(Duration.ofMinutes(10)) }
        return LaunchListEnvironment(
            source = { error("no network here") },
            cache = cache,
            settings = { LaunchListSettings() },
            wallClock = MutableClock(NOW),
            elapsedRealtime = MutableElapsed(),
            follows = follows,
            alerts = alerts,
        )
    }

    private fun savedList(): MemoryCache {
        val parsed = parsedFixture()
        return MemoryCache(CachedLaunches(fixture("launches-synthetic.json"), "\"v1\"", DataFreshness(parsed.dataAsOf, parsed.serverTime, 0, NOW)))
    }

    @Test
    fun theSavedListSetsTheFollowedLaunchesRemindersAgain() {
        val follows = FollowStore(InMemoryFollowPersistence()).also { it.follow("1") }
        val scheduler = FakeAlertScheduler()

        environment(savedList(), scheduler, follows).resyncAlertsFromSavedList()

        assertEquals(listOf(Duration.ofMinutes(10)), scheduler.pendingReminders("1").map { it.lead })
    }

    @Test
    fun nothingSavedMeansNothingIsDone() {
        val scheduler = FakeAlertScheduler()

        environment(MemoryCache(), scheduler, FollowStore(InMemoryFollowPersistence())).resyncAlertsFromSavedList()

        assertEquals(emptySet<Reminder>(), scheduler.pendingReminders("1"))
    }

    /** What the system sends the app when the permission is granted. */
    @Test
    fun theAppHearsOfAChangeToThePermission() {
        val intent = Intent(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED).setPackage(context.packageName)

        val heardBy = context.packageManager.queryBroadcastReceivers(intent, 0).map { it.activityInfo.name }

        assertTrue(heardBy.toString(), ExactAlarmPermissionReceiver::class.java.name in heardBy)
    }
}
