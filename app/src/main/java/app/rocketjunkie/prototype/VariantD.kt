// PROTOTYPE (issue #53), throwaway. D "Watch": the Stream leads every screen.
package app.rocketjunkie.prototype

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rocketjunkie.launchlist.LaunchGroup
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ListD(items: List<Item>, words: Words, age: String, flight: Flight? = null, now: Instant = Instant.EPOCH, onOpen: (String) -> Unit) {
    val spotlit = items.firstOrNull { it.launch.id == flight?.launchId }
    val hero = spotlit ?: items.firstOrNull { it.row.group == LaunchGroup.NEXT_UP }
    val rest = items.filter { it != hero }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 96.dp)) {
        item {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(bottom = 12.dp)) {
                Text("Rocket Junkie", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                Text(age, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        hero?.let {
            item {
                if (flight != null && it == spotlit) Spotlight(it, flight, now) { onOpen(it.launch.id) }
                else Hero(it, words, onOpen)
            }
        }
        var last: LaunchGroup? = null
        rest.forEach { item ->
            if (item.row.group != last) {
                last = item.row.group
                val title = when (item.row.group) {
                    LaunchGroup.NEXT_UP -> "Later"
                    LaunchGroup.DATE_TBD -> "Date not set"
                    LaunchGroup.RECENT -> "Recently flown"
                }
                item(key = "g-$title") { SectionLabel(title) }
            }
            item(key = item.launch.id) { RowD(item, words, onOpen) }
        }
    }
}

@Composable
private fun Hero(item: Item, words: Words, onOpen: (String) -> Unit) {
    val l = item.launch
    val uris = LocalUriHandler.current
    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable { onOpen(l.id) }) {
        Sky(l.id.hashCode(), Modifier.matchParentSize())
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("NEXT UP", Color.White.copy(alpha = 0.16f))
                Pill(l.status ?: "Unknown", statusColour(l.state))
            }
            Spacer(Modifier.height(18.dp))
            Text(l.name, color = SkyText, fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
            Text(l.padName ?: "", color = SkyDim, fontSize = 13.sp)
            BigCountdown(item.row.timing, SkyText, SkyDim)
            Text(words.whenIs(l), color = SkyText, fontSize = 15.sp)
            val stream = item.streams.firstOrNull()
            if (stream != null) {
                Button(onClick = { uris.openUri(stream.url) }, colors = ButtonDefaults.buttonColors(containerColor = Flame, contentColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                    Text("▶  ${watchWord(l)}", fontWeight = FontWeight.Bold)
                }
            } else {
                Surface(color = Color.White.copy(alpha = 0.10f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("No stream listed yet", color = SkyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(noStreamText(l), color = SkyDim, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowD(item: Item, words: Words, onOpen: (String) -> Unit) {
    val l = item.launch
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(modifier = Modifier.clickable { onOpen(l.id) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            DateBlock(item)
            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(l.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(words.whenShort(l), roughly(item.row.timing)).joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dot(statusColour(l.state))
                    Text(l.status ?: "Unknown", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.streams.isNotEmpty()) Text("▶ Stream", fontSize = 12.sp, color = Flame, fontWeight = FontWeight.Bold)
                }
            }
            Text("›", fontSize = 26.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DateBlock(item: Item) {
    val l = item.launch
    val t = l.targetTime
    val zone = if (l.timeTbd || l.dateTbd) ZoneId.of("UTC") else ZoneId.systemDefault()
    val month = t?.let { DateTimeFormatter.ofPattern("MMM", Locale.getDefault()).withZone(zone).format(it).uppercase() } ?: "TBD"
    val day = if (t == null || l.dateTbd) "··" else DateTimeFormatter.ofPattern("d").withZone(zone).format(t)
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.width(52.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 8.dp)) {
            Text(month, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(day, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun WatchPanel(p: PageData) {
    val l = p.detail.launch
    val uris = LocalUriHandler.current
    val stream = p.detail.streams.firstOrNull { !it.hidden }
    Box(
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(20.dp))
            .clickable(enabled = stream != null) { stream?.let { uris.openUri(it.url) } },
    ) {
        Sky(l.id.hashCode(), Modifier.matchParentSize())
        Column(modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (stream != null) {
                PlayBadge(68)
                Text(watchWord(l), color = SkyText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            } else {
                Text("No stream listed yet", color = SkyText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(noStreamText(l), color = SkyDim, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        if (stream != null) {
            Row(modifier = Modifier.align(Alignment.BottomStart).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stream.title ?: "Stream", color = SkyText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(stream.publisher, stream.language).joinToString(" · "), color = SkyDim, fontSize = 11.sp)
                }
                Info(why(stream), p.onWhy)
            }
        }
        if (stream?.live == true) Box(Modifier.align(Alignment.TopStart).padding(12.dp)) { Pill("● LIVE", Color(0xFFD32F2F)) }
    }
}

@Composable
private fun Fact(label: String, value: String, modifier: Modifier, action: (@Composable () -> Unit)? = null) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label.uppercase(), fontSize = 11.sp, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            action?.invoke()
        }
    }
}

@Composable
private fun LinkRowD(mark: String, title: String, under: String, url: String, why: Why, onWhy: (Why) -> Unit) {
    val uris = LocalUriHandler.current
    Row(modifier = Modifier.fillMaxWidth().clickable { uris.openUri(url) }.padding(start = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = CircleShape, modifier = Modifier.size(36.dp)) {
            Box(contentAlignment = Alignment.Center) { Text(mark, fontWeight = FontWeight.Bold) }
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, fontSize = 15.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(under, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Info(why, onWhy)
    }
}

@Composable
fun PageD(p: PageData, flight: Flight? = null) {
    val d = p.detail
    val l = d.launch
    val uris = LocalUriHandler.current
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextButton(onClick = p.onBack, contentPadding = PaddingValues(0.dp)) { Text("‹ Launches") }
        Text(l.name, fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.ExtraBold)
        if (flight != null) {
            // In its window the spotlight takes the place of the player and countdown.
            Spotlight(Item(app.rocketjunkie.launchlist.LaunchRow(l, LaunchGroup.NEXT_UP, p.timing), d), flight, p.now, onOpen = null)
            FlightPlanList(flight, p.now)
        } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill(l.status ?: "Unknown", statusColour(l.state)) }
        WatchPanel(p)
        BigCountdown(p.timing, MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.onSurfaceVariant)
        Text(p.words.whenIs(l), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            listOfNotNull(p.words.window(d)?.let { "Window $it" }, p.words.precision(l)).joinToString("\n"),
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        }

        val others = d.streams.filterNot { it.hidden }.drop(1)
        if (others.isNotEmpty()) {
            SectionLabel("Other streams")
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp)) {
                Column { others.forEach { LinkRowD("▶", it.title ?: "Stream", listOfNotNull(it.publisher, it.language).joinToString(" · "), it.url, why(it), p.onWhy) } }
            }
        }

        SectionLabel("The mission")
        Fact(d.mission ?: "Mission", d.missionDescription ?: "No description yet.", Modifier.fillMaxWidth())
        Fact("Rocket", listOfNotNull(l.rocket, d.agency?.let { "Flown by $it" }).joinToString("\n").ifEmpty { "Unknown" }, Modifier.fillMaxWidth())
        val map = d.references.firstOrNull { it.about == "pad" && it.kind == "map" }
        Fact("Lifts off from", l.padName ?: "Unknown", Modifier.fillMaxWidth(), action = map?.let {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Open map ↗", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).clickable { uris.openUri(it.url) }.padding(vertical = 8.dp))
                    Info(why(it), p.onWhy)
                }
            }
        })

        val pages = d.references.filter { it != map }
        if (pages.isNotEmpty()) {
            SectionLabel("Read up")
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp)) {
                Column {
                    pages.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        LinkRowD(if (r.kind == "wikipedia") "W" else "↗", r.aboutName ?: typeName(r), typeName(r), r.url, why(r), p.onWhy)
                    }
                }
            }
        }
    }
}
