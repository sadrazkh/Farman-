package app.farman.speech

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.farman.core.EngineState
import app.farman.core.SpeechEvent
import java.io.File
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The real library and model on a device or emulator, fed with recordings (synthetic voices) instead of a microphone. */
@RunWith(AndroidJUnit4::class)
class TranscribeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private var file = ""
    private val engine = TinyAsrEngine(context) { Recording(instrumentation.context.assets.open(file).use { it.readBytes() }) }

    /** A 16 kHz mono WAV with a plain 44-byte header, then silence for the end of the turn. */
    private class Recording(wav: ByteArray) : AudioInput {
        private val pcm = ShortArray((wav.size - 44) / 2 + 3 * SAMPLE_RATE) {
            val i = 44 + it * 2
            if (i + 1 < wav.size) ((wav[i].toInt() and 0xff) or (wav[i + 1].toInt() shl 8)).toShort() else 0
        }
        private var at = 0
        override fun read(buffer: ShortArray, wait: Boolean): Int {
            val n = minOf(buffer.size, pcm.size - at)
            if (n == 0) return -1
            pcm.copyInto(buffer, 0, at, at + n)
            at += n
            return n
        }
        override fun close() = Unit
    }

    private fun transcribe(name: String, hints: List<String> = emptyList()): String {
        file = name
        val started = SystemClock.elapsedRealtime()
        val last = runBlocking { engine.listen(hints).last() }
        Log.i("TranscribeTest", "$name: ${SystemClock.elapsedRealtime() - started} ms, $last")
        return (last as? SpeechEvent.Final)?.text ?: throw AssertionError("$name: $last")
    }

    @After fun release() = engine.release()

    @Test fun recognisesPersianCommands() {
        runBlocking { engine.prepare() }
        assertEquals(EngineState.Ready, engine.state.value)

        val call = transcribe("call_ali_dilara.wav", listOf("علی رضایی", "مریم"))
        assertTrue(call, "علی رضایی" in call && "تماس بگیر" in call)
        val cooler = transcribe("ac_22_farid.wav")
        assertTrue(cooler, "کولر" in cooler && ("۲۲" in cooler || "بیست و دو" in cooler))
    }

    @Test fun aModelCutShortByAPowerFailureIsRebuilt() {
        val dir = File(context.noBackupFilesDir, "asr").apply { mkdirs() }
        File(dir, ASR_MODEL.fileName).writeBytes(ByteArray(1000))
        runBlocking { engine.prepare() }
        assertEquals(EngineState.Ready, engine.state.value)
    }

    @Test fun aModelWithDamagedContentIsRebuilt() {
        val dir = File(context.noBackupFilesDir, "asr").apply { mkdirs() }
        java.io.RandomAccessFile(File(dir, ASR_MODEL.fileName), "rw").use {
            it.setLength(0)
            it.setLength(ASR_MODEL.size)
        }
        runBlocking { engine.prepare() }
        assertEquals(EngineState.Ready, engine.state.value)
    }

    @Test fun staleHandlesAreSafe() {
        for (handle in listOf(0L, -1L, Long.MAX_VALUE)) {
            NativeAsr.close(handle)
            NativeAsr.free(handle)
            assertThrows(IllegalStateException::class.java) { NativeAsr.open(handle, "fa", "", 0f, false, 0f) }
            assertThrows(IllegalStateException::class.java) { NativeAsr.push(handle, ShortArray(10), 10) }
            assertThrows(IllegalStateException::class.java) { NativeAsr.push(handle, ShortArray(10), 11) }
            assertThrows(IllegalStateException::class.java) { NativeAsr.quiet(handle) }
            assertThrows(IllegalStateException::class.java) { NativeAsr.finish(handle) }
        }
        assertThrows(IllegalStateException::class.java) { NativeAsr.load("/no/file", "/no/file", 1) }
    }
}
