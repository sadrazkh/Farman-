package app.farman.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.farman.R
import app.farman.assistant.AssistantState
import app.farman.assistant.ConfirmKind
import app.farman.assistant.HistoryItem
import app.farman.assistant.Phase
import app.farman.assistant.Voice
import app.farman.ui.MicMode
import app.farman.ui.MicRosette
import app.farman.ui.Note
import app.farman.ui.SectionTitle

/** Everything the main screen can ask for. */
interface MainActions {
    fun startListening()
    fun finishListening()
    fun answerByVoice(id: Long)
    fun cancel()
    fun dismiss()

    /** True when the text was taken and the field can be cleared. */
    fun submit(text: String): Boolean
    fun confirm(id: Long)
    fun reject(id: Long)
    fun choose(id: Long, index: Int)
    fun askPermission(question: Phase.Permission)
    fun openSystemSettings()
    fun openSettings()
    fun openHelp()
}

@Composable
fun MainScreen(
    state: AssistantState,
    level: () -> Float,
    history: List<HistoryItem>,
    draft: String,
    onDraft: (String) -> Unit,
    actions: MainActions,
) {
    val send = { if (actions.submit(draft)) onDraft("") }
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val calm = state.phase == Phase.Idle || state.phase == Phase.LoadingModel || state.phase == Phase.Listening
            if (maxWidth > maxHeight && maxWidth >= 560.dp) {
                // Landscape: talking on one side, reading on the other.
                val mic = minOf(maxHeight * 0.5f, 190.dp)
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .weight(0.42f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        MicPanel(state, level, mic, compact = false, actions)
                        CommandField(state, draft, onDraft, send, Modifier.padding(top = 8.dp))
                    }
                    Column(Modifier.weight(0.58f).fillMaxHeight()) {
                        TopBar(actions)
                        Content(state, history, onDraft, actions, Modifier.weight(1f))
                    }
                }
            } else {
                val mic: Dp = when {
                    !calm -> 76.dp
                    maxHeight < 420.dp -> 88.dp // keyboard open or a very small screen
                    maxHeight < 620.dp -> 132.dp
                    else -> 196.dp
                }
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    TopBar(actions)
                    Content(state, history, onDraft, actions, Modifier.weight(1f))
                    MicPanel(state, level, mic, compact = !calm, actions)
                    CommandField(
                        state, draft, onDraft, send,
                        Modifier.widthIn(max = 640.dp).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TopBar(actions: MainActions) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.app_name),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        IconButton(actions::openHelp) {
            Icon(Icons.AutoMirrored.Rounded.HelpOutline, stringResource(R.string.open_help))
        }
        IconButton(actions::openSettings) { Icon(Icons.Rounded.Settings, stringResource(R.string.open_settings)) }
    }
}

@Composable
private fun Content(
    state: AssistantState,
    history: List<HistoryItem>,
    onDraft: (String) -> Unit,
    actions: MainActions,
    modifier: Modifier,
) {
    val scroll = rememberScrollState()
    // A new question or result must be seen from its beginning.
    LaunchedEffect(state.phase::class, (state.phase as? Phase.Question)?.id) { scroll.animateScrollTo(0) }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (val phase = state.phase) {
                Phase.Idle -> {
                    if (state.outcomes.isEmpty() && state.notice == null) Hero() else ResultSection(state, actions)
                    Examples(onDraft)
                    if (history.isNotEmpty()) Recent(history) { actions.submit(it) }
                }
                Phase.LoadingModel, Phase.Listening -> LiveTranscript(state.partial)
                is Phase.Question -> {
                    QuestionCard(phase, state.step, actions)
                    SessionSoFar(state)
                }
                Phase.Preparing, is Phase.Running -> {
                    WorkingCard((phase as? Phase.Running)?.summary, state.step)
                    SessionSoFar(state)
                }
            }
        }
    }
}

@Composable
private fun Hero() {
    Column(Modifier.padding(top = 12.dp)) {
        Text(
            stringResource(R.string.hero_title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.displaySmall,
        )
        Text(
            stringResource(R.string.hero_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LiveTranscript(partial: String) {
    Text(
        partial.ifEmpty { "…" },
        Modifier.fillMaxWidth().padding(top = 24.dp),
        style = MaterialTheme.typography.headlineLarge,
        color = if (partial.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onBackground,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Examples(onPick: (String) -> Unit) {
    val action = stringResource(R.string.example_action)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.examples_title))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (example in stringArrayResource(R.array.examples)) {
                Surface(
                    onClick = { onPick(example) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { onClick(action) { onPick(example); true } },
                    shape = RoundedCornerShape(24.dp, 24.dp, 24.dp, 6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            example,
                            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Recent(history: List<HistoryItem>, onPick: (String) -> Unit) {
    val action = stringResource(R.string.recent_action)
    Column {
        SectionTitle(stringResource(R.string.recent_title))
        Note(stringResource(R.string.recent_note))
        for (item in history) {
            Surface(
                onClick = { onPick(item.text) },
                modifier = Modifier.fillMaxWidth().semantics { onClick(action) { onPick(item.text); true } },
                shape = MaterialTheme.shapes.small,
                color = Color.Transparent,
            ) {
                Row(
                    Modifier.heightIn(min = 48.dp).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Rounded.History, null, Modifier.size(20.dp),
                        tint = if (item.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    )
                    Text(item.text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun MicPanel(state: AssistantState, level: () -> Float, size: Dp, compact: Boolean, actions: MainActions) {
    val phase = state.phase
    val question = phase as? Phase.Question
    val haptics = LocalHapticFeedback.current
    val listening = phase == Phase.Listening || question?.voice == Voice.LISTENING
    val loading = phase == Phase.LoadingModel || question?.voice == Voice.LOADING
    val canAnswer = question != null && question !is Phase.Permission && !loading
    val mode = when {
        listening -> MicMode.LISTENING
        phase == Phase.Idle || canAnswer -> MicMode.READY
        else -> MicMode.BUSY
    }
    val button = @Composable {
        MicRosette(
            mode, level, size,
            label = stringResource(
                when {
                    listening -> R.string.mic_finish
                    question != null -> R.string.mic_answer
                    else -> R.string.mic_speak
                },
            ),
            state = stringResource(
                when {
                    listening -> R.string.mic_state_listening
                    loading -> R.string.mic_state_loading
                    mode == MicMode.BUSY -> R.string.mic_state_busy
                    else -> R.string.mic_state_ready
                },
            ),
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                when {
                    listening -> actions.finishListening()
                    phase == Phase.Idle -> actions.startListening()
                    question != null -> actions.answerByVoice(question.id)
                }
            },
            enabled = mode != MicMode.BUSY,
        )
    }
    val status = stringResource(
        when {
            listening -> R.string.status_listening
            loading -> R.string.status_loading
            phase == Phase.Idle -> R.string.status_ready
            phase is Phase.Running ->
                if (phase.kind == ConfirmKind.MESSAGE) R.string.status_sending else R.string.status_running
            phase is Phase.Permission -> R.string.permission_title
            question?.voice == Voice.SPEAKING -> R.string.status_speaking
            question != null -> R.string.status_answer
            else -> R.string.status_preparing
        },
    )
    val finish = @Composable {
        TextButton(actions::finishListening, Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.finish_speaking), style = MaterialTheme.typography.titleMedium)
        }
    }
    val cancel = @Composable {
        TextButton(actions::cancel, Modifier.heightIn(min = 48.dp)) {
            Text(
                stringResource(if (state.step == null) R.string.cancel else R.string.cancel_all),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    if (compact) {
        // One line, so that the question above keeps as much room as possible.
        Row(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            button()
            Status(status, Modifier.weight(1f), TextAlign.Start)
            if (listening) finish()
            cancel()
        }
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { if (listening) finish() }
                button()
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { if (phase != Phase.Idle) cancel() }
            }
            Status(status, Modifier.padding(horizontal = 24.dp), TextAlign.Center)
        }
    }
}

@Composable
private fun Status(text: String, modifier: Modifier, align: TextAlign) {
    Text(
        text,
        modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
    )
}

@Composable
private fun CommandField(
    state: AssistantState,
    draft: String,
    onDraft: (String) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val phase = state.phase
    val answering = phase is Phase.Question && phase !is Phase.Permission
    TextField(
        draft, onDraft,
        modifier.fillMaxWidth(),
        enabled = phase == Phase.Idle || answering,
        placeholder = { Text(stringResource(if (answering) R.string.type_answer else R.string.type_command)) },
        trailingIcon = {
            IconButton(onSend, enabled = draft.isNotBlank()) {
                Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.send_text))
            }
        },
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = RoundedCornerShape(28.dp),
        maxLines = 4,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onSend() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
    )
}
