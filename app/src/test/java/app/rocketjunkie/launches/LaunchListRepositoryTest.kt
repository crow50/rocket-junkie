package app.rocketjunkie.launches

import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Seam: loading the Launch list. The network is faked (it is the system boundary); the cache is the
 * real on-device one. Bodies are the docs/api.md examples.
 */
@RunWith(RobolectricTestRunner::class)
class LaunchListRepositoryTest {
    private val body = ApiDocExamples.body("/launches")
    private val cache = LaunchListCache(ApplicationProvider.getApplicationContext())

    /** A network that answers each request with the next of [answers], recording what it was sent. */
    private class FakeNetwork(vararg answers: FetchResult) : LaunchListFetcher {
        private val queue = ArrayDeque(answers.toList())
        val sentEtags = mutableListOf<String?>()

        override fun fetch(ifNoneMatch: String?): FetchResult {
            sentEtags += ifNoneMatch
            return queue.removeFirst()
        }
    }

    private val unreachable = FetchResult.Unreachable(IOException("no route to host"))

    @Test
    fun aFreshResponseIsShownAndKeptForOfflineUse() {
        val network = FakeNetwork(FetchResult.Ok(body, etag = "\"v1\""), unreachable)
        val repository = LaunchListRepository(network, cache)

        assertEquals(LaunchListState.Loaded(LaunchList.parse(body), offline = false), repository.load())
        assertEquals(LaunchListState.Loaded(LaunchList.parse(body), offline = true), repository.load())
    }

    @Test
    fun unreachableWithNothingSavedIsAnOfflineFailure() {
        val repository = LaunchListRepository(FakeNetwork(unreachable), cache)

        assertEquals(LaunchListState.Failed(offline = true), repository.load())
    }

    @Test
    fun aServerErrorWithNothingSavedIsAFailureButNotOffline() {
        val repository = LaunchListRepository(FakeNetwork(FetchResult.HttpError(500)), cache)

        assertEquals(LaunchListState.Failed(offline = false), repository.load())
    }

    @Test
    fun aServerErrorShowsTheSavedListWithoutClaimingToBeOffline() {
        val network = FakeNetwork(FetchResult.Ok(body, etag = "\"v1\""), FetchResult.HttpError(500))
        val repository = LaunchListRepository(network, cache)
        repository.load()

        assertEquals(LaunchListState.Loaded(LaunchList.parse(body), offline = false), repository.load())
    }

    @Test
    fun revalidatesWithTheSavedEtagAndANotModifiedAnswerShowsTheSavedList() {
        val network = FakeNetwork(FetchResult.Ok(body, etag = "\"v1\""), FetchResult.NotModified)
        val repository = LaunchListRepository(network, cache)
        repository.load()

        assertEquals(LaunchListState.Loaded(LaunchList.parse(body), offline = false), repository.load())
        assertEquals(listOf(null, "\"v1\""), network.sentEtags)
    }

    @Test
    fun aBodyThatIsNotALaunchListIsAServerErrorAndDoesNotReplaceTheSavedOne() {
        val network = FakeNetwork(
            FetchResult.Ok(body, etag = "\"v1\""),
            FetchResult.Ok("<html>Bad gateway</html>", etag = "\"bad\""),
            unreachable,
        )
        val repository = LaunchListRepository(network, cache)
        repository.load()

        assertEquals(LaunchListState.Loaded(LaunchList.parse(body), offline = false), repository.load())
        assertEquals(LaunchListState.Loaded(LaunchList.parse(body), offline = true), repository.load())
    }
}
