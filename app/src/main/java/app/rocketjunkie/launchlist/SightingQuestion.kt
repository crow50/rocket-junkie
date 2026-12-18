package app.rocketjunkie.launchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.visibility.SightingAnswer

/** "Did you see [launch]?", and what is done with the answer. Null of this means there is nothing to ask. */
class SightingQuestion(val launch: ApiLaunch, val onAnswer: (SightingAnswer) -> Unit)

/** One card at the top of the list. Skipping answers it without tuning anything, so it is not asked again. */
@Composable
fun SightingQuestionCard(question: SightingQuestion, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                stringResource(R.string.sighting_question, question.launch.name),
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                TextButton(onClick = { question.onAnswer(SightingAnswer.Saw) }) { Text(stringResource(R.string.sighting_saw)) }
                TextButton(onClick = { question.onAnswer(SightingAnswer.DidNot) }) { Text(stringResource(R.string.sighting_did_not)) }
                TextButton(onClick = { question.onAnswer(SightingAnswer.Skipped) }) { Text(stringResource(R.string.sighting_skip)) }
            }
        }
    }
}
