package app.rocketjunkie.launchlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.events.LiveEvent
import app.rocketjunkie.events.eventPageKey
import app.rocketjunkie.theme.Pill
import app.rocketjunkie.theme.Sky
import app.rocketjunkie.theme.SkyDim
import app.rocketjunkie.theme.SkyText

private val ItemWidth = 240.dp
private val LiveRed = Color(0xFFD32F2F)

/**
 * The strip at the top of the list: Launches with a Stream live now, then the next few. It scrolls
 * sideways, and every item is one tap from where it leads. Its timing is the list rows' own.
 */
@Composable
internal fun StripView(
    items: List<StripItem>,
    display: TimeDisplay,
    onOpen: (String) -> Unit,
    onWatch: (launchId: String, streamId: String) -> Unit,
    /** Events with a live Stream (#29); a tap opens the Event's page already playing it. */
    liveEvents: List<LiveEvent> = emptyList(),
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .semantics { testTag = LaunchListTags.STRIP }
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        for (live in liveEvents) LiveEventItem(live, onClick = { onWatch(eventPageKey(live.event.id), live.streamId) })
        for (item in items) {
            when (item) {
                is StripItem.Live -> LiveItem(item, onClick = { onWatch(item.launch.id, item.streamId) })
                is StripItem.Next -> NextItem(item.row, display, onClick = { onOpen(item.launch.id) })
            }
        }
    }
}

@Composable
private fun LiveItem(item: StripItem.Live, onClick: () -> Unit) {
    val launch = item.launch
    Box(
        modifier = Modifier
            .width(ItemWidth)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { testTag = LaunchListTags.STRIP_PREFIX + launch.id },
    ) {
        Sky(launch.id.hashCode(), Modifier.matchParentSize())
        CompositionLocalProvider(LocalContentColor provides SkyText) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(stringResource(R.string.strip_live_now), LiveRed)
                Text(launch.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val where = listOfNotNull(launch.rocket, launch.padName).joinToString(" · ")
                if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.bodySmall, color = SkyDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LiveEventItem(live: LiveEvent, onClick: () -> Unit) {
    val event = live.event
    Box(
        modifier = Modifier
            .width(ItemWidth)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { testTag = LaunchListTags.EVENT_STRIP_PREFIX + event.id },
    ) {
        Sky(event.id.hashCode(), Modifier.matchParentSize())
        CompositionLocalProvider(LocalContentColor provides SkyText) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(stringResource(R.string.strip_live_now), LiveRed)
                Text(event.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val where = listOfNotNull(event.typeName?.let { if (it == "EVA") stringResource(R.string.event_type_eva) else it }, event.location).joinToString(" · ")
                if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.bodySmall, color = SkyDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun NextItem(row: LaunchRow, display: TimeDisplay, onClick: () -> Unit) {
    val launch = row.launch
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.width(ItemWidth)) {
        Column(
            modifier = Modifier
                .clickable(onClick = onClick)
                .semantics(mergeDescendants = true) { testTag = LaunchListTags.STRIP_PREFIX + launch.id }
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(stringResource(R.string.strip_next_up), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(launch.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            RowTimingText(row.timing, display)
        }
    }
}
