package app.rocketjunkie.launches

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: reading a `GET /launches` body. Expected values are literals from docs/api.md. */
@RunWith(RobolectricTestRunner::class)
class LaunchListParsingTest {
    @Test
    fun readsTheDocumentedListExample() {
        val list = LaunchList.parse(ApiDocExamples.body("/launches"))

        assertEquals(Instant.parse("2026-12-10T12:00:00Z"), list.dataAsOf)
        assertEquals(
            listOf(
                Launch(
                    id = "1", name = "Falcon 9 Block 5 | Starlink Group 12-1", status = "Go for Launch",
                    targetTime = Instant.parse("2026-12-12T03:15:00Z"), dateTbd = false, timeTbd = false,
                    agency = "SpaceX", pad = "Space Launch Complex 40",
                ),
                Launch(
                    id = "2", name = "Electron | Synthetic Payload A", status = "To Be Determined",
                    targetTime = Instant.parse("2026-12-20T00:00:00Z"), dateTbd = false, timeTbd = true,
                    agency = "Rocket Lab", pad = "Launch Complex 39A",
                ),
                Launch(
                    id = "3", name = "Falcon Heavy | Synthetic TBC", status = "To Be Confirmed",
                    targetTime = Instant.parse("2027-01-15T00:00:00Z"), dateTbd = true, timeTbd = false,
                    agency = "SpaceX", pad = "Launch Complex 39A",
                ),
            ),
            list.launches,
        )
    }

    @Test
    fun beforeAnyPollThereIsNoDataAsOf() {
        val list = LaunchList.parse("""{"dataAsOf": null, "launches": []}""")

        assertEquals(null, list.dataAsOf)
        assertEquals(emptyList<Launch>(), list.launches)
    }
}
