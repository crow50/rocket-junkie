package app.rocketjunkie.launches

import java.io.File

/**
 * The read API's examples in docs/api.md, which the backend's contract test keeps equal to what the
 * Worker returns. The app's tests use them as fixtures, so they need no backend.
 */
object ApiDocExamples {
    private val doc: String by lazy { File("../docs/api.md").readText() }

    /** The JSON body documented for `GET <path>`. */
    fun body(path: String): String {
        val pattern = Regex("<!-- example: GET ${Regex.escape(path)} -->\\s*```json\\n([\\s\\S]*?)\\n```")
        return pattern.find(doc)?.groupValues?.get(1) ?: error("No example for GET $path in docs/api.md")
    }
}
