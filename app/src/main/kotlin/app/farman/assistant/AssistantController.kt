package app.farman.assistant

import app.farman.actions.JoinedContact
import app.farman.core.ActionResult
import app.farman.core.Command
import app.farman.core.CommandHandler
import app.farman.core.CommandParser
import app.farman.core.EngineState
import app.farman.core.Option
import app.farman.core.Parsed
import app.farman.core.Preparation
import app.farman.core.PreparedAction
import app.farman.core.SpeechEngine
import app.farman.core.SpeechError
import app.farman.core.SpeechEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The whole conversation: listen, understand, and carry out each command in the order spoken.
 *
 * All public functions must be called on the thread [scope] dispatches to (the main thread in the app). Nothing here
 * is saved across process death, so a pending call or message can never run again by itself.
 */
class AssistantController(
    private val scope: CoroutineScope,
    /** Commands run here, outside the conversation: an SMS can take a minute and must not be cut off half way. */
    private val work: CoroutineScope,
    private val speech: SpeechEngine,
    private val parser: CommandParser,
    private val handlers: List<CommandHandler>,
    private val speaker: Speaker,
    private val texts: AssistantTexts,
    private val spokenReplies: suspend () -> Boolean = { true },
    private val microphoneAllowed: () -> Boolean = { true },
    /** With a screen reader on, the reader does the talking and the microphone opens only on request. */
    private val screenReaderOn: () -> Boolean = { false },
    /** A call is ringing or going on. */
    private val phoneInUse: () -> Boolean = { false },
    private val hints: suspend () -> List<String> = { emptyList() },
    private val joinedContacts: suspend (List<Command>, String) -> List<JoinedContact> = { _, _ -> emptyList() },
    /** Calls that only open the dialler with an emergency number are never held up. */
    private val isEmergency: (Command) -> Boolean = { false },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val _state = MutableStateFlow(AssistantState())
    val state: StateFlow<AssistantState> = _state.asStateFlow()

    /** Microphone level, 0..1. Separate from [state] because it changes many times a second. */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryItem>>(emptyList())
    val history: StateFlow<List<HistoryItem>> = _history.asStateFlow()

    private val foreground = MutableStateFlow(true)
    private var job: Job? = null
    private var pending: Pending? = null
    private var running: Run? = null
    private var lastId = 0L
    private var listeningSince = 0L

    private val busy get() = _state.value.phase != Phase.Idle

    // region User input

    /**
     * Starts a new voice command. Ignored while another is in progress. Without [byUser] another app may be behind it,
     * perhaps playing speech: no call or message then goes through without a touch.
     */
    fun startListening(byUser: Boolean = true): Boolean = begin(Phase.LoadingModel) {
        if (!microphoneAllowed()) return@begin notice(texts.microphoneMissing)
        if (!loadModel()) return@begin notice(modelError())
        val words = expectedWords()
        if (!foreground.value) return@begin
        setPhase(Phase.Listening)
        when (val heard = listenOnce(words)) {
            is Heard.Text -> carryOut(heard.text, Turn(byVoice = true, byUser))
            is Heard.Problem -> notice(heard.message)
            Heard.Nothing -> if (foreground.value) notice(texts.nothingHeard)
        }
    }

    private suspend fun expectedWords() =
        safely(emptyList()) { withTimeoutOrNull(HINTS_TIMEOUT_MS) { hints() }.orEmpty() }

    /** Typed text: a new command when idle, otherwise the answer to the open question. */
    fun submit(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        if (!busy) return begin(Phase.Preparing) { carryOut(clean, Turn(byVoice = false, byUser = true)) }
        val question = pending ?: return false
        if (question.answerWith(clean, byVoice = false)) return true
        setQuestion(unclear = true)
        return false
    }

    /** Ends the recording early; what was heard so far is used. */
    fun finishListening() {
        val phase = _state.value.phase
        val listening = phase == Phase.Listening || (phase as? Phase.Question)?.voice == Voice.LISTENING
        // The second half of a double tap must not cut off a recording that has only just begun.
        if (listening && clock() - listeningSince >= TAP_GUARD_MS) speech.stop()
    }

    /** Yes to a [Phase.Confirm] or [Phase.Continue]. */
    fun confirm(id: Long): Boolean = answer(id, Reply.Yes)

    /** No to any question. For a command this cancels only that command. */
    fun reject(id: Long): Boolean = answer(id, Reply.No, guarded = false)

    fun choose(id: Long, index: Int): Boolean {
        val options = (_state.value.phase as? Phase.Choose)?.options ?: return false
        return index in options.indices && answer(id, Reply.Pick(index))
    }

    fun permissionResult(id: Long, granted: Boolean, blocked: Boolean = false) {
        if (granted || !blocked) {
            answer(id, if (granted) Reply.Yes else Reply.No, guarded = false)
        } else {
            _state.update { s ->
                val phase = s.phase as? Phase.Permission
                if (phase?.id == id) s.copy(phase = phase.copy(blocked = true)) else s
            }
        }
    }

    /** Opens the microphone for the current question, interrupting the spoken prompt if there is one. */
    fun answerByVoice(id: Long) {
        if (_state.value.phase is Phase.Permission) return
        val question = pending?.takeIf { it.id == id } ?: return
        when ((_state.value.phase as? Phase.Question)?.voice) {
            Voice.SPEAKING -> {
                question.listenAfterPrompt = true
                speaker.stop()
            }
            Voice.WAITING -> question.listenAgain.trySend(Unit)
            else -> Unit
        }
    }

    /**
     * Stops everything, including commands still waiting. A command that is already running cannot be taken back: it
     * finishes on its own and its result replaces the "uncertain" entry.
     */
    fun cancel() {
        val before = _state.value
        // Cancel first: stopping the speaker lets a waiting coroutine continue, possibly into opening the microphone.
        if (before.phase != Phase.Idle) job?.cancel()
        speaker.stop()
        if (before.phase == Phase.Idle) return
        if (before.phase is Phase.Permission) handlers.forEach { it.permissionNotAnswered() }
        pending = null
        _level.value = 0f
        val outcome = when {
            before.phase is Phase.Running ->
                Outcome(OutcomeStatus.UNCERTAIN, texts.maybeDone, before.phase.summary)
            before.transcript.isNotEmpty() -> Outcome(OutcomeStatus.CANCELLED, texts.cancelled)
            else -> null
        }
        if (before.phase is Phase.Running) running?.placeholder = outcome
        _state.value = AssistantState(
            transcript = before.transcript,
            outcomes = before.outcomes + listOfNotNull(outcome),
        )
        if (before.transcript.isNotEmpty()) remember(before.transcript, ok = false)
    }

    /** The app was closed: nothing said earlier is shown again, except a command whose end is not known yet. */
    fun close() {
        cancel()
        _history.value = emptyList()
        if (_state.value.outcomes.none { it.status == OutcomeStatus.UNCERTAIN }) _state.value = AssistantState()
    }

    /** Clears the last result from the screen. */
    fun dismiss() {
        if (busy) return
        speaker.stop()
        _state.value = AssistantState()
    }

    /** The app must report when it leaves the screen: it never records or talks from the background. */
    fun setForeground(visible: Boolean) {
        foreground.value = visible
        if (!visible) speaker.stop()
    }

    // endregion

    private fun begin(first: Phase, block: suspend () -> Unit): Boolean {
        if (busy) return false
        val previous = job // At most still reading its last result aloud, or winding down after a cancel.
        previous?.cancel()
        speaker.stop()
        _state.value = AssistantState(phase = first)
        job = scope.launch {
            previous?.join()
            block()
            setPhase(Phase.Idle)
        }
        return true
    }

    private suspend fun carryOut(text: String, turn: Turn) {
        _state.update { it.copy(phase = Phase.Preparing, transcript = text, partial = "") }
        val parsed = safely(null) { parser.parse(text) }?.takeIf { it.commands.isNotEmpty() }
            ?: Parsed(listOf(Command.Unknown(text)), text)
        val commands = withJoinedContacts(parsed, turn)
        if (commands == null) {
            _state.update { it.copy(phase = Phase.Preparing, outcomes = it.outcomes + cancelled()) }
            return remember(text, ok = false)
        }
        var allDone = true
        var toSay: String? = null
        for ((index, command) in commands.withIndex()) {
            val remaining = commands.size - index
            val called = commands.getOrNull(index - 1) is Command.Call &&
                _state.value.outcomes.lastOrNull()?.status == OutcomeStatus.DONE
            if (index > 0 && !stillHere(called) && !askToContinue(null, remaining, turn.byVoice)) {
                allDone = false
                break
            }
            _state.update {
                it.copy(step = if (commands.size > 1) Step(index + 1, commands.size) else null)
            }
            val outcome = execute(command, turn)
            _state.update { it.copy(phase = Phase.Preparing, outcomes = it.outcomes + outcome) }
            val done = outcome.status == OutcomeStatus.DONE
            allDone = allDone && done
            // The phone app is about to take over the audio, so a placed call is not announced.
            val spoken = outcome.message.takeUnless { done && command is Command.Call }
            if (remaining == 1) {
                toSay = spoken
            } else if (!done) {
                if (!askToContinue(outcome.message, remaining - 1, turn.byVoice)) break
            } else if (spoken != null) {
                say(spoken)
            }
        }
        remember(text, allDone)
        // Idle first: the user can start the next command without waiting for the reply to end.
        _state.update { it.copy(phase = Phase.Idle, step = null) }
        toSay?.let { say(it) }
    }

    /** Puts "علی و سارا" together again when that is one contact; null if the user, being asked, wants neither. */
    private suspend fun withJoinedContacts(parsed: Parsed, turn: Turn): List<Command>? {
        val commands = parsed.commands.toMutableList()
        val joined = safely(emptyList()) { joinedContacts(parsed.commands, parsed.normalizedText) }
        // From the end, so that the earlier positions stay right.
        for (contact in joined.asReversed()) {
            val run = commands.subList(contact.from, contact.until)
            if (!contact.sure) {
                val options = listOf(
                    Option(texts.oneContact, contact.name, contact.command),
                    Option(texts.separateContacts, contact.people.joinToString("، "), run.first()),
                )
                val prompt = texts.oneOrSeveral.format(contact.name)
                val spoken = "$prompt ${options.joinToString("، ") { it.label }}"
                val reply = ask(
                    spoken, turn.byVoice, texts.unclearChoice,
                    interpret = { said ->
                        VoiceAnswers.pick(said.text, options)
                            ?.let { if (it == VoiceAnswers.NONE) Reply.No else Reply.Pick(it) }
                    },
                    hints = options.map { it.label },
                ) { id -> Phase.Choose(id, prompt, options) }
                val index = (reply as? Reply.Pick)?.index ?: return null
                if (index != 0) continue
            }
            run.clear()
            commands.add(contact.from, contact.command)
        }
        return commands
    }

    private suspend fun execute(command: Command, turn: Turn): Outcome {
        val byVoice = turn.byVoice
        var current = command
        val asked = mutableSetOf<Pair<Command, Set<String>>>()
        repeat(MAX_STEPS) {
            setPhase(Phase.Preparing)
            val handler = handlers.firstOrNull { it.canHandle(current) }
                ?: return notHandled(current)
            val now = current
            when (val next = safely(Preparation.Failed(texts.failed)) { handler.prepare(now) }) {
                is Preparation.Failed -> return failure(next.message)

                is Preparation.NeedsPermission -> {
                    if (!asked.add(now to next.permissions.toSet())) {
                        return Outcome(OutcomeStatus.FAILED, next.rationale, openSettings = true)
                    }
                    // Whatever the answer: the handler may have another way, such as opening the dialler.
                    ask(next.rationale, byVoice = false, unclearText = "", { null }) { id ->
                        Phase.Permission(id, next.permissions, next.rationale)
                    }
                }

                is Preparation.Choose -> {
                    if (next.options.isEmpty()) return failure(texts.failed)
                    val reply = ask(
                        spokenChoice(next), byVoice, texts.unclearChoice,
                        interpret = { said ->
                            VoiceAnswers.pick(said.text, next.options)
                                ?.let { if (it == VoiceAnswers.NONE) Reply.No else Reply.Pick(it) }
                        },
                        hints = next.options.map { it.label },
                    ) { id -> Phase.Choose(id, next.prompt, next.options) }
                    val index = (reply as? Reply.Pick)?.index ?: return cancelled()
                    current = next.options[index].command
                }

                is Preparation.NeedsInput -> {
                    val reply = ask(
                        next.prompt, byVoice, "",
                        interpret = { said ->
                            when {
                                !said.byVoice -> Reply.Text(said.text)
                                VoiceAnswers.isCancel(said.text) -> Reply.No
                                else -> Reply.Text(VoiceAnswers.withoutFullStop(said.text))
                            }
                        },
                        hints = if (next.aboutPerson && byVoice) expectedWords() else emptyList(),
                    ) { id -> Phase.Input(id, next.prompt) }
                    val text = (reply as? Reply.Text)?.text ?: return cancelled()
                    current = safely(null) { next.complete(text) } ?: return failure(texts.failed)
                }

                is Preparation.Ready -> return finish(next.action, current, turn)
            }
        }
        return failure(texts.failed)
    }

    private suspend fun finish(action: PreparedAction, command: Command, turn: Turn): Outcome {
        val summary = action.summary
        val kind = when (command) {
            is Command.Call -> ConfirmKind.CALL
            is Command.SendMessage -> ConfirmKind.MESSAGE
            else -> ConfirmKind.OTHER
        }
        // A "yes" could be played by another app just as well as the command.
        val byTouch = !turn.byUser && kind != ConfirmKind.OTHER && !isEmergency(command)
        if (action.needsConfirmation || byTouch) {
            val message = (command as? Command.SendMessage)?.body
            val reply = askYesNo(summary, turn.byVoice && !byTouch) { id ->
                Phase.Confirm(id, summary, message, kind, byTouch)
            }
            if (reply != Reply.Yes) return cancelled(summary)
        }
        setPhase(Phase.Running(summary, kind))
        val run = Run()
        running = run
        return work.async {
            val result = safely(ActionResult(false, texts.failed)) { action.run() }
            Outcome(if (result.ok) OutcomeStatus.DONE else OutcomeStatus.FAILED, result.message, summary)
                .also { run.finished(it) }
        }.await()
    }

    /** After a cancel the user still learns how a started command ended, if its entry is still on screen. */
    private fun Run.finished(outcome: Outcome) {
        val old = placeholder ?: return
        _state.update { s -> s.copy(outcomes = s.outcomes.map { if (it === old) outcome else it }) }
    }

    private suspend fun askToContinue(problem: String?, remaining: Int, byVoice: Boolean): Boolean {
        val spoken = listOfNotNull(problem, texts.continueQuestion).joinToString(" ")
        return askYesNo(spoken, byVoice) { id -> Phase.Continue(id, problem, remaining) } == Reply.Yes
    }

    private suspend fun askYesNo(spoken: String, byVoice: Boolean, phase: (Long) -> Phase.Question) = ask(
        spoken, byVoice, texts.unclearYesNo,
        interpret = { said ->
            when (VoiceAnswers.yesNo(said.text)) {
                true -> Reply.Yes
                false -> Reply.No
                null -> null
            }
        },
        hints = YES_NO_HINTS,
        phase = phase,
    )

    /**
     * Shows a question and waits, without a time limit, for a tap, typed text or a spoken answer. The microphone is
     * released before this returns.
     */
    private suspend fun ask(
        spoken: String,
        byVoice: Boolean,
        unclearText: String,
        interpret: (Said) -> Reply?,
        hints: List<String> = emptyList(),
        phase: (Long) -> Phase.Question,
    ): Reply = coroutineScope {
        val question = Pending(++lastId, clock(), interpret)
        pending = question
        setPhase(phase(question.id))
        val conversation = launch { converse(question, spoken, byVoice, unclearText, hints) }
        try {
            question.reply.await()
        } finally {
            conversation.cancel()
            speaker.stop()
            if (pending === question) pending = null
        }
    }

    private suspend fun converse(
        question: Pending,
        spoken: String,
        byVoice: Boolean,
        unclearText: String,
        hints: List<String>,
    ) {
        setQuestion(voice = Voice.SPEAKING)
        say(spoken)
        if ((byVoice && !screenReaderOn()) || question.listenAfterPrompt) {
            // Silence goes straight to waiting for a tap; only speech that made no sense is asked for again, once.
            if (hearAnswer(question, hints) == Answer.UNCLEAR) {
                setQuestion(voice = Voice.SPEAKING)
                say(unclearText)
                hearAnswer(question, hints)
            }
        }
        while (true) {
            setQuestion(voice = Voice.WAITING)
            question.listenAgain.receive()
            hearAnswer(question, hints)
        }
    }

    private suspend fun hearAnswer(question: Pending, hints: List<String>): Answer {
        if (!microphoneAllowed() || !foreground.value || phoneInUse()) return Answer.SILENCE
        setQuestion(voice = Voice.LOADING)
        if (!loadModel() || !foreground.value) return Answer.SILENCE
        setQuestion(voice = Voice.LISTENING, unclear = false)
        val heard = listenOnce(hints) as? Heard.Text ?: return Answer.SILENCE
        // "بله" may have been said to someone who just called.
        if (phoneInUse()) return Answer.SILENCE
        if (question.answerWith(heard.text, byVoice = true)) return Answer.GIVEN
        setQuestion(voice = Voice.WAITING, unclear = true)
        return Answer.UNCLEAR
    }

    private suspend fun listenOnce(hints: List<String>): Heard = coroutineScope {
        var heard: Heard = Heard.Nothing
        listeningSince = clock()
        val listening = launch {
            safely(Unit, onError = { heard = Heard.Problem(texts.microphoneFailed) }) {
                speech.listen(hints).collect { event ->
                    when (event) {
                        is SpeechEvent.Level -> _level.value = event.value.coerceIn(0f, 1f)
                        is SpeechEvent.Partial -> _state.update { it.copy(partial = event.text) }
                        is SpeechEvent.Final ->
                            heard = event.text.trim().let { if (it.isEmpty()) Heard.Nothing else Heard.Text(it) }
                        is SpeechEvent.Error ->
                            heard = if (event.kind == SpeechError.NOTHING_HEARD) Heard.Nothing
                            else Heard.Problem(event.message)
                    }
                }
            }
        }
        val leaving = launch {
            foreground.first { !it }
            heard = Heard.Nothing
            listening.cancel()
        }
        try {
            listening.join()
        } finally {
            leaving.cancel()
            _level.value = 0f
            _state.update { it.copy(partial = "") }
        }
        heard
    }

    private suspend fun loadModel(): Boolean {
        if (speech.state.value != EngineState.Ready) safely(Unit) { speech.prepare() }
        return speech.state.value == EngineState.Ready
    }

    private fun modelError() = (speech.state.value as? EngineState.Failed)?.message ?: texts.modelFailed

    /**
     * A command may have opened another app (a call, the camera). The next one waits until the user is back, and after
     * a longer absence is not carried out without asking.
     */
    private suspend fun stillHere(afterCall: Boolean): Boolean {
        if (afterCall) {
            // The call screen can be slow. If it never shows, the call may still be on its way: ask.
            withTimeoutOrNull(CALL_SCREEN_MS) { foreground.first { !it } } ?: return false
        } else {
            delay(SETTLE_MS)
            if (foreground.value) return true
        }
        val left = clock()
        foreground.first { it }
        return clock() - left < SHORT_ABSENCE_MS
    }

    private suspend fun say(text: String) {
        if (text.isBlank() || !foreground.value || screenReaderOn() || !speaker.available.value) return
        if (!safely(false) { spokenReplies() }) return
        try {
            safely(Unit) { withTimeoutOrNull(SPEAK_TIMEOUT_MS) { speaker.speak(text) } }
        } finally {
            speaker.stop()
        }
    }

    private fun spokenChoice(choose: Preparation.Choose): String {
        val labels = choose.options.take(SPOKEN_OPTIONS).map { it.label }
        return if (labels.size > 1 && labels.toSet().size == 1) choose.prompt else choose.prompt + " " + labels.joinToString("، ")
    }

    private fun answer(id: Long, reply: Reply, guarded: Boolean = true): Boolean {
        val question = pending?.takeIf { it.id == id } ?: return false
        // A double tap on one question's button must not agree to the next question that appears in its place.
        if (guarded && clock() - question.shownAt < TAP_GUARD_MS) return false
        return question.reply.complete(reply)
    }

    private fun setPhase(phase: Phase) = _state.update { it.copy(phase = phase) }

    private fun setQuestion(voice: Voice? = null, unclear: Boolean? = null) = _state.update { s ->
        val phase = s.phase
        fun <T> T?.or(old: T) = this ?: old
        s.copy(
            phase = when (phase) {
                is Phase.Choose -> phase.copy(voice = voice.or(phase.voice), unclear = unclear.or(phase.unclear))
                is Phase.Input -> phase.copy(voice = voice.or(phase.voice), unclear = unclear.or(phase.unclear))
                is Phase.Confirm -> phase.copy(voice = voice.or(phase.voice), unclear = unclear.or(phase.unclear))
                is Phase.Continue -> phase.copy(voice = voice.or(phase.voice), unclear = unclear.or(phase.unclear))
                else -> phase
            },
        )
    }

    private suspend fun notice(message: String) {
        _state.update { it.copy(phase = Phase.Idle, notice = message) }
        say(message)
    }

    private fun remember(text: String, ok: Boolean) = _history.update { old ->
        (listOf(HistoryItem(++lastId, text, ok)) + old.filter { it.text != text }).take(HISTORY_SIZE)
    }

    /** Of several commands, says which part was not understood. */
    private fun notHandled(command: Command): Outcome {
        if (command is Command.Unknown && command.negated) return Outcome(OutcomeStatus.CANCELLED, texts.negated)
        val part = (command as? Command.Unknown)?.text ?: return failure(texts.notSupported)
        return Outcome(
            OutcomeStatus.FAILED, texts.notUnderstood, part.takeIf { it.trim() != _state.value.transcript.trim() },
        )
    }

    private fun failure(message: String) = Outcome(OutcomeStatus.FAILED, message)
    private fun cancelled(title: String? = null) = Outcome(OutcomeStatus.CANCELLED, texts.cancelled, title)

    /** Runs code from another module: its failures become [fallback], our own cancellation still ends the session. */
    private suspend fun <T> safely(fallback: T, onError: () -> Unit = {}, block: suspend () -> T): T {
        val result = try {
            block()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            onError()
            fallback
        }
        currentCoroutineContext().ensureActive()
        return result
    }

    private class Turn(val byVoice: Boolean, val byUser: Boolean)

    private data class Said(val text: String, val byVoice: Boolean)

    private sealed interface Reply {
        data object Yes : Reply
        data object No : Reply
        data class Pick(val index: Int) : Reply
        data class Text(val text: String) : Reply
    }

    private sealed interface Heard {
        data class Text(val text: String) : Heard
        data class Problem(val message: String) : Heard
        data object Nothing : Heard
    }

    private class Run {
        /** Shown instead of the result when the user cancelled while this was running. */
        var placeholder: Outcome? = null
    }

    private enum class Answer { GIVEN, UNCLEAR, SILENCE }

    private class Pending(val id: Long, val shownAt: Long, val interpret: (Said) -> Reply?) {
        val reply = CompletableDeferred<Reply>()
        val listenAgain = Channel<Unit>(Channel.CONFLATED)
        var listenAfterPrompt = false

        fun answerWith(text: String, byVoice: Boolean): Boolean =
            interpret(Said(text, byVoice))?.let { reply.complete(it) } ?: false
    }

    companion object {
        /** Taps on a question that has been on screen for less than this are leftovers of the previous tap. */
        const val TAP_GUARD_MS = 600L
        const val SETTLE_MS = 700L
        const val CALL_SCREEN_MS = 3_000L
        const val SHORT_ABSENCE_MS = 5_000L
        private const val SPEAK_TIMEOUT_MS = 30_000L
        private const val HINTS_TIMEOUT_MS = 800L
        private const val MAX_STEPS = 10
        private const val HISTORY_SIZE = 12
        private const val SPOKEN_OPTIONS = 4
        private val YES_NO_HINTS = listOf("بله", "آره", "بفرست", "نه", "لغو", "بیخیال")
    }
}
