package app.rocketjunkie.launchlist

import app.rocketjunkie.visibility.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant

/**
 * The read API's examples in docs/api.md, which the backend's contract test keeps equal to what the
 * Worker returns. Reading them here catches the app's parser drifting from the real API, which the
 * synthetic fixtures cannot.
 */
object ApiDocExamples {
    private val doc: String by lazy { File("../docs/api.md").readText() }

    /** The JSON body documented for `GET <path>`. */
    fun body(path: String): String {
        val pattern = Regex("<!-- example: GET ${Regex.escape(path)} -->\\s*```json\\n([\\s\\S]*?)\\n```")
        return pattern.find(doc)?.groupValues?.get(1) ?: error("No example for GET $path in docs/api.md")
    }
}

/** Seam: reading the documented `GET /launches` body. Expected values are literals from docs/api.md. */
@RunWith(RobolectricTestRunner::class)
class ApiDocExampleTest {
    private val serverTime = Instant.parse("2026-12-10T12:00:00Z")

    @Test
    fun readsTheDocumentedListExample() {
        val response = LaunchListJson.parse(ApiDocExamples.body("/launches"), serverTime)

        assertEquals(Instant.parse("2026-12-10T12:00:00Z"), response.dataAsOf)
        assertEquals(
            listOf(
                ApiLaunch(
                    id = "1", name = "Falcon 9 Block 5 | Starlink Group 12-1", status = "Go for Launch",
                    targetTime = Instant.parse("2026-12-12T03:15:00Z"), targetTimePrecision = "Minute",
                    dateTbd = false, timeTbd = false, windowEnd = Instant.parse("2026-12-12T07:45:00Z"),
                    rocket = "Falcon 9 Block 5", padName = "Space Launch Complex 40",
                    padPosition = GeoPoint(28.56194122, -80.57735736),
                    state = LaunchState.GO, overdue = false,
                    // The list carries no Stream matched from YouTube (#9, docs/api.md), so the documented list has nothing to watch.
                ),
                ApiLaunch(
                    id = "2", name = "Electron | Synthetic Payload A", status = "To Be Determined",
                    targetTime = Instant.parse("2026-12-20T00:00:00Z"), targetTimePrecision = "Day",
                    dateTbd = false, timeTbd = true, windowEnd = Instant.parse("2026-12-20T00:00:00Z"),
                    rocket = "Electron", padName = "Launch Complex 39A",
                    padPosition = GeoPoint(28.60822681, -80.60428186),
                    state = LaunchState.TO_BE_CONFIRMED, overdue = false,
                ),
                ApiLaunch(
                    id = "3", name = "Falcon Heavy | Synthetic TBC", status = "To Be Confirmed",
                    targetTime = Instant.parse("2027-01-15T00:00:00Z"), targetTimePrecision = "Month",
                    dateTbd = true, timeTbd = false, windowEnd = Instant.parse("2027-01-15T00:00:00Z"),
                    rocket = "Falcon Heavy", padName = "Launch Complex 39A",
                    padPosition = GeoPoint(28.60822681, -80.60428186),
                    state = LaunchState.TO_BE_CONFIRMED, overdue = false,
                ),
            ),
            response.launches,
        )
    }

    @Test
    fun theDocumentedListLandsInTheRightGroups() {
        val launches = LaunchListJson.parse(ApiDocExamples.body("/launches"), serverTime).launches
        val rows = LaunchTiming.rows(launches, serverTime, LaunchListSettings().recentFor)

        assertEquals(
            listOf("1" to LaunchGroup.NEXT_UP, "2" to LaunchGroup.NEXT_UP, "3" to LaunchGroup.DATE_TBD),
            rows.map { it.launch.id to it.group },
        )
    }
}
