package app.farman.speech

import app.farman.core.EngineState
import app.farman.core.SpeechError
import app.farman.core.SpeechEvent
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The engine around a recogniser and a microphone that follow a script. */
class TinyAsrEngineTest {
    @get:Rule val folder = TemporaryFolder()

    /** Endless silence unless [samples] says otherwise. */
    private inner class Input(var samples: Int = Int.MAX_VALUE, val onRead: (Int) -> Unit = {}) : AudioInput {
        var reads = 0
        var closed = 0
        override fun read(buffer: ShortArray, wait: Boolean): Int {
            onRead(++reads)
            if (!wait) return 0
            if (samples <= 0) return -1
            samples -= buffer.size
            return buffer.size
        }
        override fun close() { closed++ }
    }

    /**
     * [script]: events by the number of the push, from 1; the last push is "finish" (0). The speaker is silent after
     * push [silentAfter].
     */
    private inner class Fake(val script: Map<Int, String>, val silentAfter: Int = Int.MAX_VALUE) : Recognizer {
        var phrases = ""
        var pushes = 0
        var sessionsClosed = 0
        var closed = 0
        override fun open(phrases: String) = object : Recognizer.Session {
            init { this@Fake.phrases = phrases }
            override fun push(pcm: ShortArray, count: Int) = script[++pushes] ?: "[]"
            override fun quiet() = maxOf(0, pushes - silentAfter) / 10f
            override fun finish() = script[0] ?: "[]"
            override fun close() { sessionsClosed++ }
        }
        override fun close() { closed++ }
    }

    private var loads = 0

    private fun engine(fake: Fake, load: (Int) -> Unit = {}, input: () -> AudioInput) = TinyAsrEngine(
        files = ModelFiles(File(folder.root, "asr")) { throw IOException("no asset") }.also { placeModels() },
        recognizer = { _, _, _ -> load(++loads); fake },
        pinThread = { 1 },
        input = input,
    )

    /** Files of the right size stand in for the models; sparse, so they cost nothing. */
    private fun placeModels() {
        val dir = File(folder.root, "asr").apply { mkdirs() }
        for (m in listOf(ASR_MODEL, VAD_MODEL)) {
            RandomAccessFile(File(dir, m.fileName), "rw").use { it.setLength(m.size) }
        }
    }

    private fun run(block: suspend CoroutineScope.() -> Unit) =
        runBlocking { withTimeout(20_000, block) }

    private fun List<SpeechEvent>.withoutLevels() = filter { it !is SpeechEvent.Level }

    @Test fun `partials, then one final at the end of the turn, with the microphone closed`() = run {
        val fake = Fake(
            mapOf(
                3 to "[${partial(listOf("کولر"), emptyList())}]",
                4 to "[${partial(listOf("کولر"), emptyList())}]",
                5 to "[${partial(listOf("کولر", "رو"), listOf("روشن"))}]",
                9 to "[${commit("کولر", "رو", "روشن", "کن.")},${partial(emptyList(), emptyList())}]",
            ),
        )
        val input = Input()
        val events = engine(fake) { input }.listen(listOf("کولر", "علی رضایی")).toList()
        assertEquals(
            listOf(SpeechEvent.Partial("کولر"), SpeechEvent.Partial("کولر رو روشن"), SpeechEvent.Final("کولر رو روشن کن.")),
            events.withoutLevels(),
        )
        assertEquals(9, events.count { it is SpeechEvent.Level })
        assertEquals(listOf("کولر", "علی رضایی", "رضایی"), fake.phrases.lines().takeLast(3))
        assertEquals(1 to 1, input.closed to fake.sessionsClosed)
    }

    /** Seconds of silence, in tenths, until [text] is taken for the whole of what is said. */
    private suspend fun waited(text: String, hints: List<String>): Int {
        val words = text.split(' ')
        val fake = Fake(mapOf(3 to "[${partial(words, emptyList())}]", 0 to "[${commit(*words.toTypedArray())},${partial(emptyList(), emptyList())}]"), silentAfter = 5)
        val input = Input()
        assertEquals(SpeechEvent.Final(text), engine(fake) { input }.listen(hints).toList().last())
        assertEquals(1 to 1, input.closed to fake.sessionsClosed)
        return fake.pushes - 5
    }

    @Test fun `the silence that ends the turn depends on what was said`() = run {
        val hints = listOf("کولر")
        assertEquals(8, waited("تلگرام رو باز کن", hints))
        assertEquals(12, waited("کولر رو روشن کن", hints))
        assertEquals(16, waited("زنگ بزن به مامان", hints))
        assertEquals(20, waited("به مریم بگو دیر می‌رسم", hints))
        assertEquals(24, waited("به مریم بگو", hints))
    }

    @Test fun `without hints the text may be a message and a command in it ends nothing early`() = run {
        assertEquals(20, waited("کولر رو روشن کن", emptyList()))
        assertEquals(24, waited("کولر رو روشن کن و", emptyList()))
    }

    @Test fun `speaking on starts the silence again`() = run {
        val fake = object : Recognizer {
            var pushes = 0
            override fun open(phrases: String) = object : Recognizer.Session {
                override fun push(pcm: ShortArray, count: Int) = when (++pushes) {
                    2 -> "[${partial(listOf("کولر", "رو", "روشن", "کن"), emptyList())}]"
                    12 -> "[${partial(listOf("کولر", "رو", "روشن", "کن", "و"), emptyList())}]"
                    else -> "[]"
                }
                override fun quiet() = if (pushes < 10) pushes / 13f else maxOf(0, pushes - 12) / 10f
                override fun finish() = "[${commit("کولر")}]"
                override fun close() = Unit
            }
            override fun close() = Unit
        }
        val engine = TinyAsrEngine(
            files = ModelFiles(File(folder.root, "asr")) { throw IOException("no asset") }.also { placeModels() },
            recognizer = { _, _, _ -> fake },
            pinThread = { 1 },
            input = { Input() },
        )
        engine.listen(listOf("کولر")).toList()
        assertEquals(12 + 24, fake.pushes)
    }

    /**
     * What [words] (with their starts) come to when each 0.1 s is as loud as [decibels] says, while the VAD hears
     * speech all along; the seconds it took.
     */
    private suspend fun amongOthers(words: List<Pair<String, Double>>, decibels: (Int) -> Double): Pair<SpeechEvent, Double> {
        var pushes = 0
        fun json(all: List<Pair<String, Double>>) = all.joinToString(",", "[", "]") { (w, at) -> """{"text":"$w","start":$at,"end":$at}""" }
        val fake = object : Recognizer {
            override fun open(phrases: String) = object : Recognizer.Session {
                override fun push(pcm: ShortArray, count: Int): String {
                    pushes++
                    return """[{"type":"partial","open":${json(words.filter { it.second < pushes / 10.0 })},"tail":[]}]"""
                }
                override fun quiet() = 0f
                override fun finish() = """[{"type":"commit","words":${json(words)}},{"type":"partial","open":[],"tail":[]}]"""
                override fun close() = Unit
            }
            override fun close() = Unit
        }
        val input = object : AudioInput {
            override fun read(buffer: ShortArray, wait: Boolean): Int {
                buffer.fill((32768 * Math.pow(10.0, decibels(pushes) / 20)).toInt().toShort())
                return buffer.size
            }
            override fun close() = Unit
        }
        val engine = TinyAsrEngine(
            files = ModelFiles(File(folder.root, "asr")) { throw IOException("no asset") }.also { placeModels() },
            recognizer = { _, _, _ -> fake },
            pinThread = { 1 },
            input = { input },
        )
        return engine.listen(listOf("کولر")).toList().last() to pushes / 10.0
    }

    private val talk = listOf("هوا" to 0.2, "خوبه" to 0.5, "به" to 1.0, "علی" to 1.2, "زنگ" to 1.6, "بزن" to 1.9, "دیروز" to 2.8, "رفتیم" to 3.0, "پارک" to 3.4)

    @Test fun `quieter people nearby neither hold up the turn nor get into the text`() = run {
        val (last, seconds) = amongOthers(talk) { if (it in 11 until 22) -20.0 else -34.0 }
        assertEquals(SpeechEvent.Final("به علی زنگ بزن"), last)
        assertEquals(2.2 + 1.5, seconds, 0.01) // of others' speech; DONE + OTHERS are over by then
    }

    @Test fun `a command called off in a low voice is not carried out`() = run {
        val words = talk.take(6) + listOf("نه" to 2.8, "ولش" to 3.0, "بعدا" to 3.4)
        val (last, _) = amongOthers(words) { if (it in 11 until 22) -20.0 else -34.0 }
        assertEquals(SpeechEvent.Final(words.drop(2).joinToString(" ") { it.first }), last)
    }

    @Test fun `a sentence may end softly`() = run {
        var pushes = 0
        val words = "کولر رو بذار روی هفتاد درصد".split(' ')
        val fake = object : Recognizer {
            override fun open(phrases: String) = object : Recognizer.Session {
                override fun push(pcm: ShortArray, count: Int) = if (++pushes == 5) "[${partial(words, emptyList())}]" else "[]"
                override fun quiet() = maxOf(0, pushes - 21) / 10f
                override fun finish() = "[]"
                override fun close() = Unit
            }
            override fun close() = Unit
        }
        val input = object : AudioInput {
            override fun read(buffer: ShortArray, wait: Boolean): Int {
                buffer.fill(if (pushes < 12) 3000 else if (pushes < 21) 900 else 0)
                return buffer.size
            }
            override fun close() = Unit
        }
        val engine = TinyAsrEngine(
            files = ModelFiles(File(folder.root, "asr")) { throw IOException("no asset") }.also { placeModels() },
            recognizer = { _, _, _ -> fake },
            pinThread = { 1 },
            input = { input },
        )
        assertEquals(SpeechEvent.Final(words.joinToString(" ")), engine.listen(listOf("کولر")).toList().last())
        assertEquals(21 + 12, pushes)
    }

    @Test fun `someone as loud as the speaker cannot be told apart`() = run {
        val (last, seconds) = amongOthers(talk) { if (it in 11 until 22) -20.0 else -25.0 }
        assertEquals(SpeechEvent.Final(talk.joinToString(" ") { it.first }), last)
        assertEquals(20.0, seconds, 0.0)
    }

    @Test fun `a sound just as the turn would end gives it a moment more`() = run {
        val fake = Fake(mapOf(3 to "[${partial("تلگرام رو باز کن".split(' '), emptyList())}]", 0 to "[${commit("تلگرام")}]"), silentAfter = 5)
        val input = object : AudioInput {
            override fun read(buffer: ShortArray, wait: Boolean): Int {
                buffer.fill(if (fake.pushes < 5 || fake.pushes in 12..13) 3000 else 30)
                return buffer.size
            }
            override fun close() = Unit
        }
        engine(fake) { input }.listen(listOf("کولر")).toList()
        assertEquals(5 + 10, fake.pushes)
    }

    @Test fun `nothing said for six seconds`() = run {
        val fake = Fake(emptyMap())
        val input = Input()
        val last = engine(fake) { input }.listen().toList().withoutLevels().single()
        assertEquals(SpeechError.NOTHING_HEARD, (last as SpeechEvent.Error).kind)
        assertEquals(60, fake.pushes)
        assertEquals(1, input.closed)
    }

    @Test fun `a first guess taken back is withdrawn and does not count as speech`() = run {
        val fake = Fake(mapOf(3 to "[${partial(listOf("چرا؟"), emptyList())}]", 5 to "[${partial(emptyList(), emptyList())}]"))
        val events = engine(fake) { Input() }.listen().toList().withoutLevels()
        assertEquals(listOf(SpeechEvent.Partial("چرا؟"), SpeechEvent.Partial("")), events.dropLast(1))
        assertEquals(SpeechError.NOTHING_HEARD, (events.last() as SpeechEvent.Error).kind)
    }

    @Test fun `twenty seconds is the limit`() = run {
        val fake = Fake(mapOf(2 to "[${partial(listOf("به"), emptyList())}]", 0 to "[${commit("به", "مریم")},${partial(emptyList(), emptyList())}]"))
        assertEquals(SpeechEvent.Final("به مریم"), engine(fake) { Input() }.listen().toList().last())
        assertEquals(200, fake.pushes)
    }

    @Test fun `stop finalises what was said`() = run {
        val fake = Fake(mapOf(2 to "[${partial(listOf("به"), emptyList())}]", 0 to "[${commit("به", "مریم.")},${partial(emptyList(), emptyList())}]"))
        lateinit var engine: TinyAsrEngine
        val input = Input(onRead = { if (it == 5) engine.stop() })
        engine = engine(fake) { input }
        assertEquals(SpeechEvent.Final("به مریم."), engine.listen().toList().last())
        assertEquals(1, input.closed)
        assertTrue(input.reads < 10)
    }

    @Test fun `stop before a word is nothing heard`() = run {
        lateinit var engine: TinyAsrEngine
        engine = engine(Fake(emptyMap())) { Input(onRead = { if (it == 2) engine.stop() }) }
        val last = engine.listen().toList().last()
        assertEquals(SpeechError.NOTHING_HEARD, (last as SpeechEvent.Error).kind)
    }

    @Test fun `cancelling releases the microphone and the engine stays usable`() = run {
        val fake = Fake(emptyMap())
        val input = Input(onRead = { Thread.sleep(5) })
        val engine = engine(fake) { input }
        val started = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) { engine.listen().onEach { started.complete(Unit) }.toList() }
        started.await()
        job.cancelAndJoin()
        assertEquals(1 to 1, input.closed to fake.sessionsClosed)

        engine.listen().first() // cancels itself after one event
        assertEquals(2 to 2, input.closed to fake.sessionsClosed)
        assertEquals(1, loads)
    }

    @Test fun `a second recording ends the first`() = run {
        val fake = Fake(emptyMap())
        val inputs = mutableListOf<Input>()
        val engine = engine(fake) { Input(onRead = { Thread.sleep(2) }).also { inputs += it } }
        val started = CompletableDeferred<Unit>()
        val first = CompletableDeferred<List<SpeechEvent>>()
        launch(Dispatchers.Default) { first.complete(engine.listen().onEach { started.complete(Unit) }.toList()) }
        started.await()
        val second = engine.listen().toList()
        assertTrue(first.await().last() is SpeechEvent.Error)
        assertTrue(inputs[0].reads < 60)
        assertEquals(60, second.count { it is SpeechEvent.Level })
        assertEquals(listOf(1, 1), inputs.map { it.closed })
    }

    @Test fun `failures become one error event`() = run {
        suspend fun kind(input: () -> AudioInput, fake: Fake = Fake(emptyMap())) =
            (engine(fake, input = input).listen().toList().withoutLevels().single() as SpeechEvent.Error).kind
        assertEquals(SpeechError.PERMISSION, kind({ throw MissingPermission() }))
        assertEquals(SpeechError.MICROPHONE, kind({ throw IOException() }))
        val broken = Input(onRead = { if (it == 3) throw IOException("read") })
        assertEquals(SpeechError.MICROPHONE, kind({ broken }))
        assertEquals(1, broken.closed)
        val input = Input()
        val fake = Fake(mapOf(2 to "not json"))
        assertEquals(SpeechError.ENGINE, kind({ input }, fake))
        assertEquals(1 to 1, input.closed to fake.sessionsClosed)
    }

    @Test fun `states of loading, failing, releasing`() = run {
        val fake = Fake(emptyMap())
        var fail = true
        val engine = engine(fake, load = { if (fail) throw UnsatisfiedLinkError() }) { Input() }
        assertEquals(EngineState.NotLoaded, engine.state.value)
        engine.prepare()
        assertTrue(engine.state.value is EngineState.Failed)
        val error = engine.listen().toList().single() as SpeechEvent.Error
        assertEquals(SpeechError.ENGINE to (engine.state.value as EngineState.Failed).message, error.kind to error.message)

        fail = false
        engine.prepare()
        engine.prepare()
        assertEquals(EngineState.Ready, engine.state.value)
        assertEquals(3, loads)

        engine.release()
        engine.state.first { it == EngineState.NotLoaded }
        assertEquals(1, fake.closed)
        engine.prepare()
        assertEquals(EngineState.Ready, engine.state.value)
    }

    @Test fun `files that do not load are unpacked again once`() = run {
        // sizes of the real models with other content: right for ModelFiles, which cannot be asked to unpack them here
        val engine = engine(Fake(emptyMap()), load = { throw IllegalStateException("corrupted") }) { Input() }
        engine.prepare()
        assertEquals(1, loads) // the second attempt found no asset to unpack
        assertTrue(engine.state.value is EngineState.Failed)
        assertTrue(File(folder.root, "asr").list()!!.isEmpty())
    }
}
