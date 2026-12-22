package app.rocketjunkie.about

import org.junit.Assert.assertEquals
import org.junit.Test

/** Seam: the version "About" shows, from what the build was given. */
class AppVersionLineTest {
    @Test
    fun aCiBuildShowsItsDateAndShortCommit() {
        assertEquals("2026-12-22 (3f9c2a1)", AppAbout.version("2026-12-22", "3f9c2a1b7d44"))
    }

    @Test
    fun aLocalBuildSaysSo() {
        assertEquals("local", AppAbout.version("", "local"))
    }
}
