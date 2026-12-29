package app.farman.nlu

import app.farman.core.Command
import org.junit.Assert.assertEquals
import org.junit.Test

/** Mistakes the recogniser really made with reminder and alarm sentences. */
class MisheardTest {
    private fun parse(text: String) = PersianCommandParser().parse(text).commands

    @Test fun `a doubled o'clock is one`() {
        assertEquals(remind("برم دکتر", 1, 17), parse("یادم بنداز فردا ساعت ساعت پنج عصر برم دکتر.").single())
        assertEquals(remind("برم دکتر", 2, 17), parse("یادم بنداز پس فردا ساعت ساعت پنج عصر برم دکتر.").single())
        assertEquals(alarm(7, 0), parse("ساعت ساعت هفت صبح بیدارم کن.").single())
    }

    /** "پس فردا" was heard as "از فردا": neither tomorrow nor every day may be assumed. */
    @Test fun `from tomorrow is not tomorrow`() {
        for (text in listOf(
            "از فردا ساعت هفت صبح بیدارم کن.", "از فردا ساعت پنج یادم بنداز برم دکتر", "یادم بنداز از فردا ساعت پنج برم دکتر",
        )) assertEquals(text, listOf(Command.Unknown(text)), parse(text))
    }
}
