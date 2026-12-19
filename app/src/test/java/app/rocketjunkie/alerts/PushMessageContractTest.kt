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
    private fun backendMessage(): Map<String, String> {
        // Gradle runs unit tests from the app module.
        val file = File("../backend/test/fixtures/push/launch-update.json")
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
}
