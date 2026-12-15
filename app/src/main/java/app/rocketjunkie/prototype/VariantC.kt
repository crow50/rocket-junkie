// PROTOTYPE (issue #53), throwaway. C: the next launch takes the stage; page has tabs; the sheet is a trail.
package app.rocketjunkie.prototype

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.launchlist.LaunchGroup
import app.rocketjunkie.launchlist.LaunchRow
import java.time.Instant

@Composable
fun ListC(rows: List<LaunchRow>, words: Words, onOpen: (String) -> Unit) {
    val hero = rows.firstOrNull { it.group == LaunchGroup.NEXT_UP }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp)) {
        hero?.let { row ->
            item {
                Card(
                    onClick = { onOpen(row.launch.id) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("NEXT LAUNCH", style = MaterialTheme.typography.labelLarge)
                        Text(row.launch.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        CountdownBoxes(row.timing, MaterialTheme.colorScheme.surface)
                        Text(words.whenIs(row.launch))
                        StatusChip(row.launch)
                        Button(onClick = { onOpen(row.launch.id) }, modifier = Modifier.fillMaxWidth()) { Text("Open launch ›") }
                    }
                }
                Text("Coming up", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
            }
        }
        items(rows.filter { it != hero }, key = { it.launch.id }) { row ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Row(modifier = Modifier.clickable { onOpen(row.launch.id) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = statusColour(row.launch.state), shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.padding(end = 10.dp)) {
                        Text(" ", modifier = Modifier.padding(horizontal = 2.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(row.launch.name, style = MaterialTheme.typography.titleSmall)
                        Text(roughly(row.timing) ?: words.whenIs(row.launch), style = MaterialTheme.typography.bodySmall)
                    }
                    Text("›", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

@Composable
private fun LinkButton(title: String, why: Why, url: String, onWhy: (Why) -> Unit) {
    val uris = LocalUriHandler.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = { uris.openUri(url) }, modifier = Modifier.weight(1f)) { Text("$title  ↗") }
        Info(why, onWhy)
    }
}

@Composable
fun PageC(p: PageData) {
    val d = p.detail
    val l = d.launch
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier = Modifier.fillMaxSize()) {
        TextButton(onClick = p.onBack) { Text("‹ Back") }
        Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(l.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            CountdownBoxes(p.timing, MaterialTheme.colorScheme.secondaryContainer)
            Text(p.words.whenIs(l), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusChip(l)
                l.rocket?.let { AssistChip(onClick = {}, label = { Text(it) }) }
            }
        }
        val links = d.streams.count { !it.hidden } + d.references.size
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Mission") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Watch & read ($links)") })
        }
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tab == 0) {
                Text(d.mission ?: "Mission", style = MaterialTheme.typography.titleLarge)
                Text(d.missionDescription ?: "No description yet.", style = MaterialTheme.typography.bodyLarge)
                Text("From ${l.padName ?: "an unknown pad"}, flown by ${d.agency ?: "an unknown agency"}.")
                p.words.window(d)?.let { Text("Window: $it") }
                Text(p.words.precision(l), style = MaterialTheme.typography.bodySmall)
            } else {
                d.streams.filterNot { it.hidden }.forEach { LinkButton(it.title ?: "Stream", why(it), it.url, p.onWhy) }
                d.references.forEach { LinkButton(label(it), why(it), it.url, p.onWhy) }
            }
        }
    }
}

@Composable
fun WhyC(w: Why, now: Instant, openSource: (() -> Unit)?) {
    val pr = w.provenance
    val steps = listOf(
        source(pr) to if (matched(pr)) "We matched this ${w.what} with our own rule" else "Listed it as the ${w.what}",
        "Rocket Junkie" to "Attached it to this launch",
        "Last checked" to checked(pr, now),
    )
    Column(modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("The trail", style = MaterialTheme.typography.titleLarge)
        Text(w.subject)
        steps.forEachIndexed { i, (who, what) ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(color = MaterialTheme.colorScheme.primary, shape = MaterialTheme.shapes.extraLarge) {
                    Text("${i + 1}", modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                }
                Column {
                    Text(who, style = MaterialTheme.typography.titleSmall)
                    Text(what)
                }
            }
        }
        openSource?.let { TextButton(onClick = it) { Text("Open the original record ↗") } }
    }
}
