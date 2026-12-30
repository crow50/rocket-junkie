package app.rocketjunkie.alerts

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.rocketjunkie.MainActivity
import app.rocketjunkie.R
import app.rocketjunkie.RocketJunkieApp
import app.rocketjunkie.telemetry.UsageEvent
import org.json.JSONObject
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Shows alerts as Android notifications, one channel per alert type. Reminders are alarms that go
 * off near their time, exactly only with the user's permission, and are shown by [ReminderReceiver].
 */
class NotificationAlertScheduler(
    private val context: Context,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val clock: Clock = Clock.systemUTC(),
    private val exactAlarms: ExactAlarmSetup = AndroidExactAlarmSetup(context),
    /** Holds alerts inside the user's quiet hours (#39); none when null, as in a screen or test that has no such rule. */
    private val quietHours: QuietHoursGate? = null,
) : AlertScheduler {
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** Per Launch, "lead@time" (seconds, epoch millis) of each alarm set, so stale ones can be cancelled. */
    private val pending = context.getSharedPreferences("reminder_alarms", Context.MODE_PRIVATE)

    override fun replaceReminders(launchId: String, reminders: Set<Reminder>) {
        val alreadySet = pending.getStringSet(launchId, emptySet()).orEmpty()
            .associate { it.substringBefore('@').toLong() to it.substringAfter('@').toLong() }
        val now = clock.instant()
        val exact = exactAlarms.canSetExactAlarms()
        val wanted = mutableMapOf<Long, Long>()
        for (reminder in reminders) {
            val lead = reminder.lead.seconds
            val at = reminder.at.toEpochMilli()
            if (reminder.at.isAfter(now)) {
                setAlarm(at, reminderAlarm(reminder.launchId, reminder.launchName, lead, at, reminder.noun), exact)
                wanted[lead] = at
            } else if (alreadySet[lead] == at) {
                // Without exact alarms this one may still be on its way.
                wanted[lead] = at
            }
        }
        for (lead in alreadySet.keys - wanted.keys) alarms.cancel(reminderAlarm(launchId, "", lead))
        val saved = wanted.map { (lead, at) -> "$lead@$at" }.toSet()
        pending.edit().apply { if (saved.isEmpty()) remove(launchId) else putStringSet(launchId, saved) }.apply()
    }

    /**
     * Exact when the user has allowed it. Otherwise the reminder still goes off, in Doze too, but the
     * system may hold it back by up to an hour. Setting it again replaces it, so a reminder set before
     * permission was given becomes exact at the next sync.
     */
    private fun setAlarm(at: Long, alarm: PendingIntent, exact: Boolean) {
        if (exact) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
                return
            } catch (e: SecurityException) {
                // The permission was taken back since it was checked.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
    }

    override fun post(alert: ChangeAlert) {
        when (alert) {
            is StatusChanged -> {
                // A scrub is Derived, and says so.
                val to = if (alert.to == SCRUBBED) "$SCRUBBED, inferred by us" else alert.to
                show(
                    alert.launchId,
                    alert.launchName,
                    STATUS_CHANNEL,
                    "Status: $to (was ${alert.from})" + if (alert.followingNextTry) ". Following the next try." else "",
                )
            }
            is StreamWentLive -> {
                val named = alert.label?.let { ": $it" }.orEmpty()
                // A Stream we matched ourselves is third-party, and never presented as official.
                val by = if (alert.matchedByUs) " (third-party, matched by us)" else ""
                // A Stream going live or ending in quiet hours is dropped, never held until morning (#19, #219).
                show(alert.launchId, alert.launchName, STREAM_CHANNEL, "Stream is live$named$by", alert.streamId, holdInQuietHours = false)
            }
            is StreamEnded -> show(alert.launchId, alert.launchName, STREAM_CHANNEL, "Stream ended", holdInQuietHours = false)
            is TargetTimeChanged -> show(alert.launchId, alert.launchName, TIME_CHANNEL, timeChangeText(alert))
        }
    }

    /**
     * [dueAt] is when the reminder was due (0 when not known). One that quiet hours would hold past the
     * Target time is dropped: "T-10 min" after liftoff would only be noise.
     */
    internal fun showReminder(launchId: String, launchName: String, lead: Duration, dueAt: Long = 0, noun: String? = null) {
        val text = if (isEventAlertKey(launchId)) {
            "${noun ?: "Event"} starts in ${if (lead.toMinutes() % 60 == 0L) "${lead.toHours()} h" else "${lead.toMinutes()} minutes"}"
        } else if (lead.toMinutes() % 60 == 0L) "T-${lead.toHours()} h" else "T-${lead.toMinutes()} min"
        val until = quietHours?.heldUntil(launchId, clock.instant())
        if (until != null && dueAt > 0 && until.toEpochMilli() > dueAt + lead.toMillis()) return
        show(launchId, launchName, REMINDER_CHANNEL, text)
    }

    /** [streamId] is the Stream a tap opens Watch on; without one a tap opens the Launch page. */
    private fun show(
        launchId: String,
        launchName: String,
        channel: String,
        text: String,
        streamId: String? = null,
        holdInQuietHours: Boolean = true,
    ) {
        val until = quietHours?.heldUntil(launchId, clock.instant())
        if (until != null) {
            if (holdInQuietHours) hold(HeldAlert(launchId, launchName, channel, text, streamId, until.toEpochMilli()))
            return
        }
        display(launchId, launchName, channel, text, streamId)
    }

    /** What is waiting for quiet hours to end, kept so a restart does not lose it. */
    internal data class HeldAlert(
        val launchId: String,
        val launchName: String,
        val channel: String,
        val text: String,
        val streamId: String?,
        val showAt: Long,
    ) {
        val key get() = "$launchId|$channel|${text.hashCode()}"
    }

    private val held = context.getSharedPreferences("held_alerts", Context.MODE_PRIVATE)

    private fun hold(alert: HeldAlert) {
        held.edit().putString(alert.key, JSONObject()
            .put("launchId", alert.launchId).put("launchName", alert.launchName).put("channel", alert.channel)
            .put("text", alert.text).put("streamId", alert.streamId ?: JSONObject.NULL).put("showAt", alert.showAt)
            .toString()).apply()
        setHeldAlarm(alert)
    }

    private fun setHeldAlarm(alert: HeldAlert) {
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, HeldAlertReceiver::class.java)
                .setData(Uri.parse("rocketjunkie://held/${Uri.encode(alert.key)}"))
                .putExtra(EXTRA_HELD_KEY, alert.key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        setAlarm(alert.showAt, intent, exactAlarms.canSetExactAlarms())
    }

    /** Shows the held alert [key] now, once its alarm has gone off. */
    internal fun showHeld(key: String) {
        val json = held.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        held.edit().remove(key).apply()
        display(
            json.getString("launchId"), json.getString("launchName"), json.getString("channel"),
            json.getString("text"), if (json.isNull("streamId")) null else json.getString("streamId"),
        )
    }

    /**
     * Sets the alarms of held alerts again, after a restart or an update removed them. One whose time has
     * passed is shown now.
     */
    fun rearmHeld() {
        val now = clock.millis()
        for ((key, value) in held.all) {
            val json = (value as? String)?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (json == null) {
                held.edit().remove(key).apply()
                continue
            }
            val alert = HeldAlert(
                json.getString("launchId"), json.getString("launchName"), json.getString("channel"), json.getString("text"),
                if (json.isNull("streamId")) null else json.getString("streamId"), json.getLong("showAt"),
            )
            if (alert.showAt <= now) showHeld(key) else setHeldAlarm(alert)
        }
    }

    private fun display(launchId: String, launchName: String, channel: String, text: String, streamId: String?) {
        ensureChannels()
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(launchName)
            .setContentText(text)
            .setContentIntent(openLaunch(launchId, streamId))
            .setAutoCancel(true)
            .build()
        notifications.notify(launchId, channel.hashCode(), notification)
    }

    private fun ensureChannels() {
        notifications.createNotificationChannels(
            listOf(
                NotificationChannel(REMINDER_CHANNEL, "Launch reminders", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(STATUS_CHANNEL, "Status changes", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(TIME_CHANNEL, "Target time changes", NotificationManager.IMPORTANCE_DEFAULT),
                // Its own channel, so a user can mute going-live alerts apart from the others (#19).
                NotificationChannel(STREAM_CHANNEL, "Stream live", NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    private fun reminderAlarm(launchId: String, launchName: String, leadSeconds: Long, at: Long = 0, noun: String? = null): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, ReminderReceiver::class.java)
                // The data makes each reminder's alarm distinct, so one can be replaced or cancelled alone.
                .setData(Uri.parse("rocketjunkie://reminder/${Uri.encode(launchId)}/$leadSeconds"))
                .putExtra(EXTRA_LAUNCH_ID, launchId)
                .putExtra(EXTRA_LAUNCH_NAME, launchName)
                .putExtra(EXTRA_LEAD_SECONDS, leadSeconds)
                .putExtra(EXTRA_NOUN, noun)
                // When it was due, so the receiver can tell how late the system delivered it.
                .putExtra(EXTRA_DUE_AT, at),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun openLaunch(launchId: String, streamId: String? = null): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            // A different action for a Stream, so it is a different pending intent than the Launch's own.
            .setAction("app.rocketjunkie.OPEN_LAUNCH/$launchId" + streamId?.let { "/watch/$it" }.orEmpty())
            // Back to the app that is already open, rather than a second copy on top of it.
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_LAUNCH_ID, launchId)
            .apply { if (streamId != null) putExtra(MainActivity.EXTRA_STREAM_ID, streamId) },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * What a Target time change says (#103): where it moved from and to, and by how much, so it never reads as nothing. A Launch's
     * first real time after a placeholder says it is confirmed. The day shows only where the two times are on different days.
     */
    private fun timeChangeText(alert: TargetTimeChanged): String {
        val from = alert.from.atZone(zone)
        val to = alert.to.atZone(zone)
        if (alert.confirmed) return "Target time confirmed: ${TIME_FORMAT.format(to)}"
        val what = if (isEventAlertKey(alert.launchId)) alert.noun ?: "Event" else "Target time"
        val sameDay = from.toLocalDate() == to.toLocalDate()
        val fromText = if (sameDay) CLOCK_FORMAT.format(from) else DAY_CLOCK_FORMAT.format(from)
        val minutes = Duration.between(alert.from, alert.to).toMinutes()
        return "$what moved from $fromText to ${TIME_FORMAT.format(to)} (${span(kotlin.math.abs(minutes))} ${if (minutes > 0) "later" else "earlier"})"
    }

    private fun span(minutes: Long): String {
        val days = minutes / 1440
        val hours = minutes % 1440 / 60
        val rest = minutes % 60
        return when {
            days > 0 -> if (hours > 0) "$days d $hours h" else "$days d"
            hours > 0 -> if (rest > 0) "$hours h $rest min" else "$hours h"
            else -> "$rest min"
        }
    }

    companion object {
        const val REMINDER_CHANNEL = "reminders"
        const val STATUS_CHANNEL = "status_changes"
        const val TIME_CHANNEL = "time_changes"
        const val STREAM_CHANNEL = "stream_live"

        internal const val EXTRA_LAUNCH_ID = "app.rocketjunkie.alerts.LAUNCH_ID"
        internal const val EXTRA_LAUNCH_NAME = "app.rocketjunkie.alerts.LAUNCH_NAME"
        internal const val EXTRA_LEAD_SECONDS = "app.rocketjunkie.alerts.LEAD_SECONDS"
        internal const val EXTRA_NOUN = "app.rocketjunkie.alerts.NOUN"
        internal const val EXTRA_DUE_AT = "app.rocketjunkie.alerts.DUE_AT"
        internal const val EXTRA_HELD_KEY = "app.rocketjunkie.alerts.HELD_KEY"

        private val TIME_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm zzz", Locale.ENGLISH)
        private val CLOCK_FORMAT = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
        private val DAY_CLOCK_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH)
    }
}

/** Whether an alert's id is an Event's follow key (#116) rather than a Launch id. */
internal fun isEventAlertKey(id: String) = SubjectKey.parse(id) is SubjectKey.Event

/** Shows a reminder when its alarm goes off, and counts how late it was, if the user opted in to usage reports. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Alarms set before this extra existed do not carry it: they are not counted.
        val dueAt = intent.getLongExtra(NotificationAlertScheduler.EXTRA_DUE_AT, 0)
        val app = context.applicationContext as? RocketJunkieApp
        if (dueAt > 0) {
            val lateness = Duration.ofMillis(System.currentTimeMillis() - dueAt)
            app?.errorReporting?.record(UsageEvent.forReminder(lateness))
        }
        val launchId = intent.getStringExtra(NotificationAlertScheduler.EXTRA_LAUNCH_ID) ?: return
        val launchName = intent.getStringExtra(NotificationAlertScheduler.EXTRA_LAUNCH_NAME) ?: return
        val lead = Duration.ofSeconds(intent.getLongExtra(NotificationAlertScheduler.EXTRA_LEAD_SECONDS, 0))
        val noun = intent.getStringExtra(NotificationAlertScheduler.EXTRA_NOUN)
        if (app != null) {
            app.alertCoordinator.showReminder(launchId, launchName, lead, dueAt, noun)
        } else {
            NotificationAlertScheduler(context).showReminder(launchId, launchName, lead, dueAt, noun)
        }
    }
}

/** Shows an alert that quiet hours held, when the window ends. */
class HeldAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(NotificationAlertScheduler.EXTRA_HELD_KEY) ?: return
        val app = context.applicationContext as? RocketJunkieApp
        if (app != null) app.alertCoordinator.showHeld(key) else NotificationAlertScheduler(context).showHeld(key)
    }
}
