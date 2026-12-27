package app.rocketjunkie.launchlist

import app.rocketjunkie.visibility.GeoPoint
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.util.Locale

/** Seam: reading `GET /launches` (docs/api.md) into what the screen uses. */
@RunWith(RobolectricTestRunner::class)
class LaunchListJsonTest {
    private fun launch(id: String) = parsedFixture().launches.single { it.id == id }

    @Test
    fun readsTheListAndItsFreshness() {
        val parsed = parsedFixture()
        assertEquals(Instant.parse("2026-12-14T11:48:00Z"), parsed.dataAsOf)
        assertEquals(17, parsed.launches.size)
        val first = launch("1")
        assertEquals("Hour precision, Go", first.name)
        assertEquals("Falcon 9 Block 5", first.rocket)
        assertEquals("Space Launch Complex 40", first.padName)
        assertEquals("Go for Launch", first.status)
        assertEquals(LaunchState.GO, first.state)
    }

    @Test
    fun theStripsWatchLinkAndLiveStreamAgreeWithThePickersDefaultForThePhonesLanguage() {
        // Ariane 62's shape: the API ranks the French stream first.
        fun stream(id: String, language: String) =
            """{"id":"$id","url":"https://youtu.be/$id","language":"$language","playbackKind":"youtube","live":true,"hidden":false,"provenance":{"class":"Asserted"}}"""
        val body = """{"dataAsOf":null,"launches":[{"id":"x","name":"X","streams":[${stream("fr", "French")},${stream("en", "English")}]}]}"""
        fun parsed(phone: Locale) = LaunchListJson.parse(body, NOW, listOf(phone)).launches.single()

        assertEquals("https://youtu.be/en", parsed(Locale.ENGLISH).watchUrl)
        assertEquals("en", parsed(Locale.ENGLISH).liveStreamId)
        assertEquals("https://youtu.be/fr", parsed(Locale.FRENCH).watchUrl)
        assertEquals("fr", parsed(Locale.FRENCH).liveStreamId)
    }

    // #90, US EVA-103's shape: the publisher's page is ranked first and the same broadcast on YouTube second.
    @Test
    fun theCardsWatchStreamIsTheFirstThatPlaysInTheAppWhileTheWatchUrlStaysTheFirstListed() {
        fun stream(id: String, url: String, kind: String) =
            """{"id":"$id","url":"$url","language":"English","playbackKind":"$kind","live":true,"hidden":false,"provenance":{"class":"Asserted"}}"""
        val body = """{"dataAsOf":null,"launches":[{"id":"x","name":"X","streams":[${stream("page", "https://plus.nasa.gov/scheduled-video/x/", "open_link")},${stream("yt", "https://www.youtube.com/watch?v=HTJjdMPllkQ", "youtube")}]}]}"""
        val launch = LaunchListJson.parse(body, NOW, listOf(Locale.ENGLISH)).launches.single()

        assertEquals("https://plus.nasa.gov/scheduled-video/x/", launch.watchUrl)
        assertEquals("yt", launch.watchStreamId)
    }

    @Test
    fun noWatchStreamWhenNoneCanPlayInTheAppOrTheVideoIdCannotBeRead() {
        val body = """{"dataAsOf":null,"launches":[{"id":"x","name":"X","streams":[
            {"id":"a","url":"https://example.test/s","language":"English","playbackKind":"open_link","hidden":false,"provenance":{"class":"Asserted"}},
            {"id":"b","url":"https://www.youtube.com/@agency","language":"English","playbackKind":"youtube","hidden":false,"provenance":{"class":"Asserted"}}]}]}"""
        assertEquals(null, LaunchListJson.parse(body, NOW, listOf(Locale.ENGLISH)).launches.single().watchStreamId)
    }

    @Test
    fun readsThePadsForecastCloudWhenTheApiGivesOneAndIgnoresOneItCannotRead() {
        fun weather(json: String) = LaunchListJson.parse(
            """{"dataAsOf":null,"launches":[{"id":"x","name":"X","weather":$json}]}""",
            NOW,
        ).launches.single().padWeather

        assertEquals(
            PadWeather(56, Instant.parse("2026-12-14T06:00:00Z"), "MET Norway", "Weather data from MET Norway, CC BY 4.0"),
            weather("""{"skyCoverPercent":55.6,"forecastFor":"2026-12-14T06:00:00.000Z","source":"MET Norway","credit":"Weather data from MET Norway, CC BY 4.0"}"""),
        )
        assertNull(weather("null"))
        assertNull(weather("""{"skyCoverPercent":120,"forecastFor":"2026-12-14T06:00:00Z","source":"X"}"""))
        assertNull(weather("""{"skyCoverPercent":10,"forecastFor":"soon","source":"X"}"""))
        assertNull(weather("""{"skyCoverPercent":10,"forecastFor":"2026-12-14T06:00:00Z"}"""))
    }

    @Test
    fun theApisOverdueAfterDecidesOverdueAgainstTheServersTime() {
        fun overdue(after: String, server: String) = LaunchListJson.parse(
            """{"dataAsOf":null,"serverTime":"$server","launches":[{"id":"x","name":"X","status":"Go for Launch","state":"go","targetTime":"2026-12-14T10:00:00Z","targetTimePrecision":"Minute","overdueAfter":$after}]}""",
            NOW,
        ).launches.single().overdue

        assertFalse(overdue("\"2026-12-14T12:00:00.000Z\"", "2026-12-14T11:59:59Z"))
        assertTrue(overdue("\"2026-12-14T12:00:00.000Z\"", "2026-12-14T12:00:00Z")) // at the instant
        assertTrue(overdue("\"2026-12-14T12:00:00.000Z\"", "2026-12-14T13:00:00Z"))
        assertFalse(overdue("null", "2030-01-01T00:00:00Z")) // never
    }

    @Test
    fun aLaunchWithoutAStateIsUnknownAndNeverOverdueWhateverItsStatusSays() {
        val launch = LaunchListJson.parse(
            """{"dataAsOf":null,"serverTime":"2030-01-01T00:00:00Z","launches":[{"id":"x","name":"X","status":"Launch Successful","targetTime":"2026-12-14T10:00:00Z","targetTimePrecision":"Minute"}]}""",
            NOW,
        ).launches.single()
        assertEquals(LaunchState.UNKNOWN, launch.state)
        assertEquals("Launch Successful", launch.status) // still shown as given
        assertFalse(launch.overdue)
    }

    @Test
    fun readsThePadsPositionWhenBothCoordinatesAreGiven() {
        assertEquals(GeoPoint(28.56194122, -80.57735736), launch("1").padPosition)
    }

    @Test
    fun aPadWithoutBothCoordinatesHasNoPosition() {
        fun position(pad: String) = LaunchListJson.parse(
            """{"dataAsOf":null,"launches":[{"id":"x","name":"X","pad":$pad}]}""",
            NOW,
        ).launches.single().padPosition
        assertNull(position("null"))
        assertNull(position("""{"name":"P","latitude":28.5,"longitude":null}"""))
        assertNull(position("""{"name":"P","latitude":null,"longitude":-80.5}"""))
        assertNull(position("""{"name":"P"}"""))
        assertEquals(GeoPoint(28.5, -80.5), position("""{"name":"P","latitude":28.5,"longitude":-80.5}"""))
    }

    @Test
    fun usesTheBodysServerTimeWhenThereIsOneAndTheFallbackWhenThereIsNot() {
        assertEquals(NOW, parsedFixture("launches-synthetic.json", at = NOW).serverTime)
        val elsewhere = Instant.parse("2020-01-01T00:00:00Z")
        assertEquals(NOW, parsedFixture("launches-with-server-time.json", at = elsewhere).serverTime)
    }

    @Test
    fun beforeTheFirstPollDataAsOfIsAbsentAndThatIsNotAnError() {
        val parsed = parsedFixture("launches-before-first-poll.json")
        assertNull(parsed.dataAsOf)
        assertTrue(parsed.launches.isEmpty())
    }

    @Test
    fun aScrubOnTheLaunchMakesItScrubbedWhateverItsStatusSays() {
        assertEquals("Go for Launch", launch("11").status)
        assertEquals(LaunchState.SCRUBBED, launch("11").state)
        assertEquals(LaunchState.GO, launch("12").state)
    }

    @Test
    fun theApisStateAndOverdueAfterAreWhatTheLaunchIsRead() {
        assertTrue(launch("15").overdue)
        assertEquals(LaunchState.GO, launch("15").state)
    }

    @Test
    fun overdueAfterOfTheFixtureLaunchesAppliesAtServerTime() {
        assertTrue("target and window passed", launch("14").overdue)
        assertFalse("target time still ahead", launch("16").overdue)
        assertFalse("in flight is never overdue", launch("8").overdue)
        assertFalse("recent success is never overdue", launch("9").overdue)
        assertFalse("a Scrubbed try is never overdue", launch("11").overdue)
        assertFalse("Date TBD is never overdue", launch("6").overdue)
    }

    @Test
    fun theTbdFlagsComeFromTheApi() {
        assertTrue(launch("3").timeTbd && !launch("3").dateTbd)
        assertTrue(launch("6").dateTbd && !launch("6").timeTbd)
        assertTrue(launch("7").dateTbd)
        assertTrue(!launch("1").dateTbd && !launch("1").timeTbd)
    }

    @Test
    fun withoutTheFlagsAnUnrecognisedPrecisionIsDateTbd() {
        val body = """{"dataAsOf":null,"launches":[
            {"id":"a","name":"A","status":"Go for Launch","targetTime":"2027-01-01T00:00:00Z","targetTimePrecision":"Hour"},
            {"id":"b","name":"B","status":"Go for Launch","targetTime":"2027-01-01T00:00:00Z","targetTimePrecision":"Afternoon"},
            {"id":"c","name":"C","status":"Go for Launch","targetTime":"2027-01-01T00:00:00Z","targetTimePrecision":"Sometime Soon"},
            {"id":"d","name":"D","status":"Go for Launch","targetTime":null,"targetTimePrecision":"Hour"}]}"""
        val (a, b, c, d) = LaunchListJson.parse(body, NOW).launches
        assertTrue(!a.dateTbd && !a.timeTbd)
        assertTrue(!b.dateTbd && b.timeTbd)
        assertTrue(c.dateTbd)
        assertTrue("no target time means no countdown", d.dateTbd)
    }

    @Test
    fun aLaunchWeCannotReadDoesNotHideTheRest() {
        val body = """{"dataAsOf":null,"launches":[{"name":"no id"},{"id":"ok","name":"OK"},"junk"]}"""
        assertEquals(listOf("ok"), LaunchListJson.parse(body, NOW).launches.map { it.id })
    }

    @Test(expected = JSONException::class)
    fun aBodyThatIsNotALaunchListIsRejected() {
        LaunchListJson.parse("<html>Bad gateway</html>", NOW)
    }

    @Test
    fun aNextTryNamesTheScrubbedOneItFollows() {
        val body = """{"launches":[{"id":"2","name":"Next try","previousLaunchId":"1"}]}"""

        assertEquals("1", LaunchListJson.parse(body, NOW).launches.single().previousLaunchId)
    }
}
