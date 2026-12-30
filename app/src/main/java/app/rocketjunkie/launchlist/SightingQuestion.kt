package app.rocketjunkie.launchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.visibility.LocalVisibility
import app.rocketjunkie.visibility.SightingAnswer
import app.rocketjunkie.visibility.SightingReason
import app.rocketjunkie.visibility.VisibilitySnapshot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/** "Did you see [launch]?", and what is done with the answer. Null of this means there is nothing to ask. */
class SightingQuestion(val launch: ApiLaunch, val onAnswer: (SightingAnswer, SightingReason?) -> Unit)

/**
 * Shared sighting-question wiring for both the Launch list and the Launch page (#222).
 * Looked at again each minute, which is as fine as the delay it waits for; one answer clears both.
 */
@Composable
fun rememberSightingQuestion(
    visibility: LocalVisibility,
    snapshot: VisibilitySnapshot,
    launches: List<ApiLaunch>?,
    followed: Set<String>,
    moment: Moment,
    settings: LaunchListSettings,
): SightingQuestion? = remember(
    visibility,
    snapshot,
    launches,
    followed,
    settings.askAfter,
    settings.recentFor,
    moment.wall.epochSecond / 60,
) {
    launches?.let {
        visibility.sightingQuestionFor(snapshot, it, followed, moment.wall, settings.askAfter, settings.recentFor)
    }
}

/**
 * One card, at the top of the list and on the Launch page. Skipping answers it without tuning anything,
 * so it is not asked again. "Didn't" asks one more thing, why, before it is recorded.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SightingQuestionCard(question: SightingQuestion, modifier: Modifier = Modifier) {
    var askingWhy by rememberSaveable(question.launch.id) { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            if (!askingWhy) {
                Text(
                    stringResource(R.string.sighting_question, question.launch.name),
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    TextButton(onClick = { question.onAnswer(SightingAnswer.Saw, null) }) { Text(stringResource(R.string.sighting_saw)) }
                    TextButton(onClick = { askingWhy = true }) { Text(stringResource(R.string.sighting_did_not)) }
                    TextButton(onClick = { question.onAnswer(SightingAnswer.Skipped, null) }) { Text(stringResource(R.string.sighting_skip)) }
                }
            } else {
                Text(
                    stringResource(R.string.sighting_why),
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleMedium,
                )
                // Three choices do not fit on one line at large text sizes, so they wrap.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    TextButton(onClick = { question.onAnswer(SightingAnswer.DidNot, SightingReason.Clouds) }) { Text(stringResource(R.string.sighting_why_clouds)) }
                    TextButton(onClick = { question.onAnswer(SightingAnswer.DidNot, SightingReason.TooFar) }) { Text(stringResource(R.string.sighting_why_too_far)) }
                    TextButton(onClick = { question.onAnswer(SightingAnswer.DidNot, SightingReason.NotLooking) }) { Text(stringResource(R.string.sighting_why_not_looking)) }
                }
            }
        }
    }
}
