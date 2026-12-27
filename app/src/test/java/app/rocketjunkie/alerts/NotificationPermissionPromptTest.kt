package app.rocketjunkie.alerts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #91: explain first, ask Android once, and ask again after "Maybe later" at most one more time. */
@RunWith(RobolectricTestRunner::class)
class NotificationPermissionPromptTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun prompt() = NotificationPermissionPrompt(context)

    @Test
    fun theFirstTimeItExplainsAndNobodyHasHadTheirSayYet() {
        assertTrue(prompt().shouldExplain())
        assertFalse(prompt().answered())
    }

    @Test
    fun maybeLaterTwiceStopsAskingButTheNoticeIsFairAfterTheFirst() {
        prompt().declined()
        assertTrue(prompt().shouldExplain())
        assertTrue(prompt().answered())

        prompt().declined()
        assertFalse(prompt().shouldExplain())
    }

    @Test
    fun onceAndroidHasBeenAskedItIsNeverAskedAgain() {
        prompt().markAsked()
        assertFalse(prompt().shouldExplain())
        assertTrue(prompt().answered())
    }
}
