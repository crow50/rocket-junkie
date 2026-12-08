package app.rocketjunkie

import app.rocketjunkie.placeholder.PlaceholderContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceholderContentTest {
    @Test
    fun titleIsTheAppName() {
        assertEquals("Rocket Junkie", PlaceholderContent.TITLE)
    }

    @Test
    fun subtitleTellsTheOwnerThisIsAScaffold() {
        assertTrue(PlaceholderContent.SUBTITLE.isNotBlank())
    }
}
