package app.farman.speech

import java.io.Closeable
import java.io.File

/** Loaded models. Everything here is called on the engine's one recognition thread. */
internal interface Recognizer : Closeable {
    /** [phrases]: made likelier, one a line. */
    fun open(phrases: String): Session

    interface Session : Closeable {
        /** Returns TinyASR events as JSON. */
        fun push(pcm: ShortArray, count: Int): String

        /** Seconds since the last speech heard; 0 while someone speaks. */
        fun quiet(): Float
        fun finish(): String
    }
}

internal class TinyAsrRecognizer(asr: File, vad: File, threads: Int, private val lowCpu: Boolean) : Recognizer {
    private val models = NativeAsr.load(asr.path, vad.path, threads)

    override fun open(phrases: String) = object : Recognizer.Session {
        private val session = NativeAsr.open(models, "fa", phrases, PHRASE_SCORE, lowCpu, maxPause = Pause.OPEN)
        override fun push(pcm: ShortArray, count: Int) = NativeAsr.push(session, pcm, count)
        override fun quiet() = NativeAsr.quiet(session)
        override fun finish() = NativeAsr.finish(session)
        override fun close() = NativeAsr.close(session)
    }

    override fun close() = NativeAsr.free(models)

    private companion object {
        /** TinyASR's own is 1.3. 2 gets more commands right in noise; 3 does worse again, most of all when others talk. */
        const val PHRASE_SCORE = 2f
    }
}
