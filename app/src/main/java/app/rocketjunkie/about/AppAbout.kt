package app.rocketjunkie.about

/** What "About" shows: this build, and a way to ask the server which commit it runs (null if it cannot say). */
class AppAbout(val version: String, val serverVersion: suspend () -> String?) {
    companion object {
        /** `2026-12-22 (3f9c2a1)`, as Plant Dashboard shows it; `local` for a build CI did not make. */
        fun version(buildDate: String, buildId: String): String =
            if (buildDate.isEmpty()) shortCommit(buildId) else "$buildDate (${shortCommit(buildId)})"

        fun shortCommit(commit: String): String = commit.take(7)
    }
}
