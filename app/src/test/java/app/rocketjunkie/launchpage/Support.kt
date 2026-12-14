package app.rocketjunkie.launchpage

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import app.rocketjunkie.launchlist.CachedLaunches
import app.rocketjunkie.launchlist.DataFreshness
import app.rocketjunkie.launchlist.FetchResult
import app.rocketjunkie.launchlist.MemoryCache
import app.rocketjunkie.launchlist.NOW
import app.rocketjunkie.launchlist.fixture
import app.rocketjunkie.launchlist.parsedFixture

fun detailFresh(name: String, etag: String? = "\"d1\"") = FetchResult.Fresh(fixture(name), etag, NOW)

/** Answers per Launch id, and records what was asked. An id without an answer is a 404. */
class FakeDetailSource(vararg answers: Pair<String, FetchResult>) : LaunchDetailSource {
    val answers = answers.toMap().toMutableMap()

    /** (id, ETag sent) of each request. */
    val asked = mutableListOf<Pair<String, String?>>()

    /** Set to make every request fail to reach the server. */
    var offline = false

    override fun fetch(id: String, etag: String?): FetchResult {
        asked += id to etag
        if (offline) return FetchResult.Unavailable(offline = true)
        return answers[id] ?: FetchResult.NotFound
    }
}

class MemoryDetailCache : LaunchDetailCache {
    val saved = mutableMapOf<String, CachedLaunches>()
    override fun load(id: String) = saved[id]
    override fun save(id: String, cached: CachedLaunches) {
        saved[id] = cached
    }

    override fun remove(id: String) {
        saved -= id
    }
}

/** The list's cache holding the list fixture, `dataAsOf` 11:48. */
fun listCache(name: String = "launches-synthetic.json"): MemoryCache {
    val parsed = parsedFixture(name)
    val freshness = DataFreshness(parsed.dataAsOf, parsed.serverTime, fetchedElapsedMillis = 1_000, fetchedWall = NOW)
    return MemoryCache(CachedLaunches(fixture(name), "\"l1\"", freshness))
}

/** Every text on screen, each as its own entry. */
fun ComposeTestRule.allTexts(): List<String> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .flatMap { node -> node.config[SemanticsProperties.Text].map { it.text } }
