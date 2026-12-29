package app.farman.speech

/**
 * libfarman_asr.so (native/farman-asr). Handles are plain numbers that are never reused: a closed or zero handle is an
 * error or does nothing. Failures are thrown as IllegalStateException.
 */
internal object NativeAsr {
    init {
        System.loadLibrary("farman_asr")
    }

    /** Keeps the calling thread and the threads it starts on the fastest cores; returns how many threads to use. */
    @JvmStatic external fun pinToBigCores(): Int

    /** Takes unpacked files. [threads] start on first use, from the thread that recognises. */
    @JvmStatic external fun load(asrPath: String, vadPath: String, threads: Int): Long
    @JvmStatic external fun free(models: Long)

    /**
     * [phrases] become likelier, one a line; TinyASR takes 64. [score] 0 is its own weight for them. After [maxPause]
     * seconds of silence TinyASR commits everything by itself.
     */
    @JvmStatic external fun open(
        models: Long,
        language: String,
        phrases: String,
        score: Float,
        lowCpu: Boolean,
        maxPause: Float,
    ): Long

    /** The first [count] samples of [pcm], 16 kHz mono; returns events as documented in tinyasr.h. */
    @JvmStatic external fun push(session: Long, pcm: ShortArray, count: Int): String

    /** Seconds since the last speech heard in the audio pushed so far; 0 while someone speaks. */
    @JvmStatic external fun quiet(session: Long): Float
    @JvmStatic external fun finish(session: Long): String
    @JvmStatic external fun close(session: Long)
}
