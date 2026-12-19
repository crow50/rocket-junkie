package app.rocketjunkie.alerts

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Seam: reading an FCM data message (string keys and values) into a [LaunchUpdate]. */
class LaunchDataMessageTest {
    @Test
    fun readsAFullLaunchMessage() {
        val message = mapOf(
            "launchId" to "f3a1c9e2-7b44-4d1e-9a0c-2d5b8e6f1a11",
            "name" to "Falcon 9 | Starlink 12-3",
            "status" to "Go for Launch",
            "targetTime" to "2027-03-05T12:00:00Z",
            "targetTimePrecision" to "Second",
        )

        assertEquals(
            LaunchUpdate(
                launchId = "f3a1c9e2-7b44-4d1e-9a0c-2d5b8e6f1a11",
                name = "Falcon 9 | Starlink 12-3",
                status = "Go for Launch",
                targetTime = Instant.parse("2027-03-05T12:00:00Z"),
                targetTimePrecision = "Second",
            ),
            LaunchUpdate.fromDataMessage(message),
        )
    }

    @Test
    fun messageWithoutATargetTimeIsReadWithNoTime() {
        val message = mapOf("launchId" to "l-2", "name" to "Electron | Owl Night Long", "status" to "To Be Determined")

        assertEquals(
            LaunchUpdate("l-2", "Electron | Owl Night Long", "To Be Determined", targetTime = null, targetTimePrecision = null),
            LaunchUpdate.fromDataMessage(message),
        )
    }

    /** The backend sends an empty string for what it does not know, since an FCM data value is always a string. */
    @Test
    fun emptyValuesMeanNoTimeAndNoPrecision() {
        val message = mapOf(
            "type" to "launch-update", "launchId" to "7", "name" to "Electron | Owl Night Long",
            "status" to "To Be Determined", "targetTime" to "", "targetTimePrecision" to "",
        )

        assertEquals(
            LaunchUpdate("7", "Electron | Owl Night Long", "To Be Determined", targetTime = null, targetTimePrecision = null),
            LaunchUpdate.fromDataMessage(message),
        )
    }

    @Test
    fun aMessageOfAnotherTypeIsIgnored() {
        val message = mapOf("type" to "something-new", "launchId" to "7", "name" to "Falcon 9", "status" to "Go for Launch")

        assertNull(LaunchUpdate.fromDataMessage(message))
    }

    @Test
    fun messageThatIsNotAboutALaunchIsIgnored() {
        assertNull(LaunchUpdate.fromDataMessage(mapOf("name" to "Falcon 9 | Starlink 12-3", "status" to "Go for Launch")))
    }

    @Test
    fun messageWithAnUnreadableTargetTimeIsIgnored() {
        val message = mapOf("launchId" to "l-3", "name" to "Vulcan | USSF-106", "status" to "Go for Launch", "targetTime" to "soon")

        assertNull(LaunchUpdate.fromDataMessage(message))
    }
}
