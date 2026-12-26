package app.rocketjunkie.imagery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.rocketjunkie.R
import app.rocketjunkie.launchlist.TimeDisplay
import app.rocketjunkie.launchpage.Muted
import app.rocketjunkie.launchpage.Why
import app.rocketjunkie.launchpage.WhyButton
import app.rocketjunkie.launchpage.openWebPage
import app.rocketjunkie.theme.SectionLabel
import coil3.compose.AsyncImage

/**
 * Whether the pictures themselves are fetched. The tests turn it off, so that no test touches the network; the section then
 * draws a plain box in each picture's place, with the same description and a `picture:<url>` test tag.
 */
val LocalLoadPictures = staticCompositionLocalOf { true }

/** What a page's pictures matched: a Launch (by its mission) or an Event, which words the "Why am I seeing this?" text. */
enum class NasaSubject { LAUNCH, EVENT }

/** The key of a picture's explanation among a page's whys. */
internal fun nasaWhyKey(image: NasaImage) = "nasa:${image.id}"

/**
 * The "Why am I seeing this?" of each picture: that it matched by name and date, with the rule's inputs, and when it was
 * retrieved (the sheet's own line). It says the match is ours, not NASA's statement.
 */
@Composable
internal fun nasaWhys(images: List<NasaImage>, subject: NasaSubject, display: TimeDisplay): Map<String, Why> {
    val statement = stringResource(if (subject == NasaSubject.LAUNCH) R.string.statement_nasa_launch else R.string.statement_nasa_event)
    return images.associate { image ->
        val inputs = image.inputs
        val evidence = if (inputs == null) null else {
            val form = nameFormWords(inputs.nameForm)
            if (form == null || inputs.windowStart == null || inputs.windowEnd == null || inputs.anchor == null) {
                stringResource(R.string.nasa_evidence_unknown, inputs.keyword, inputs.name, inputs.credit)
            } else {
                stringResource(
                    R.string.nasa_evidence,
                    inputs.keyword, form, inputs.name, display.date(inputs.windowStart), display.date(inputs.windowEnd), display.dateTime(inputs.anchor), inputs.credit,
                )
            }
        }
        // A matched (Derived) item's sheet shows the evidence, not the statement a source would make, so the statement that the
        // match is ours goes first in the evidence.
        nasaWhyKey(image) to Why(image.title, image.provenance, evidence = listOfNotNull(statement, evidence).joinToString(" "))
    }
}

@Composable
private fun nameFormWords(form: String): String? = when (form) {
    "mission-name" -> stringResource(R.string.nasa_form_mission_name)
    "mission-name-without-parenthesis" -> stringResource(R.string.nasa_form_mission_name_without_parenthesis)
    "mission-name-parenthesis-text" -> stringResource(R.string.nasa_form_mission_name_parenthesis_text)
    "event-name" -> stringResource(R.string.nasa_form_event_name)
    "related-mission-name" -> stringResource(R.string.nasa_form_related_mission_name)
    "related-mission-name-without-parenthesis" -> stringResource(R.string.nasa_form_related_mission_name_without_parenthesis)
    "related-mission-name-parenthesis-text" -> stringResource(R.string.nasa_form_related_mission_name_parenthesis_text)
    else -> null
}

/**
 * "From NASA": a strip of thumbnails, each credited and opening a full-size view, with the line that NASA does not endorse
 * Rocket Junkie. Nothing at all when there are no pictures: no placeholder, no empty heading.
 */
@Composable
fun NasaSection(images: List<NasaImage>, onWhy: (NasaImage) -> Unit) {
    if (images.isEmpty()) return
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    SectionLabel(stringResource(R.string.section_from_nasa))
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        images.forEach { image -> Thumbnail(image, onOpen = { openId = image.id }, onWhy = { onWhy(image) }) }
    }
    Muted(stringResource(R.string.nasa_no_endorsement))
    images.firstOrNull { it.id == openId }?.let { image ->
        FullSize(image, onClose = { openId = null }, onWhy = { onWhy(image) })
    }
}

@Composable
private fun Thumbnail(image: NasaImage, onOpen: () -> Unit, onWhy: () -> Unit) {
    Column(modifier = Modifier.width(176.dp)) {
        val open = stringResource(R.string.nasa_open_picture, image.title)
        Picture(
            image.thumbnailUrl,
            description = image.title,
            ratio = ratioOf(image),
            scale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = open, onClick = onOpen),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.nasa_credit, image.credit),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(top = 4.dp),
            )
            WhyButton(image.title, onWhy)
        }
    }
}

/** The picture at full size, with its title, date, credit linked to its page in the library, and its explanation. */
@Composable
private fun FullSize(image: NasaImage, onClose: () -> Unit, onWhy: () -> Unit) {
    val uris = LocalUriHandler.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onClose) { Text(stringResource(R.string.nasa_close)) }
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Picture(image.imageUrl, description = image.title, ratio = ratioOf(image), scale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
                }
                Text(image.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                // The credit is a link to the picture's page in the library, as NASA's rules ask us to credit it.
                Text(
                    stringResource(R.string.nasa_credit, image.credit),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { uris.openWebPage(image.libraryUrl) },
                )
                Text(stringResource(R.string.nasa_open_library), color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { uris.openWebPage(image.libraryUrl) })
                Muted(stringResource(R.string.nasa_no_endorsement))
                TextButton(onClick = onWhy, modifier = Modifier.padding(bottom = 16.dp)) { Text(stringResource(R.string.nasa_why)) }
            }
        }
    }
}

private fun ratioOf(image: NasaImage): Float {
    val w = image.width
    val h = image.height
    return if (w != null && h != null && w > 0 && h > 0) w.toFloat() / h else 3f / 2f
}

/** One picture, loaded from [url] (NASA's storage) unless [LocalLoadPictures] is off. */
@Composable
private fun Picture(url: String, description: String, ratio: Float, scale: ContentScale, modifier: Modifier) {
    val shape = modifier.aspectRatio(ratio).testTag("picture:$url")
    if (LocalLoadPictures.current) {
        AsyncImage(model = url, contentDescription = description, contentScale = scale, modifier = shape)
    } else {
        Box(shape.background(MaterialTheme.colorScheme.surfaceVariant).semantics { contentDescription = description })
    }
}
