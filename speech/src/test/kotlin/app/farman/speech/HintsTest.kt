package app.farman.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class HintsTest {
    @Test fun `hints are kept apart, cleaned and in order`() {
        assertEquals(
            "علی رضایی | مریم | تلگرام",
            contextText(listOf(" علی \n رضایی", "", "مریم", "مریم ", "|تلگرام|")),
        )
        assertEquals("", contextText(emptyList()))
    }

    @Test fun `the first hundred win`() {
        assertEquals((1..100).joinToString(" | "), contextText((1..5000).map(Int::toString)))
    }

    @Test fun `level goes from silence to loud speech`() {
        assertEquals(0f, level(ShortArray(100), 100), 0f)
        assertEquals(0f, level(ShortArray(0), 0), 0f)
        assertEquals(1f, level(ShortArray(100) { Short.MIN_VALUE }, 100), 0f)
        assertEquals(0.56f, level(ShortArray(100) { 1036 }, 100), 0.01f) // -30 dB
    }
}
