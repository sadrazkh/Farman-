package app.farman.data

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.farman.assistant.Speaker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Android text to speech, used only when an installed engine has a Persian voice that works offline: replies contain
 * names and message texts, which must not be sent to a speech server.
 */
class TtsSpeaker(private val context: Context, scope: CoroutineScope) : Speaker {
    override val available = MutableStateFlow(false)
    private var engine: TextToSpeech? = null
    private val ids = AtomicLong()

    @Volatile
    private var current: Pair<String, CompletableDeferred<Unit>>? = null

    init {
        scope.launch { findPersianEngine() }
    }

    private suspend fun findPersianEngine() {
        val first = open(null) ?: return
        if (first.usePersian()) return use(first)
        val others = first.engines.map { it.name }.filter { it != first.defaultEngine }
        first.shutdown()
        for (name in others) {
            val next = open(name) ?: continue
            if (next.usePersian()) return use(next)
            next.shutdown()
        }
    }

    private suspend fun open(name: String?): TextToSpeech? {
        val ready = CompletableDeferred<Int>()
        val tts = TextToSpeech(context, { ready.complete(it) }, name)
        if (withTimeoutOrNull(10_000) { ready.await() } == TextToSpeech.SUCCESS) return tts
        tts.shutdown()
        return null
    }

    private fun TextToSpeech.usePersian(): Boolean = try {
        val persian = Locale("fa", "IR")
        if (setLanguage(persian) < TextToSpeech.LANG_AVAILABLE) {
            false
        } else if (voice?.isNetworkConnectionRequired != true) {
            true
        } else {
            val offline = voices.orEmpty().firstOrNull {
                it.locale.language in setOf("fa", "fas", "per") && !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
            }
            offline != null && setVoice(offline) == TextToSpeech.SUCCESS
        }
    } catch (_: RuntimeException) { // Third-party engines fail in creative ways.
        false
    }

    private fun use(tts: TextToSpeech) {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) = finished(utteranceId)
            override fun onStop(utteranceId: String, interrupted: Boolean) = finished(utteranceId)
            override fun onError(utteranceId: String, errorCode: Int) = finished(utteranceId)

            @Deprecated("Still abstract in the base class")
            override fun onError(utteranceId: String) = finished(utteranceId)
        })
        engine = tts
        available.value = true
    }

    private fun finished(id: String) {
        current?.takeIf { it.first == id }?.second?.complete(Unit)
    }

    override suspend fun speak(text: String) {
        val tts = engine ?: return
        val id = ids.incrementAndGet().toString()
        val done = CompletableDeferred<Unit>()
        current = id to done
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id) != TextToSpeech.SUCCESS) return
        done.await()
        delay(ECHO_MS)
    }

    override fun stop() {
        engine?.stop()
        current?.second?.complete(Unit)
    }

    private companion object {
        /** Lets the loudspeaker fall silent before the microphone may open. */
        const val ECHO_MS = 200L
    }
}
