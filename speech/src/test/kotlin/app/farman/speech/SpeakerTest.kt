package app.farman.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerTest {
    private val speaker = Speaker()

    private fun hear(vararg parts: Pair<Int, Float>) = parts.forEach { (tenths, db) -> repeat(tenths) { speaker.hear(db, isSpeech = db > -50f) } }
    private fun words(vararg starts: Double) = starts.map { Word("$it", it.toFloat()) }
    private fun List<Word>.starts() = map { it.text.toDouble() }

    @Test fun `silence is counted from the last loud moment, whoever else talks`() {
        hear(10 to -36f, 10 to -20f, 12 to -34f)
        assertEquals(1.2f, speaker.silence, 0.01f)
        assertEquals(1.2f, speaker.others, 0.01f)
        assertFalse(speaker.isStarting)
        hear(1 to -24f)
        assertTrue(speaker.isStarting)
        hear(1 to -24f)
        assertEquals(0f, speaker.silence, 0.01f)
        assertEquals(0f, speaker.others, 0.01f)
    }

    @Test fun `silence is nobody else talking`() {
        hear(10 to -20f, 10 to -60f, 3 to -34f)
        assertEquals(1.3f, speaker.silence, 0.01f)
        assertEquals(0.3f, speaker.others, 0.01f)
    }

    @Test fun `only the speaker's words are kept`() {
        hear(10 to -36f, 10 to -20f, 15 to -40f)
        val all = words(0.1, 0.4, 0.8, 1.2, 1.7, 2.2, 2.6, 3.0)
        // 0.8: TinyASR's first start is early; 2.2: its last word may be, too
        assertEquals(listOf(0.8, 1.2, 1.7, 2.2), speaker.own(speaker.sinceStart(all)).starts())
        assertEquals(listOf(0.8, 1.2, 1.7, 2.2, 2.6, 3.0), speaker.sinceStart(all).starts())
    }

    @Test fun `a command that begins softly is whole`() {
        hear(10 to -36f, 10 to -20f)
        val words = "بگو به مریم دیر می‌رسم".split(' ').mapIndexed { i, w -> Word(w, i * 0.3f) }
        assertEquals(words, speaker.sinceStart(words))
    }

    @Test fun `the soft end of a sentence is the speaker's`() {
        hear(10 to -20f, 8 to -34f, 10 to -45f)
        assertEquals(listOf(0.5, 1.1, 1.4, 1.7), speaker.own(words(0.5, 1.1, 1.4, 1.7, 2.6)).starts())
    }

    @Test fun `noise as loud as the speaker is not taken for them starting again`() {
        hear(10 to -20f)
        repeat(10) { speaker.hear(-25f, isSpeech = false) }
        assertFalse(speaker.isStarting)
    }

    @Test fun `a knock is neither the speaker nor their level`() {
        hear(5 to -60f, 1 to -5f, 5 to -60f, 10 to -20f, 5 to -36f, 1 to -21f, 5 to -36f)
        assertEquals(1.1f, speaker.silence, 0.01f)
        assertEquals(listOf(1.2), speaker.sinceStart(words(0.5, 1.2)).starts())
    }

    @Test fun `a long horn is not the speaker's level`() {
        repeat(10) { speaker.hear(-5f, isSpeech = false) }
        hear(10 to -20f, 6 to -60f)
        assertEquals(0.6f, speaker.silence, 0.01f)
        assertFalse(speaker.isStarting)
    }

    @Test fun `without a sound everything is kept`() {
        hear(20 to -180f)
        assertEquals(0f, speaker.silence, 0f)
        assertFalse(speaker.isStarting)
        assertEquals(listOf(0.1, 1.5), speaker.own(words(0.1, 1.5)).starts())
    }
}
