package app.rocketjunkie.imagery

import app.rocketjunkie.launchlist.LaunchListJson
import app.rocketjunkie.launchlist.LaunchListJson.instant
import app.rocketjunkie.launchlist.LaunchListJson.text
import app.rocketjunkie.launchpage.LaunchDetailJson
import app.rocketjunkie.launchpage.Provenance
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.time.Instant

/** What the rule matched a picture on (docs/api.md, "Images from NASA"): the inputs of the rule that held. */
data class ImageMatchInputs(
    /** The library's keyword that equalled the name. */
    val keyword: String,
    /** The name, or the form of it, the keyword equalled. */
    val name: String,
    /** Which name and which form: `mission-name`, `event-name`, `related-mission-name`... Values not seen before pass through. */
    val nameForm: String,
    val windowStart: Instant?,
    val windowEnd: Instant?,
    /** The Launch's Target time or the Event's date the window is around. */
    val anchor: Instant?,
    val credit: String,
)

/**
 * A picture from NASA's image and video library that matched a Launch or an Event (#31). Metadata only: the app loads
 * [thumbnailUrl] and [imageUrl] straight from NASA's storage, so NASA sees the phone's address (docs/privacy for #26).
 */
data class NasaImage(
    val id: String,
    val title: String,
    val date: Instant?,
    /** As the library gives it, for example "NASA/Jonathan Shaban". Shown as "Image: " and this. */
    val credit: String,
    val thumbnailUrl: String,
    val imageUrl: String,
    val width: Int?,
    val height: Int?,
    /** The picture's page in NASA's library. */
    val libraryUrl: String,
    /** Always Derived: it is our match, not NASA's statement that the picture belongs here. */
    val provenance: Provenance,
    val inputs: ImageMatchInputs?,
)

/** Reads the `images` of `GET /launches/:id` and `GET /events/:id` (docs/api.md). One that cannot be read or shown is left out. */
object NasaImagesJson {
    fun parse(array: JSONArray?): List<NasaImage> = buildList {
        for (i in 0 until (array?.length() ?: 0)) image(array?.optJSONObject(i) ?: continue)?.let(::add)
    }

    private fun image(o: JSONObject): NasaImage? {
        // The pictures are NASA's, over https, from NASA's own hosts: anything else is not loaded or opened.
        val thumbnail = text(o, "thumbnailUrl")?.takeIf(::isNasaUrl) ?: return null
        val image = text(o, "imageUrl")?.takeIf(::isNasaUrl) ?: return null
        val library = text(o, "libraryUrl")?.takeIf(::isNasaUrl) ?: return null
        val credit = text(o, "credit") ?: return null
        return NasaImage(
            id = text(o, "id") ?: return null,
            title = text(o, "title") ?: return null,
            date = instant(o, "date"),
            credit = credit,
            thumbnailUrl = thumbnail,
            imageUrl = image,
            width = (o.opt("width") as? Number)?.toInt(),
            height = (o.opt("height") as? Number)?.toInt(),
            libraryUrl = library,
            provenance = LaunchDetailJson.provenance(o.optJSONObject("provenance")) ?: return null,
            inputs = o.optJSONObject("provenance")?.optJSONObject("inputs")?.let(::inputs),
        )
    }

    private fun inputs(o: JSONObject): ImageMatchInputs? = ImageMatchInputs(
        keyword = text(o, "keyword") ?: return null,
        name = text(o, "name") ?: return null,
        nameForm = text(o, "nameForm") ?: return null,
        windowStart = instant(o, "windowStart"),
        windowEnd = instant(o, "windowEnd"),
        anchor = instant(o, "anchor"),
        credit = text(o, "credit") ?: return null,
    )

    /** An https address on nasa.gov. */
    internal fun isNasaUrl(url: String): Boolean = try {
        val uri = URI(url)
        uri.scheme == "https" && uri.userInfo == null && uri.host?.let { it == "nasa.gov" || it.endsWith(".nasa.gov") } == true
    } catch (e: Exception) {
        false
    }
}
