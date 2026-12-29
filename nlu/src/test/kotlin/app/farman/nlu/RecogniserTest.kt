package app.farman.nlu

import app.farman.core.Channel
import app.farman.core.Command
import app.farman.core.LevelChange
import app.farman.core.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the real recogniser wrote (see the header of transcripts.tsv, a copy of the one in the speech module), through the
 * parser and, for people, through the name matcher.
 */
class RecogniserTest {
    private val contacts = listOf("علی رضایی", "مریم", "حسین کریمی", "شهرام گودرزوند", "آرتین خلعتبری", "مامان")

    private val expected = mapOf(
        "call_ali" to call("علی رضایی"),
        "call_mom" to call("مامان"),
        "call_rare" to call("شهرام گودرزوند"),
        "call_rare2" to call("آرتین خلعتبری"),
        "sms_maryam" to sms("مریم", "دیر می‌رسم"),
        "tg_hossein" to telegram("حسین کریمی", "جلسه فردا ساعت ده برگزار میشه"),
        "dial" to dial("09123456789"),
        "ac_on" to ac(power = true),
        "ac_22" to ac(temp = 22),
        "ac_bedroom_off" to ac(power = false, room = "اتاق خواب"),
        "alarm_730" to alarm(7, 30),
        "timer_10" to timer(600),
        "torch_on" to torch(true),
        "open_telegram" to app("تلگرام"),
        "open_instagram" to app("اینستاگرام"),
        "open_whatsapp" to app("واتساپ"),
        "volume_50" to vol(LevelChange.Percent(50)),
        "navigate" to nav("میدان آزادی"),
    )

    /** Too damaged to act on; Unknown is the right answer. */
    private val lost = setOf(
        "حسین کریمی تو تلگرام بگو جلسه فردا ساعت ۱۰ برگزار میشه.",
        "با شماره صفر نه ۱۱۲، ۳۴۵، ۶۷، ۸۰ و نه تماس بگیر.",
        "با شماره صفر - ۳۴۵، ۶۷ ۸۰ و نه تماس بگیر.",
    )

    @Test fun `every transcript does what was said`() {
        val lines = checkNotNull(javaClass.getResource("/transcripts.tsv")).readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.drop(1)
        val wrong = ArrayList<String>()
        var total = 0
        for (line in lines) {
            val columns = line.split('\t')
            val want = expected.getValue(columns[0].substringBeforeLast('_'))
            for (text in columns.drop(1)) {
                total++
                val got = PersianCommandParser().parse(text).commands
                val right = if (text in lost) got == listOf(Command.Unknown(text)) else got.size == 1 && same(got[0], want)
                if (!right) wrong += "«$text»\n    want $want\n    got  $got"
            }
        }
        assertTrue(total > 200)
        assertTrue("${wrong.size} of $total wrong:\n" + wrong.distinct().joinToString("\n"), wrong.isEmpty())
    }

    private fun same(got: Command, want: Command): Boolean = when {
        got is Command.Call && want is Command.Call -> person(got.who) == person(want.who)
        got is Command.SendMessage && want is Command.SendMessage ->
            person(got.who) == person(want.who) && got.channel == want.channel &&
                // The text may be misheard, but the full stop is the recogniser's own.
                got.body.orEmpty().split(' ').size == want.body.orEmpty().split(' ').size && !got.body.orEmpty().endsWith(".")
        else -> got == want
    }

    private fun person(who: Recipient): String? = when (who) {
        is Recipient.Number -> who.digits
        is Recipient.Name -> NameMatcher().rank(who.query, contacts).firstOrNull()?.name
    }

    @Test fun `the full stop goes, other endings stay`() {
        fun body(text: String) = (PersianCommandParser().parse(text).commands.single() as Command.SendMessage).body
        assertEquals("رسیدم", body("به علی بگو رسیدم."))
        assertEquals("کجایی؟", body("به علی بگو کجایی؟"))
        assertEquals("تولدت مبارک!", body("به علی بگو تولدت مبارک!"))
        assertEquals("نمی‌دونم...", body("به علی بگو نمی‌دونم..."))
        assertEquals(Channel.SMS, (PersianCommandParser().parse("به علی پیام بده.").commands.single() as Command.SendMessage).channel)
    }
}
