package app.farman.nlu

import app.farman.core.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersianCommandParserTest {
    private fun check(cases: List<Case>) {
        val wrong = failures(cases)
        assertTrue("${wrong.size} of ${cases.size} wrong:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun `table is large enough and has no duplicates`() {
        assertTrue(Utterances.all.size >= 200)
        assertEquals(Utterances.all.size, Utterances.all.map { it.text }.toSet().size)
    }

    @Test fun calls() = check(Utterances.calls)
    @Test fun messages() = check(Utterances.messages)
    @Test fun `air conditioner`() = check(Utterances.airConditioner)
    @Test fun devices() = check(Utterances.devices)
    @Test fun alarms() = check(Utterances.alarms)
    @Test fun timers() = check(Utterances.timers)
    @Test fun `day after tomorrow`() = check(Utterances.dayAfterTomorrow)
    @Test fun reminders() = check(Utterances.reminders)
    @Test fun `several people`() = check(Utterances.severalPeople)
    @Test fun `alarm list`() = check(Utterances.alarmList)
    @Test fun `refusals are told from talk`() = check(Utterances.refusals)
    @Test fun phone() = check(Utterances.phone)
    @Test fun `maps and search`() = check(Utterances.mapsAndSearch)
    @Test fun questions() = check(Utterances.questions)
    @Test fun `several commands`() = check(Utterances.several)
    @Test fun `negated, unsupported and plain talk`() = check(Utterances.nothing)
    @Test fun `near misses`() = check(Probes.cases)

    @Test fun `Arabic letters, digits and stray spaces change nothing but the free text`() {
        val parser = PersianCommandParser()
        val rows = Utterances.calls + Utterances.airConditioner + Utterances.questions +
            Utterances.timers.filter { "یادم" !in it.text }
        for (row in rows) {
            val messy = "  " + row.text.replace('ی', 'ي').replace('ک', 'ك').replace(" ", "   ") + " ."
            assertEquals(row.text, parser.parse(row.text).commands, parser.parse(messy).commands)
        }
    }

    /** The whole table again with every verb negated: nothing may be carried out. */
    @Test fun `negated commands never act`() {
        val parser = PersianCommandParser()
        val negated = listOf("بزن" to "نزن", "بگیر" to "نگیر", "بده" to "نده", "بفرست" to "نفرست", "کن" to "نکن", "بذار" to "نذار",
            "بذارش" to "نذارش", "بنداز" to "ننداز", "ببر" to "نبر", "بیار" to "نیار", "بگو" to "نگو", "برو" to "نرو", "ببند" to "نبند")
            .toMap()
        val rows = Utterances.all.filter { it.expected.size == 1 } + Probes.cases.filter { it.expected.size == 1 }
        var tried = 0
        val unnoticed = ArrayList<String>()
        for (row in rows) {
            val words = row.text.split(' ')
            val at = words.indexOfFirst { it.trim('،', ':', '.') in negated }
            if (at < 0) continue
            val text = words.mapIndexed { i, w -> if (i == at) negated.getValue(w.trim('،', ':', '.')) else w }.joinToString(" ")
            tried++
            val got = parser.parse(text).commands
            assertEquals(text, listOf(Command.Unknown(text)), got.map { if (it is Command.Unknown) it.copy(negated = false) else it })
            if (!(got.single() as Command.Unknown).negated) unnoticed += text
        }
        assertTrue(tried > 120)
        assertTrue("${unnoticed.size} of $tried:\n" + unnoticed.joinToString("\n"), unnoticed.size * 15 < tried)
    }

    @Test fun `every listed name can be messaged, alone and together`() {
        for (name in People.firstNames) {
            assertEquals(listOf(sms(name, "سلام خوبی")), PersianCommandParser().parse("به $name پیام بده سلام خوبی").commands)
            assertEquals(
                listOf(sms("مریم", "بیا"), sms(name, "بیا")), PersianCommandParser().parse("به مریم و $name پیام بده بیا").commands,
            )
        }
    }

    @Test fun `odd input neither throws nor hangs`() {
        val parser = PersianCommandParser()
        val words = Utterances.all.flatMap { it.text.split(' ') }.distinct()
        val random = java.util.Random(7)
        val started = System.nanoTime()
        repeat(3000) {
            val text = List(1 + random.nextInt(14)) { words[random.nextInt(words.size)] }.joinToString(" ")
            assertTrue(parser.parse(text).commands.isNotEmpty())
        }
        parser.parse("به علی زنگ بزن و ".repeat(100))
        parser.parse("۹۹۹۹۹۹۹۹۹۹۹۹۹۹۹۹۹۹۹۹ درجه 7:99 + ++5 ::")
        parser.parse("hello turn on the light")
        assertTrue("too slow", System.nanoTime() - started < 30_000_000_000)
    }

    @Test fun `normalized text`() {
        val parsed = PersianCommandParser().parse("كولر رو، روشن‌ كن ۲۲")
        assertEquals("کولر رو روشن کن 22", parsed.normalizedText)
    }
}
