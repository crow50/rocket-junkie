package app.rocketjunkie.telemetry

import org.junit.Assert.assertEquals
import org.junit.Test

/** Seam: the version a crash report and a usage event carry names the build, not only the user-facing version (#96). */
class AppVersionTest {
    @Test
    fun theBuildFollowsTheVersionAsSemanticVersioningBuildMetadata() {
        assertEquals("0.1.0+3f9c2a1b7d44", AppVersion.of("0.1.0", "3f9c2a1b7d44"))
    }

    @Test
    fun aLocalBuildSaysSo() {
        assertEquals("0.1.0+local", AppVersion.of("0.1.0", "local"))
    }

    @Test
    fun withoutABuildIdItIsTheVersionAlone() {
        assertEquals("0.1.0", AppVersion.of("0.1.0", ""))
    }
}
