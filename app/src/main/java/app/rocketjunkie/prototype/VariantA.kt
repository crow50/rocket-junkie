// PROTOTYPE (issue #53), throwaway. A: everything is a card; the sheet is a short note.
package app.rocketjunkie.prototype

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.launchlist.LaunchRow
import java.time.Instant

@Composable
fun ListA(rows: List<LaunchRow>, words: Words, onOpen: (String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Text("Rocket Junkie", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
        items(rows, key = { it.launch.id }) { row ->
            val l = row.launch
            ElevatedCard(onClick = { onOpen(l.id) }, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StatusChip(l)
                        Text(l.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(listOfNotNull(l.rocket, l.padName).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        countdown(row.timing)?.let {
                            Text(it, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(words.whenIs(l), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("›", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun LinkRow(title: String, why: Why, url: String, onWhy: (Why) -> Unit) {
    val uris = LocalUriHandler.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { uris.openUri(url) }) {
        Text("$title  ↗", modifier = Modifier.weight(1f).padding(vertical = 12.dp))
        Info(why, onWhy)
    }
}

@Composable
fun PageA(p: PageData) {
    val d = p.detail
    val l = d.launch
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextButton(onClick = p.onBack) { Text("‹ Launches") }
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusChip(l)
                Text(l.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                CountdownBoxes(p.timing, MaterialTheme.colorScheme.primaryContainer)
                Text(p.words.whenIs(l), style = MaterialTheme.typography.titleMedium)
                p.words.window(d)?.let { Text("Window $it", style = MaterialTheme.typography.bodyMedium) }
                Text(p.words.precision(l), style = MaterialTheme.typography.bodySmall)
            }
        }
        Section("MISSION") {
            d.mission?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            d.missionDescription?.let { Text(it) }
            Text(listOfNotNull(l.rocket, d.agency).joinToString(" · "))
        }
        Section("PAD") {
            l.padName?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            d.references.filter { it.about == "pad" }.forEach { LinkRow(typeName(it), why(it), it.url, p.onWhy) }
        }
        val streams = d.streams.filterNot { it.hidden }
        if (streams.isNotEmpty()) {
            Section("STREAMS") { streams.forEach { LinkRow(it.title ?: "Stream", why(it), it.url, p.onWhy) } }
        }
        val more = d.references.filter { it.about != "pad" }
        if (more.isNotEmpty()) {
            Section("READ MORE") { more.forEach { LinkRow(label(it), why(it), it.url, p.onWhy) } }
        }
    }
}

@Composable
fun WhyA(w: Why, now: Instant, openSource: (() -> Unit)?) {
    val pr = w.provenance
    Column(modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Where this came from", style = MaterialTheme.typography.titleLarge)
        Text(w.subject, style = MaterialTheme.typography.bodyMedium)
        if (matched(pr)) {
            Text("Matched by us", style = MaterialTheme.typography.titleMedium)
            Text("Our ${source(pr)} rule tied this ${w.what} to this launch.")
        } else {
            Text("Listed by ${source(pr)}", style = MaterialTheme.typography.titleMedium)
            Text("It's their ${w.what}.")
        }
        Text("Checked ${checked(pr, now)}", style = MaterialTheme.typography.bodySmall)
        openSource?.let { Button(onClick = it) { Text("See their record ›") } }
    }
}
