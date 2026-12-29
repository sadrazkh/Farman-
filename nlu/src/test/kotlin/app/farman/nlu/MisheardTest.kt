package app.farman.nlu

import app.farman.core.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Mistakes the recogniser really made with reminder and alarm sentences. */
class MisheardTest {
    private fun parse(text: String) = PersianCommandParser().parse(text).commands

    @Test fun `a doubled o'clock is one`() {
        assertEquals(remind("برم دکتر", 1, 17), parse("یادم بنداز فردا ساعت ساعت پنج عصر برم دکتر.").single())
        assertEquals(remind("برم دکتر", 2, 17), parse("یادم بنداز پس فردا ساعت ساعت پنج عصر برم دکتر.").single())
        assertEquals(alarm(7, 0), parse("ساعت ساعت هفت صبح بیدارم کن.").single())
    }

    /** "پس فردا" was heard as "از فردا", which can also be meant: the user is asked and nothing is set before that. */
    @Test fun `from tomorrow is asked about`() {
        fun readings(text: String) = (parse(text).single() as Command.Unclear).options.associate { it.label to it.command }
        assertEquals(
            mapOf("یک بار پس‌فردا" to alarm(7, 0, dayOffset = 2), "هر روز" to alarm(7, 0, 1, 2, 3, 4, 5, 6, 7, dayOffset = 1)),
            readings("از فردا ساعت هفت صبح بیدارم کن."),
        )
        for (text in listOf(
            "از فردا ساعت پنج یادم بنداز برم دکتر", "یادم بنداز از فردا ساعت پنج برم دکتر", "یادم بنداز برم دکتر از فردا ساعت پنج",
        )) assertEquals(
            text,
            mapOf(
                "یک بار پس‌فردا" to remind("برم دکتر", 2, 17),
                "هر روز" to alarm(17, 0, 1, 2, 3, 4, 5, 6, 7, label = "برم دکتر", dayOffset = 1),
            ),
            readings(text),
        )
        for (option in readings("از فردا ساعت هفت صبح بیدارم کن.").keys) assertFalse("فردا" in option.split(' '))
    }

    @Test fun `from tomorrow with every day said is clear`() {
        for (text in listOf(
            "از فردا هر روز ساعت هفت بیدارم کن", "هر روز از فردا ساعت هفت بیدارم کن", "از فردا به بعد ساعت هفت بیدارم کن",
        )) assertEquals(text, alarm(7, 0, 1, 2, 3, 4, 5, 6, 7, dayOffset = 1), parse(text).single())
    }

    @Test fun `other beginnings and ends stay unknown`() {
        for (text in listOf(
            "بعد از فردا ساعت هفت بیدارم کن", "از فردا تا جمعه ساعت هفت بیدارم کن", "از پس‌فردا ساعت هفت بیدارم کن", "از فردا بیدارم کن",
            "از شنبه ساعت هفت بیدارم کن", "از فردا رژیم می‌گیرم", "از فردا شنبه ساعت هفت بیدارم کن",
        )) assertEquals(text, listOf(Command.Unknown(text)), parse(text))
        assertEquals(listOf(Command.Unknown("از فردا ساعت هفت بیدارم نکن", true)), parse("از فردا ساعت هفت بیدارم نکن"))
    }
}
