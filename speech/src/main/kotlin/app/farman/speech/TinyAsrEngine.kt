package app.farman.speech

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import app.farman.core.EngineState
import app.farman.core.SpeechEngine
import app.farman.core.SpeechError
import app.farman.core.SpeechEvent
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Persian speech recognition on the phone with TinyASR. Nothing heard or recognised is stored or logged.
 *
 * All recognition runs on one thread, which also reads the microphone; a second [listen] ends the first and waits for
 * it. The order of the hints matters: the first ones count most (see [phrases]). Without hints the answer is taken
 * for free text, such as a message, and a whole command in it does not end the turn early (see [pauseAfter]).
 */
class TinyAsrEngine internal constructor(
    private val files: ModelFiles,
    private val recognizer: (asr: File, vad: File, threads: Int) -> Recognizer,
    private val pinThread: () -> Int,
    private val input: () -> AudioInput,
) : SpeechEngine {

    constructor(context: Context) : this(context.applicationContext, null)

    /** [input] replaces the microphone in tests. */
    internal constructor(context: Context, input: (() -> AudioInput)?) : this(
        files = ModelFiles(File(context.noBackupFilesDir, "asr"), context.assets::open),
        recognizer = { asr, vad, threads -> TinyAsrRecognizer(asr, vad, threads, isSlow(context)) },
        pinThread = { NativeAsr.pinToBigCores() },
        input = input ?: { Microphone(context) },
    )

    /** One recording, from its [listen] to its last event. */
    private class Turn {
        @Volatile var stopped = false
    }

    private val worker = Executors.newSingleThreadExecutor { work ->
        Thread(work, "farman-speech").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private val current = AtomicReference<Turn?>()
    private val _state = MutableStateFlow<EngineState>(EngineState.NotLoaded)
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    // used on the worker only
    private var loaded: Recognizer? = null
    private var threads = 0

    override suspend fun prepare() {
        withContext(worker) { load() }
    }

    override fun listen(hints: List<String>): Flow<SpeechEvent> = flow {
        val turn = Turn()
        current.getAndSet(turn)?.stopped = true
        try {
            // without a limit on waiting events a slow collector cannot hold up the recording
            emitAll(flow { listen(turn, hints) }.flowOn(worker).buffer(Channel.UNLIMITED))
        } finally {
            current.compareAndSet(turn, null)
        }
    }

    override fun stop() {
        current.get()?.stopped = true
    }

    /** Frees the model's memory after the recording that may be running; [prepare] and [listen] load it again. */
    override fun release() {
        stop()
        CoroutineScope(worker).launch {
            loaded?.close()
            loaded = null
            _state.value = EngineState.NotLoaded
        }
    }

    private fun load(): Recognizer? {
        loaded?.let { return it }
        _state.value = EngineState.Loading
        val message = try {
            if (threads == 0) threads = pinThread()
            loaded = try {
                openModels()
            } catch (_: IllegalStateException) {
                // the right size but not the right content: once more from the app's own copy
                files.clear()
                openModels()
            }
            null
        } catch (_: NoSpace) {
            "حافظهٔ گوشی پر است. حدود ۵۰ مگابایت خالی کنید و دوباره امتحان کنید."
        } catch (_: Exception) {
            LOAD_FAILED
        } catch (_: LinkageError) {
            // no library for this processor
            "تشخیص گفتار روی این گوشی پشتیبانی نمی‌شود."
        } catch (_: OutOfMemoryError) {
            "حافظهٔ گوشی برای تشخیص گفتار کافی نیست. چند برنامه را ببندید و دوباره امتحان کنید."
        }
        _state.value = if (message == null) EngineState.Ready else EngineState.Failed(message)
        return loaded
    }

    private fun openModels(): Recognizer {
        val (asr, vad) = files.unpack(listOf(ASR_MODEL, VAD_MODEL))
        return recognizer(asr, vad, threads)
    }

    private suspend fun FlowCollector<SpeechEvent>.listen(turn: Turn, hints: List<String>) {
        val models = load()
        val last = if (models == null) {
            val failed = state.value as? EngineState.Failed
            SpeechEvent.Error(SpeechError.ENGINE, failed?.message ?: LOAD_FAILED)
        } else {
            try {
                // the microphone first: what is said while the session opens waits in its buffer
                input().use { audio -> models.open(phrases(hints)).use { recognise(turn, audio, it, hints.isEmpty()) } }
            } catch (e: CancellationException) {
                throw e
            } catch (_: MissingPermission) {
                SpeechEvent.Error(SpeechError.PERMISSION, "برای شنیدن صدای شما، اجازهٔ دسترسی به میکروفون لازم است.")
            } catch (_: IOException) {
                SpeechEvent.Error(
                    SpeechError.MICROPHONE,
                    "میکروفون در دسترس نیست. شاید برنامهٔ دیگری از آن استفاده می‌کند؛ دوباره امتحان کنید.",
                )
            } catch (_: Exception) {
                SpeechEvent.Error(SpeechError.ENGINE, "تشخیص گفتار با خطا روبه‌رو شد. دوباره امتحان کنید.")
            }
        }
        // only now, with the microphone closed: the answer may be read aloud at once
        emit(last)
    }

    /** Listens to the end of the turn and returns the last event. */
    private suspend fun FlowCollector<SpeechEvent>.recognise(
        turn: Turn,
        audio: AudioInput,
        session: Recognizer.Session,
        freeText: Boolean,
    ): SpeechEvent {
        val transcript = Transcript()
        val speaker = Speaker()
        val buffer = ShortArray(SAMPLE_RATE / 10)
        var heard = 0 // samples
        var shown = ""
        while (heard < MAX_SECONDS * SAMPLE_RATE) {
            currentCoroutineContext().ensureActive()
            // once stopped, only what was said before that and still waits in the buffer
            val stopped = turn.stopped
            val count = audio.read(buffer, wait = !stopped)
            if (count < 0 || (stopped && count == 0)) break
            heard += count
            val decibels = decibels(buffer, count)
            if (!stopped) emit(SpeechEvent.Level(level(decibels)))

            val ended = transcript.apply(session.push(buffer, count))
            val quiet = session.quiet()
            if (count == buffer.size) speaker.hear(decibels, isSpeech = quiet == 0f)
            val words = if (freeText) transcript.words else speaker.sinceStart(transcript.words)
            val text = words.joined()
            if (ended && text.isNotEmpty()) return SpeechEvent.Final(text)
            if (text != shown) {
                // may also become empty again: TinyASR takes back what it first guessed from a noise
                shown = text
                emit(SpeechEvent.Partial(text))
            }
            if (text.isNotEmpty()) {
                val pause = pauseAfter(text, freeText)
                if (quiet >= pause + Pause.ONSET || (quiet >= pause && !speaker.isStarting)) break
                // speech that has gone on for longer than the soft end of a sentence is someone else's
                if (speaker.others >= OTHERS_HEARD) {
                    val mine = speaker.own(words)
                    val own = mine.joined()
                    if (own.isNotEmpty() && speaker.silence >= pauseAmongOthers(own, freeText) &&
                        (freeText || !takesBack(words.drop(mine.size)))
                    ) return SpeechEvent.Final(own)
                }
            }
            if (!freeText) {
                val command = commandBeforeTalk(words, heard.toFloat() / SAMPLE_RATE)
                if (command != null) return SpeechEvent.Final(command.joined())
            }
            if (text.isEmpty() && heard >= SILENT_SECONDS * SAMPLE_RATE) return NOTHING_HEARD
        }
        currentCoroutineContext().ensureActive()
        transcript.apply(session.finish())
        val text = (if (freeText) transcript.words else speaker.sinceStart(transcript.words)).joined()
        return if (text.isEmpty()) NOTHING_HEARD else SpeechEvent.Final(text)
    }

    private companion object {
        const val MAX_SECONDS = 20
        const val SILENT_SECONDS = 6

        /** Seconds of speech, all of it quieter than the speaker, that make it other people's. */
        const val OTHERS_HEARD = 1.45f
        const val LOAD_FAILED = "بارگذاری تشخیص گفتار انجام نشد. برنامه را ببندید و دوباره باز کنید."
        val NOTHING_HEARD = SpeechEvent.Error(SpeechError.NOTHING_HEARD, "چیزی نشنیدم. دوباره بگویید.")

        /** Phones on which TinyASR should save processor time. */
        fun isSlow(context: Context) =
            !Process.is64Bit() || context.getSystemService(ActivityManager::class.java).isLowRamDevice
    }
}
