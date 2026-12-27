package app.rocketjunkie.telemetry

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #88: a debug build, the test phone's, sends usage to its own Umami site, and never to the live one by accident. */
class DebugBuildUsageSiteTest {
    private val gradle = File("build.gradle.kts").readText()

    @Test
    fun theDebugBuildTypeTakesItsOwnSiteIdAndNotTheLiveOne() {
        val debug = gradle.substringAfter("buildTypes {").substringAfter("debug {").substringBefore("release {")
        assertTrue(debug, debug.contains("rocketjunkie.umamiWebsiteIdDebug"))
        assertTrue(debug, debug.contains("\"UMAMI_WEBSITE_ID\""))
        assertTrue(debug, !debug.contains("\"rocketjunkie.umamiWebsiteId\""))
    }

    @Test
    fun aBuildWithoutASiteIdHasNoUsageReportingAtAll() {
        assertEquals(null, UmamiConfig.of("https://umami.example.test", ""))
        assertTrue(UmamiConfig.of("https://umami.example.test", "7681df25-79e3-4226-93f3-263af6341cce") != null)
    }
}
