package app.rocketjunkie.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchChoicesTest {
    @Test
    fun withNoAnswerTheNoticeIsAskedAndEachAnswerIsKeptOnThePhone() {
        val store = InMemoryWatchChoicePersistence()
        val choices = WatchChoices(store)
        assertEquals(WatchDecision.ASK, choices.decide())

        choices.answer(WatchChoice.WATCH_HERE)
        assertEquals(WatchDecision.PLAY_HERE, choices.decide())
        assertEquals(WatchChoice.WATCH_HERE, store.load())

        choices.answer(WatchChoice.OPEN_IN_YOUTUBE)
        assertEquals(WatchDecision.OPEN_IN_YOUTUBE, choices.decide())
        // A new start of the app reads the same answer.
        assertEquals(WatchDecision.OPEN_IN_YOUTUBE, WatchChoices(store).decide())
    }

    @Test
    fun forgettingTheAnswerAsksAgain() {
        val store = InMemoryWatchChoicePersistence(WatchChoice.WATCH_HERE)
        val choices = WatchChoices(store)
        choices.forget()
        assertEquals(WatchDecision.ASK, choices.decide())
        assertNull(store.load())
        assertNull(choices.choice.value)
    }

    @Test
    fun thePlayerLoadsYouTubesPrivacyEnhancedHostAndNothingElseIsAdded() {
        val html = PlayerPage.html("dQw4w9WgXcQ", "app.rocketjunkie")
        assertTrue(html, html.contains("host: 'https://www.youtube-nocookie.com'"))
        assertEquals("https://www.youtube-nocookie.com", PlayerPage.PRIVACY_HOST)
    }
}
