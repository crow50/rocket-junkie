package app.rocketjunkie.follow

import app.rocketjunkie.visibility.Visibility

/** How a Launch came to be followed: the user said so, or its Visibility did. */
enum class FollowSource { Manual, Auto }

/**
 * What the device remembers about the user and one Launch. An unfollow is kept as [dismissed] rather
 * than forgotten, so the rule that follows Launches whose Visibility is Likely or Possible does not follow it again.
 */
data class FollowRecord(val source: FollowSource, val dismissed: Boolean = false) {
    val following: Boolean get() = !dismissed
}

/**
 * Whether a Launch should be followed for the user now. Only a Launch the user has not decided
 * about is ever auto-followed, and only if it is Likely or Possible to be seen; [visibility] is
 * null for a Launch with none (Date TBD, Time TBD, no Home, no pad position).
 */
fun shouldAutoFollow(visibility: Visibility?, record: FollowRecord?): Boolean =
    record == null && (visibility == Visibility.Likely || visibility == Visibility.Possible)
