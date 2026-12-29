package app.farman.fakes

import app.farman.assistant.AssistantTexts
import app.farman.assistant.Speaker
import app.farman.core.AcBrand
import app.farman.core.ActionResult
import app.farman.core.Command
import app.farman.core.CommandHandler
import app.farman.core.CommandParser
import app.farman.core.EngineState
import app.farman.core.HaEntity
import app.farman.core.HomeConfig
import app.farman.core.HomeConfigStore
import app.farman.core.HomeController
import app.farman.core.Parsed
import app.farman.core.Preparation
import app.farman.core.PreparedAction
import app.farman.core.SpeechEngine
import app.farman.core.SpeechEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update

/** Each call to [listen] stays open until the test says something through [emit] or [say]. */
class FakeSpeechEngine(var loadResult: EngineState = EngineState.Ready) : SpeechEngine {
    override val state = MutableStateFlow<EngineState>(EngineState.NotLoaded)
    var loadGate: CompletableDeferred<Unit>? = null
    var listenCount = 0
    var stopCount = 0
    var lastHints: List<String> = emptyList()
    var onListen: () -> Unit = {}
    val isListening get() = events != null
    private var events: Channel<SpeechEvent>? = null

    override suspend fun prepare() {
        if (state.value == EngineState.Ready) return
        state.value = EngineState.Loading
        loadGate?.await()
        state.value = loadResult
    }

    override fun listen(hints: List<String>): Flow<SpeechEvent> = flow {
        check(events == null) { "Two recordings at once" }
        listenCount++
        lastHints = hints
        onListen()
        val channel = Channel<SpeechEvent>(Channel.UNLIMITED)
        events = channel
        try {
            for (event in channel) {
                emit(event)
                if (event is SpeechEvent.Final || event is SpeechEvent.Error) break
            }
        } finally {
            events = null
        }
    }

    fun emit(event: SpeechEvent) {
        checkNotNull(events) { "The microphone is not open" }.trySend(event)
    }

    fun say(text: String) = emit(SpeechEvent.Final(text))

    override fun stop() {
        stopCount++
    }

    override fun release() = Unit
}

/** Parses by looking the sentence up. */
class FakeParser(vararg entries: Pair<String, List<Command>>) : CommandParser {
    val known = entries.toMap().toMutableMap()
    override fun parse(text: String) = Parsed(known[text] ?: listOf(Command.Unknown(text)), text)
}

class FakeAction(
    override val summary: String,
    override val needsConfirmation: Boolean = false,
    private val result: ActionResult = ActionResult(true, "انجام شد"),
    private val onRun: suspend () -> Unit = {},
) : PreparedAction {
    var runs = 0
    override suspend fun run(): ActionResult {
        runs++
        onRun()
        return result
    }
}

class FakeHandler(private val prepare: suspend (Command) -> Preparation) : CommandHandler {
    val prepared = mutableListOf<Command>()
    override fun canHandle(command: Command) = command !is Command.Unknown && command !is Command.TakePhoto
    override suspend fun prepare(command: Command): Preparation {
        prepared += command
        return prepare.invoke(command)
    }
}

class FakeSpeaker : Speaker {
    override val available = MutableStateFlow(true)
    val spoken = mutableListOf<String>()

    /** When true, [speak] lasts until [finish] or [stop]. */
    var manual = false
    val isSpeaking get() = current != null
    private var current: CompletableDeferred<Unit>? = null

    override suspend fun speak(text: String) {
        spoken += text
        if (!manual) return
        val done = CompletableDeferred<Unit>()
        current = done
        try {
            done.await()
        } finally {
            if (current === done) current = null
        }
    }

    fun finish() {
        current?.complete(Unit)
    }

    override fun stop() = finish()
}

class FakeHomeStore(initial: HomeConfig = HomeConfig()) : HomeConfigStore {
    override val config = MutableStateFlow(initial)
    override suspend fun update(transform: (HomeConfig) -> HomeConfig) = config.update(transform)
}

class FakeHomeController(
    override val hasInfrared: Boolean = true,
    override val acBrands: List<AcBrand> = listOf(AcBrand("gree", "گری"), AcBrand("midea", "میدیا", "بیشتر کولرهای ایرانی")),
    var entities: List<HaEntity> = listOf(HaEntity("climate.hall", "کولر هال"), HaEntity("light.room", "چراغ اتاق")),
) : HomeController {
    val tested = mutableListOf<String>()
    override suspend fun testInfrared(brandId: String, power: Boolean): ActionResult {
        tested += brandId
        return ActionResult(true, "فرستاده شد")
    }

    override suspend fun testHomeAssistant(url: String, token: String) =
        if (token == "good") ActionResult(true, "وصل شد") else ActionResult(false, "توکن درست نیست")

    override suspend fun listEntities(url: String, token: String) = entities
}

val fakeTexts = AssistantTexts(
    nothingHeard = "nothing heard",
    notUnderstood = "not understood",
    negated = "negated",
    notSupported = "not supported",
    failed = "failed",
    cancelled = "cancelled",
    maybeDone = "maybe done",
    microphoneMissing = "microphone missing",
    microphoneFailed = "microphone failed",
    modelFailed = "model failed",
    unclearYesNo = "yes or no?",
    unclearChoice = "which one?",
    continueQuestion = "continue?",
    oneOrSeveral = "%s: one or several?",
    oneContact = "یک مخاطب",
    separateContacts = "چند نفر، جدا",
)
