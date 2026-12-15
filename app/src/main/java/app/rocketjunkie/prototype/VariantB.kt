// PROTOTYPE (issue #53), throwaway. B: a timetable by day; flat page of rows; the sheet talks.
package app.rocketjunkie.prototype

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.launchlist.LaunchGroup
import app.rocketjunkie.launchlist.LaunchRow
import java.time.Instant

@Composable
fun ListB(rows: List<LaunchRow>, words: Words, onOpen: (String) -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        item { Text("Launch schedule", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(16.dp)) }
        var last: String? = null
        for (row in rows) {
            val l = row.launch
            val t = l.targetTime
            val dated = t != null && !l.dateTbd && !l.timeTbd
            val header = when {
                row.group == LaunchGroup.RECENT -> "Recently flown"
                l.dateTbd -> "Date not set"
                t == null -> "Date not set"
                else -> words.day(t)
            }
            if (header != last) {
                last = header
                item(key = "h-$header") {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Text(header, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                }
            }
            item(key = l.id) {
                Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable { onOpen(l.id) }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Column(modifier = Modifier.width(84.dp)) {
                        Text(if (dated) words.clock(t!!) else "TBD", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        roughly(row.timing)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
                    }
                    Box(modifier = Modifier.width(5.dp).fillMaxHeight().background(statusColour(l.state), MaterialTheme.shapes.small))
                    Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(l.name, style = MaterialTheme.typography.titleSmall)
                        Text(l.padName ?: "", style = MaterialTheme.typography.bodySmall)
                        Text(l.status ?: "", style = MaterialTheme.typography.labelSmall, color = statusColour(l.state))
                    }
                    Text("›", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.align(Alignment.CenterVertically))
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun Fact(name: String, value: String) {
    ListItem(overlineContent = { Text(name) }, headlineContent = { Text(value) })
    HorizontalDivider()
}

@Composable
private fun Link(title: String, under: String, why: Why, url: String, onWhy: (Why) -> Unit) {
    val uris = LocalUriHandler.current
    ListItem(
        headlineContent = { Text(title, color = MaterialTheme.colorScheme.primary) },
        supportingContent = { Text(under) },
        trailingContent = { Info(why, onWhy) },
        modifier = Modifier.clickable { uris.openUri(url) },
    )
    HorizontalDivider()
}

@Composable
fun PageB(p: PageData) {
    val d = p.detail
    val l = d.launch
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 88.dp)) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = p.onBack) { Text("‹ Schedule") }
                Text(countdown(p.timing) ?: p.words.whenIs(l), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
                Text(l.name, style = MaterialTheme.typography.titleLarge)
                StatusChip(l)
            }
        }
        Fact("Lifts off", p.words.whenIs(l) + "\n" + p.words.precision(l))
        p.words.window(d)?.let { Fact("Window", it) }
        Fact("Rocket", listOfNotNull(l.rocket, d.agency).joinToString(" · "))
        Fact("Pad", l.padName ?: "Unknown")
        Fact(d.mission ?: "Mission", d.missionDescription ?: "No description yet.")
        d.streams.filterNot { it.hidden }.forEach {
            Link(it.title ?: "Stream", listOfNotNull("Stream", it.publisher, it.language).joinToString(" · "), why(it), it.url, p.onWhy)
        }
        d.references.forEach { Link(it.aboutName ?: typeName(it), typeName(it), why(it), it.url, p.onWhy) }
    }
}

@Composable
fun WhyB(w: Why, now: Instant, openSource: (() -> Unit)?) {
    val pr = w.provenance
    val sentence = if (matched(pr)) {
        "We matched this ${w.what} ourselves, using our ${source(pr)} rule. Last checked ${checked(pr, now)}."
    } else {
        "${source(pr)} says this is the ${w.what}. We last checked ${checked(pr, now)}."
    }
    Column(modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("How do we know?", style = MaterialTheme.typography.titleLarge)
        Text(sentence, style = MaterialTheme.typography.bodyLarge)
        openSource?.let { OutlinedButton(onClick = it, modifier = Modifier.fillMaxWidth()) { Text("Check it yourself ↗") } }
    }
}
