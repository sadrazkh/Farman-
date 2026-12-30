package app.farman.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HintsTest {
    private fun lines(vararg hints: String) = phrases(hints.toList()).lines()

    @Test fun `hints follow the words of commands, cleaned, once, with last names on their own`() {
        val commands = lines("تایمر") // is one itself
        assertTrue("زنگ بزن" in commands && commands.count { it == "تایمر" } == 1)
        assertEquals(
            commands + listOf("علی رضایی", "مریم", "گلناز ملک زاده", "رضایی", "زاده"),
            lines(" علی \n رضایی", "", "مریم", "مریم ", "تایمر", "گلناز ملک زاده"),
        )
    }

    @Test fun `without hints nothing is made likelier`() {
        assertEquals("", phrases(emptyList()))
        assertEquals("", phrases(listOf(" ")))
    }

    @Test fun `no more than TinyASR takes, the first hints before the last ones and before last names`() {
        val all = phrases((1..5000).map { "a$it b$it" }).lines()
        assertEquals(64, all.size)
        assertTrue("a1 b1" in all && "b1" !in all)
    }

    @Test fun `level goes from silence to loud speech`() {
        assertEquals(0f, level(decibels(ShortArray(100), 100)), 0f)
        assertEquals(0f, level(decibels(ShortArray(0), 0)), 0f)
        assertEquals(1f, level(decibels(ShortArray(100) { Short.MIN_VALUE }, 100)), 0f)
        assertEquals(0.56f, level(decibels(ShortArray(100) { 1036 }, 100)), 0.01f) // -30 dB
    }
}
