package app.farman.speech

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.Closeable
import java.io.IOException
import kotlin.math.log10
import kotlin.math.sqrt

internal const val SAMPLE_RATE = 16_000

/** Where the engine's audio comes from: the microphone, or a recording in tests. Closing ends it on every path. */
internal interface AudioInput : Closeable {
    /**
     * Fills [buffer] with 16 kHz mono samples and returns how many there are; -1 at the end of a recording. With [wait]
     * false only what is already there is returned, possibly 0.
     */
    fun read(buffer: ShortArray, wait: Boolean): Int
}

internal class MissingPermission : IOException()

/** Records until closed; other sound pauses meanwhile, so that music is not heard as speech. */
internal class Microphone(context: Context) : AudioInput {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        .setOnAudioFocusChangeListener { }
        .build()
    private val record = open(context)

    init {
        // refused during a phone call for example; recording is worth trying all the same
        audio.requestAudioFocus(focus)
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IOException("not recording")
        } catch (e: Exception) {
            close()
            throw IOException(e)
        }
    }

    override fun read(buffer: ShortArray, wait: Boolean): Int {
        val mode = if (wait) AudioRecord.READ_BLOCKING else AudioRecord.READ_NON_BLOCKING
        val n = record.read(buffer, 0, buffer.size, mode)
        if (n < 0 || (n == 0 && wait)) throw IOException("read: $n")
        return n
    }

    override fun close() {
        try {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
        } catch (_: IllegalStateException) {
            // released below in any case
        } finally {
            record.release()
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private companion object {
        /** A slow phone may fall behind while it decodes; the recording waits here meanwhile. */
        const val BUFFER_BYTES = 5 * SAMPLE_RATE * Short.SIZE_BYTES

        @SuppressLint("MissingPermission")
        fun open(context: Context): AudioRecord {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                throw MissingPermission()
            }
            val format = AudioFormat.ENCODING_PCM_16BIT
            val least = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, format)
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    format,
                    maxOf(least, BUFFER_BYTES),
                )
            } catch (e: IllegalArgumentException) {
                throw IOException(e)
            }
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                throw IOException("microphone unavailable")
            }
            return record
        }
    }
}

/** Loudness for the animation: 0 at the noise of a quiet room (-55 dB), 1 at loud speech (-10 dB). */
internal fun level(decibels: Float): Float = ((decibels + 55) / 45).coerceIn(0f, 1f)

/** Loudness of the first [count] samples; 0 is the loudest there is. */
internal fun decibels(pcm: ShortArray, count: Int): Float {
    var sum = 0.0
    for (i in 0 until count) sum += pcm[i].toDouble() * pcm[i]
    return (20 * log10(sqrt(sum / maxOf(count, 1)) / 32768 + 1e-9)).toFloat()
}
