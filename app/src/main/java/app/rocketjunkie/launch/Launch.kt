package app.rocketjunkie.launch

import java.time.Instant

/**
 * The phone's view of a Launch, as the alert code needs it. Status and Target time precision are
 * kept exactly as Launch Library 2 gives them (ADR-0005); readers must tolerate unseen values.
 * Visibility is null until Home is set and an estimate exists (#15).
 */
data class Launch(
    val id: String,
    val name: String,
    val targetTime: Instant,
    val targetTimePrecision: String?,
    val status: String?,
    val visibility: Visibility?,
)

/** The app's estimate that a Launch can be seen with the naked eye from Home. Never a promise. */
enum class Visibility { Likely, Possible, Unlikely }
