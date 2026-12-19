package app.rocketjunkie.alerts

import java.io.File
import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: the message the backend sends and the phone reads. The file is the FCM request body that the
 * backend's own test (backend/test/push-message.test.ts) builds and checks, so a change to one side
 * that the other cannot read fails here (docs/push.md).
 */
@RunWith(RobolectricTestRunner::class)
class PushMessageContractTest {
    private fun backendMessage(fixture: String = "launch-update.json"): Map<String, String> {
        // Gradle runs unit tests from the app module.
        val file = File("../backend/test/fixtures/push/$fixture")
        val data = JSONObject(file.readText()).getJSONObject("message").getJSONObject("data")
        return data.keys().asSequence().associateWith { data.getString(it) }
    }

    @Test
    fun theAppReadsWhatTheBackendSends() {
        assertEquals(
            LaunchUpdate(
                launchId = "7",
                name = "Falcon 9 Block 5 | Starlink Group 12-1",
                status = "To Be Confirmed",
                targetTime = Instant.parse("2026-12-13T03:15:00Z"),
                targetTimePrecision = "Minute",
            ),
            LaunchUpdate.fromDataMessage(backendMessage()),
        )
    }

    @Test
    fun aStreamGoingLiveReadsAsAStreamChangeAndAnAlertForTheLaunchItNames() {
        val data = backendMessage("launch-update-stream-live.json")
        val scheduler = FakeAlertScheduler()
        val streams = FakeStreams().apply { byLaunch["7"] = listOf(apiStream("s1", live = true)) }
        val alerts = LaunchAlerts(FakeFollows("7"), scheduler, InMemoryLaunchMemory()) { emptyList() }

        PushMessages(alerts, StreamAlerts(FakeFollows("7"), streams, InMemoryStreamLedger(), scheduler)).onMessage(data)

        assertEquals("stream-live", data["change"])
        assertEquals(listOf(StreamWentLive("7", "Falcon 9 Block 5 | Starlink Group 12-1", "s1", "SpaceX webcast", false)), scheduler.posted)
    }
}
