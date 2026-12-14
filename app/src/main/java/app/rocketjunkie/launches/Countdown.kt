package app.rocketjunkie.launches

import java.time.Duration
import java.time.Instant

/**
 * The countdown to [launch]'s Target time at [now]: "T-1d 02:15:00", "T-00:15:00", or "T+00:05:30"
 * once the Target time has passed. Null for a Launch that must never show one: Date TBD, Time TBD, or
 * no Target time (CONTEXT.md).
 */
fun countdown(launch: Launch, now: Instant): String? {
    val target = launch.targetTime ?: return null
    if (launch.dateTbd || launch.timeTbd) return null
    val left = Duration.between(now, target)
    val sign = if (left.isNegative) "+" else "-"
    val d = left.abs()
    val clock = "%02d:%02d:%02d".format(d.toHoursPart(), d.toMinutesPart(), d.toSecondsPart())
    return if (d.toDays() > 0) "T$sign${d.toDays()}d $clock" else "T$sign$clock"
}
