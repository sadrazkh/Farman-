package app.farman.speech

import kotlin.math.roundToInt

/** A word as TinyASR gives it: [start] in seconds from the start of the recording; [join]: no space before it. */
internal class Word(val text: String, val start: Float, val join: Boolean = false)

/**
 * Tells the one who holds the phone from people talking further away, by loudness alone. Voices 11 dB and more below
 * the speaker's are told apart, someone right beside them is not. Measured with levels that wander and sink as speech
 * does: see the tests and docs/DEV.md.
 */
internal class Speaker {
    /** dB of each 0.1 s so far. */
    private val levels = ArrayList<Float>()

    /** Whether the VAD took each for speech. */
    private val speech = ArrayList<Boolean>()

    /** How loud the speaker is: the fifth loudest 0.1 s, so that a slammed door does not count. */
    private var voice = SILENCE

    /** The seconds between which the speaker was heard; null before that. */
    private var spoke: ClosedFloatingPointRange<Float>? = null

    /** The last 0.1 s was as loud as the speaker: they may be about to go on. */
    val isLoud: Boolean get() = levels.isNotEmpty() && isLoud(levels.size - 1)

    /** Seconds since the speaker was heard; 0 if they were not yet. */
    val silence: Float get() = spoke?.let { levels.size * STEP - it.endInclusive } ?: 0f

    /** Seconds of speech, by anybody, since the speaker was heard. */
    val others: Float get() = spoke?.let { speech.drop((it.endInclusive / STEP).roundToInt()).count { s -> s } * STEP } ?: 0f

    /** Takes the loudness of the next 0.1 s. */
    fun hear(decibels: Float, isSpeech: Boolean) {
        levels += decibels
        speech += isSpeech
        voice = levels.sortedDescending()[minOf(LOUDEST, levels.size) - 1]
        // one loud moment alone is a knock, or a neighbour's
        val loud = levels.indices.filter { i -> isLoud(i) && (i - 2..i + 2).any { it != i && it in levels.indices && isLoud(it) } }
        spoke = if (loud.isEmpty()) null else loud.first() * STEP..(loud.last() + 1) * STEP
    }

    /** [words] without what others said before the speaker began. */
    fun sinceStart(words: List<Word>): List<Word> {
        val from = (spoke ?: return words).start - EARLY
        return words.dropWhile { it.start < from }
    }

    /** [words] without what others said before the speaker began and after they fell silent. */
    fun own(words: List<Word>): List<Word> {
        var end = (spoke ?: return words).endInclusive
        return sinceStart(words).takeWhile { word ->
            if (word.start <= end + LATE) return@takeWhile true
            // voices sink at the end of a sentence: a softer word goes on if it follows at once
            val at = (word.start / STEP).toInt()
            val follows = word.start <= end + GAP && (at..at + 2).any { it in levels.indices && levels[it] >= voice - SOFT }
            if (follows) end = word.start + 2 * STEP
            follows
        }
    }

    private fun isLoud(i: Int) = levels[i] >= voice - NEAR && levels[i] > SILENCE

    private companion object {
        const val STEP = 0.1f
        const val LOUDEST = 5

        /** dB; what is quieter is nobody. */
        const val SILENCE = -75f

        /** How far below their loudest the speaker still is, at least once in a while. */
        const val NEAR = 8f

        /** The same for the last words of a sentence. */
        const val SOFT = 18f

        /** TinyASR gives the first word a start up to this much before it is heard. */
        const val EARLY = 0.4f
        const val LATE = 0.3f
        const val GAP = 0.5f
    }
}
