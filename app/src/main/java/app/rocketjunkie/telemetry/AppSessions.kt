package app.rocketjunkie.telemetry

import java.time.Duration

/**
 * Decides when the app has been *opened*, for the `app_opened` usage event (#84). It counts a session, not an
 * activity being created: Android recreates the activity with saved state after it kills the process, and a
 * return to the foreground never creates one, so counting creations missed most opens and moved with how
 * Android treated the task rather than with use.
 *
 * A new session begins when the screen starts and either the app's process has not shown one before (a cold
 * start, restored or not) or the app was out of sight for longer than [gap]. A rotation, a quick look at
 * another app, the YouTube app and back, or a screen-off in between is the same session. Time is read from a
 * monotonic clock, so a change of the phone's clock does not matter.
 *
 * One per process (it is in the Application), so a recreated screen cannot count itself again.
 */
class AppSessions(
    private val elapsedMillis: () -> Long,
    private val gap: Duration = SESSION_GAP,
) {
    private var seenBefore = false
    private var stoppedAt: Long? = null

    /** The screen started. True when this begins a session, which is when to count `app_opened`. */
    @Synchronized
    fun onStart(): Boolean {
        val stopped = stoppedAt
        val newSession = !seenBefore || (stopped != null && elapsedMillis() - stopped > gap.toMillis())
        seenBefore = true
        stoppedAt = null
        return newSession
    }

    /** The screen stopped: the app is out of sight from now. */
    @Synchronized
    fun onStop() {
        stoppedAt = elapsedMillis()
    }

    companion object {
        /** Out of sight for longer than this, coming back is a new session. */
        val SESSION_GAP: Duration = Duration.ofMinutes(5)
    }
}
