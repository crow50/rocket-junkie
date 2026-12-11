package app.rocketjunkie.follow

import app.rocketjunkie.launch.Launch

/** The user's own Follow choice for one Launch. No choice means the auto-follow rule decides. */
enum class FollowChoice { Followed, Unfollowed }

object FollowRules {
    fun isFollowed(launch: Launch, choice: FollowChoice?): Boolean = true
}
