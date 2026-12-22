package app.rocketjunkie.telemetry

/**
 * The version the app reports about itself in crash reports (the release) and usage events (`app_version`): the
 * user-facing version and the commit the build was made from, `0.1.0+3f9c2a1b7d44` (a local build is `0.1.0+local`).
 * Without the commit every build of every commit was "0.1.0", so a crash could not be tied to a build, and the
 * Worker's `rocket-junkie-backend@<commit>` had no equivalent here (#96). The `+` is semantic versioning's build
 * metadata: it adds to the version without changing it.
 */
object AppVersion {
    fun of(versionName: String, buildId: String): String = if (buildId.isBlank()) versionName else "$versionName+$buildId"
}
