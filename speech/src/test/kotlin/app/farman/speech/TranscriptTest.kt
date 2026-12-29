package app.farman.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTest {
    private val transcript = Transcript()

    @Test fun `text is committed, open and tail words in that order`() {
        transcript.apply("[${commit("سلام.")},${partial(listOf("با", "علی"), listOf("رضایی"))}]")
        assertEquals("سلام. با علی رضایی", transcript.words.joined())
    }

    @Test fun `a partial replaces the previous one`() {
        transcript.apply("[${partial(listOf("چرا؟"), listOf("قوه"))}]")
        transcript.apply("[${partial(listOf("چراغ", "قوه"), emptyList())}]")
        assertEquals("چراغ قوه", transcript.words.joined())
    }

    @Test fun `join words follow without a space, also across lists`() {
        transcript.apply("""[{"type":"commit","words":[{"text":"دقیقه","start":0.1,"end":0.2}]},
            {"type":"partial","open":[{"text":"ای","start":0.2,"end":0.3,"join":true}],
             "tail":[{"text":"بذار","start":0.3,"end":0.4,"join":false}]}]""")
        assertEquals("دقیقهای بذار", transcript.words.joined())
    }

    @Test fun `a commit that leaves nothing open ends the turn`() {
        assertFalse(transcript.apply("[${partial(listOf("کولر", "رو", "روشن", "کن."), emptyList())}]"))
        assertTrue(transcript.apply("""[${commit("کولر", "رو", "روشن", "کن.")},${partial(emptyList(), emptyList())}]"""))
        assertEquals("کولر رو روشن کن.", transcript.words.joined())
    }

    @Test fun `a sentence end inside running speech does not end the turn`() {
        assertFalse(transcript.apply("""[${commit("سلام.")},${partial(listOf("کولر"), emptyList())}]"""))
        assertEquals("سلام. کولر", transcript.words.joined())
    }

    @Test fun `the end-of-turn head and unknown events change nothing by themselves`() {
        assertFalse(transcript.apply("""[{"type":"eou","at":3.1,"p":0.930},{"type":"later"}]"""))
        assertFalse(transcript.apply("[]"))
        assertEquals("", transcript.words.joined())
    }

    @Test fun `replace swaps all committed words`() {
        transcript.apply("[${commit("یک", "دو")}]")
        transcript.apply("""[{"type":"replace","words":[{"text":"سه","start":0,"end":1}]}]""")
        assertEquals("سه", transcript.words.joined())
    }

    @Test fun `punctuation alone is not speech`() {
        assertEquals("", transcript.words.joined())
        transcript.apply("[${partial(listOf("..."), listOf("؟"))}]")
        assertEquals("", transcript.words.joined())
        transcript.apply("[${partial(listOf("۲۲"), emptyList())}]")
        assertEquals("۲۲", transcript.words.joined())
    }
}

internal fun commit(vararg words: String) = """{"type":"commit","words":${words(words.toList())}}"""
internal fun partial(open: List<String>, tail: List<String>) =
    """{"type":"partial","open":${words(open)},"tail":${words(tail)}}"""

private fun words(words: List<String>) =
    words.joinToString(",", "[", "]") { """{"text":"$it","start":0.52,"end":0.90}""" }
