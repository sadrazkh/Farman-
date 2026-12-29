package app.farman.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.farman.R
import app.farman.assistant.AssistantState
import app.farman.assistant.ConfirmKind
import app.farman.assistant.Outcome
import app.farman.assistant.OutcomeStatus
import app.farman.assistant.Phase
import app.farman.assistant.Step
import app.farman.ui.MainButton
import app.farman.ui.Note
import app.farman.ui.SideButton
import app.farman.ui.forDisplay
import app.farman.ui.persian

@Composable
private fun QuestionFrame(title: String, step: Step?, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            StepLabel(step)
            Text(
                title,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

@Composable
private fun StepLabel(step: Step?) {
    if (step != null) Text(
        stringResource(R.string.step_of, step.number.persian(), step.total.persian()),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Unclear(show: Boolean) {
    if (show) Note(stringResource(R.string.unclear_answer), color = MaterialTheme.colorScheme.error)
}

@Composable
fun QuestionCard(question: Phase.Question, step: Step?, actions: MainActions) = when (question) {
    is Phase.Confirm -> ConfirmCard(question, step, actions)
    is Phase.Choose -> ChooseCard(question, step, actions)
    is Phase.Input -> QuestionFrame(question.prompt.forDisplay(), step) {
        SideButton(stringResource(R.string.input_skip), { actions.reject(question.id) }, Modifier.fillMaxWidth())
    }
    is Phase.Permission -> PermissionCard(question, step, actions)
    is Phase.Continue -> ContinueCard(question, step, actions)
}

@Composable
private fun ConfirmCard(question: Phase.Confirm, step: Step?, actions: MainActions) {
    val message = question.message
    // The summary repeats the message for reading aloud; on screen it has its own block, exactly as it will be sent.
    val headline = if (message == null) question.summary
    else question.summary.substringBefore("«${message.trim()}»").trim().trimEnd(':', '،')
    QuestionFrame(stringResource(R.string.confirm_title), step) {
        Text(
            headline.forDisplay(),
            Modifier.testTag("confirm-summary"),
            style = MaterialTheme.typography.headlineMedium,
        )
        if (message != null) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall),
            )
            Column(Modifier.padding(start = 14.dp)) {
                Note(stringResource(R.string.confirm_message_text))
                Text(message, Modifier.testTag("confirm-message"), style = MaterialTheme.typography.headlineSmall)
            }
        }
        Unclear(question.unclear)
        MainButton(
            stringResource(
                when (question.kind) {
                    ConfirmKind.CALL -> R.string.confirm_call
                    ConfirmKind.MESSAGE -> R.string.confirm_send
                    ConfirmKind.OTHER -> R.string.confirm_do
                },
            ),
            { actions.confirm(question.id) }, Modifier.fillMaxWidth(),
        )
        SideButton(
            stringResource(R.string.no), { actions.reject(question.id) }, Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.error,
        )
        if (!question.unclear) Note(stringResource(if (question.byTouch) R.string.confirm_by_touch else R.string.confirm_hint))
    }
}

@Composable
private fun ChooseCard(question: Phase.Choose, step: Step?, actions: MainActions) {
    QuestionFrame(question.prompt.forDisplay(), step) {
        Unclear(question.unclear)
        question.options.forEachIndexed { index, option ->
            Surface(
                onClick = { actions.choose(question.id, index) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Row(
                    Modifier.heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        (index + 1).persian(),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(option.label, style = MaterialTheme.typography.titleMedium)
                        option.detail?.let { Note(it.forDisplay()) }
                    }
                }
            }
        }
        SideButton(stringResource(R.string.choose_none), { actions.reject(question.id) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun PermissionCard(question: Phase.Permission, step: Step?, actions: MainActions) {
    QuestionFrame(stringResource(R.string.permission_title), step) {
        Text(question.rationale, style = MaterialTheme.typography.bodyLarge)
        if (question.blocked) {
            Note(stringResource(R.string.permission_blocked))
            MainButton(
                stringResource(R.string.permission_open_settings), actions::openSystemSettings, Modifier.fillMaxWidth(),
            )
            // Android reports a dialog closed with Back the same way as "never ask again".
            SideButton(stringResource(R.string.try_again), { actions.askPermission(question) }, Modifier.fillMaxWidth())
        } else {
            MainButton(
                stringResource(R.string.permission_allow), { actions.askPermission(question) }, Modifier.fillMaxWidth(),
            )
        }
        SideButton(stringResource(R.string.permission_not_now), { actions.reject(question.id) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun ContinueCard(question: Phase.Continue, step: Step?, actions: MainActions) {
    QuestionFrame(stringResource(R.string.continue_title), step) {
        Text(
            question.message?.forDisplay() ?: stringResource(R.string.continue_away),
            style = MaterialTheme.typography.bodyLarge,
        )
        Note(stringResource(R.string.continue_remaining, question.remaining.persian()))
        Unclear(question.unclear)
        MainButton(stringResource(R.string.continue_yes), { actions.confirm(question.id) }, Modifier.fillMaxWidth())
        SideButton(
            stringResource(R.string.continue_no), { actions.reject(question.id) }, Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
fun WorkingCard(summary: String?, step: Step?) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            Column {
                StepLabel(step)
                Text(
                    summary?.forDisplay() ?: stringResource(R.string.status_preparing),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

/** What was said and what has been done so far, while something is still going on. */
@Composable
fun SessionSoFar(state: AssistantState) {
    if (state.transcript.isNotEmpty()) YouSaid(state.transcript)
    for (outcome in state.outcomes) OutcomeRow(outcome)
}

@Composable
private fun YouSaid(text: String) {
    Column {
        Note(stringResource(R.string.you_said))
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun ResultSection(state: AssistantState, actions: MainActions) {
    Surface(
        Modifier.fillMaxWidth().testTag("result").semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(start = 20.dp, top = 16.dp, bottom = 20.dp, end = 8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (state.transcript.isNotEmpty()) YouSaid(state.transcript)
                state.notice?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                for (outcome in state.outcomes) OutcomeRow(outcome)
                if (state.outcomes.any { it.openSettings }) {
                    SideButton(stringResource(R.string.permission_open_settings), actions::openSystemSettings)
                }
            }
            IconButton(actions::dismiss) {
                Icon(
                    Icons.Rounded.Close, stringResource(R.string.clear_result),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun OutcomeRow(outcome: Outcome) {
    val colors = MaterialTheme.colorScheme
    val icon: ImageVector
    val background: Color
    val tint: Color
    val label: Int
    when (outcome.status) {
        OutcomeStatus.DONE -> {
            icon = Icons.Rounded.Check; background = colors.primaryContainer; tint = colors.onPrimaryContainer
            label = R.string.outcome_done
        }
        OutcomeStatus.FAILED -> {
            icon = Icons.Rounded.PriorityHigh; background = colors.errorContainer; tint = colors.onErrorContainer
            label = R.string.outcome_failed
        }
        OutcomeStatus.CANCELLED -> {
            icon = Icons.Rounded.Close; background = colors.surfaceVariant; tint = colors.onSurfaceVariant
            label = R.string.outcome_cancelled
        }
        OutcomeStatus.UNCERTAIN -> {
            icon = Icons.Rounded.QuestionMark; background = colors.errorContainer; tint = colors.onErrorContainer
            label = R.string.outcome_uncertain
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(32.dp).background(background, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
            Icon(icon, stringResource(label), Modifier.size(20.dp), tint = tint)
        }
        Column(Modifier.weight(1f)) {
            Text(outcome.message.forDisplay(), style = MaterialTheme.typography.titleMedium)
            // A finished command says enough itself; otherwise name what did not happen.
            if (outcome.status != OutcomeStatus.DONE) outcome.title?.let { Note(it.forDisplay()) }
        }
    }
}
