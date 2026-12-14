package app.rocketjunkie.launchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R

/** Where a tapped row goes until the real Launch page (#12) exists. It receives the Launch id. */
@Composable
fun LaunchPlaceholderScreen(launchId: String, onBack: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.launch_placeholder_title, launchId), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.launch_placeholder_body), modifier = Modifier.padding(vertical = 8.dp))
            Button(onClick = onBack) { Text(stringResource(R.string.back)) }
        }
    }
}
