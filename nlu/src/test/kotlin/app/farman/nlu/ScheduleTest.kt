package app.farman.nlu

import app.farman.core.Command
import app.farman.core.Day
import app.farman.core.Week
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Days beyond the day after tomorrow, times at the end of the sentence, and what is asked when something is open. */
class ScheduleTest {
    private fun parse(text: String) = PersianCommandParser().parse(text).commands
    private fun one(text: String) = parse(text).single()
    private fun asks(text: String) = one(text) as? Command.Incomplete ?: error("«$text» is ${one(text)}")
    private fun answer(text: String, said: String) = asks(text).complete(said)
    private fun unclear(command: Command) =
        (command as? Command.Unclear ?: error("not unclear: $command")).options.associate { it.label to it.command }

    private fun check(vararg cases: Case) {
        val wrong = failures(cases.toList())
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    private fun on(text: String, day: Day, h: Int? = null) = Command.Remind(text, null, h, h?.let { 0 }, day)
    private fun date(day: Int, month: Int, year: Int? = null, weekday: Int? = null) = Day.Jalali(day, month, year, weekday)
    private val nextWeek = Week.NEXT_WEEK

    @Test fun `a part of the day needs an hour`() {
        val text = "فردا صبح یادم بنداز به علی زنگ بزنم"
        assertEquals("فردا صبح چه ساعتی؟ اگر ساعتش مهم نیست، بگویید «تمام روز».", asks(text).prompt)
        for (said in listOf("هفت", "ساعت ۷", "ساعت هفت صبح.", "فردا ساعت هفت")) {
            assertEquals(said, remind("به علی زنگ بزنم", 1, 7), answer(text, said))
        }
        assertEquals(remind("به علی زنگ بزنم", 1, 9), answer(text, "ساعت نه"))
        for (said in listOf("تمام روز", "فرقی نداره", "نمی‌دونم", "ساعتش مهم نیست")) {
            assertEquals(said, remind("به علی زنگ بزنم (صبح)", 1), answer(text, said))
        }
        // Contradictions, other days, "no" and noise are asked again; nothing is guessed.
        for (said in listOf("هفت شب", "۱۹", "پس‌فردا ساعت هفت", "نه", "سلام", "", "ساعت بیست و پنج", "هفت تا نون")) {
            val again = answer(text, said) as? Command.Incomplete ?: error("$said: ${answer(text, said)}")
            assertEquals(said, remind("به علی زنگ بزنم", 1, 7), again.complete("هفت"))
        }
        assertEquals(Command.Unknown("لغو", negated = true), answer(text, "لغو"))
        assertEquals(remind("برم آتلیه", 1, 16), answer("یادم بنداز فردا بعد از ظهر برم آتلیه.", "چهار"))
        assertEquals(remind("دو بسته شیر بخرم", 1, 8), answer("یادم بنداز فردا صبح دو بسته شیر بخرم", "هشت"))
        assertEquals(remind("قرص بخورم", null, 22), answer("امشب یادم بنداز قرص بخورم", "ده"))
        assertEquals(remind("قرصمو بخورم", null, 21), answer("یادم بنداز قرصمو بخورم شب", "نه شب"))
        assertEquals(on("برم مهمونی", Day.Weekday(6), 20), answer("یادم بنداز جمعه شب برم مهمونی", "هشت"))
        assertEquals("جمعه شب چه ساعتی؟ اگر ساعتش مهم نیست، بگویید «تمام روز».", asks("یادم بنداز جمعه شب برم مهمونی").prompt)
    }

    @Test fun `a repeated reminder needs an hour`() {
        assertEquals("هر روز چه ساعتی؟", asks("یادم بنداز هر روز قرص بخورم").prompt)
        assertEquals(
            alarm(8, 0, 1, 2, 3, 4, 5, 6, 7, label = "قرص بخورم"), answer("یادم بنداز هر روز قرص بخورم", "هشت صبح"),
        )
        assertEquals(alarm(10, 0, 6, label = "برم سر خاک"), answer("یادم بنداز هر جمعه برم سر خاک", "ده"))
        assertTrue(answer("یادم بنداز هر جمعه برم سر خاک", "تمام روز") is Command.Incomplete)
    }

    @Test fun `day or time at the end`() = check(
        "یادم بنداز برم دکتر فردا ساعت پنج عصر" gives remind("برم دکتر", 1, 17),
        "یادم بنداز برم دکتر فردا" gives remind("برم دکتر", 1),
        "یادم بنداز فردا برم دکتر ساعت پنج عصر" gives remind("برم دکتر", 1, 17),
        "فردا یادم بنداز برم دکتر ساعت پنج." gives remind("برم دکتر", 1, 17),
        "یادم بنداز قرصمو بخورم ساعت نه شب" gives remind("قرصمو بخورم", null, 21),
        "یادم بنداز به علی زنگ بزنم فردا" gives remind("به علی زنگ بزنم", 1),
        "یادم بنداز زنگ بزنم به علی فردا ساعت ده" gives remind("زنگ بزنم به علی", 1, 10),
        "یادم بنداز نون بخرم سر ساعت پنج" gives remind("نون بخرم", null, 17),
        "یادم بنداز مامان رو ببرم دکتر فردا ساعت پنج" gives remind("مامان رو ببرم دکتر", 1, 17),
        "یادم بنداز قرصمو بخورم نیم ساعت دیگه" gives timer(1800, "قرصمو بخورم"),
        "یادم بنداز قرصم رو بخورم هر روز ساعت هشت صبح" gives alarm(8, 0, 1, 2, 3, 4, 5, 6, 7, label = "قرصم رو بخورم"),
        "یادم بنداز برم دکتر پانزدهم بهمن ساعت پنج" gives on("برم دکتر", date(15, 11), 17),
        "بیدارم کن ساعت هفت" gives alarm(7, 0),
        "بیدارم کن فردا ساعت هفت" gives alarm(7, 0, dayOffset = 1),
        *unknown(
            "یادم بنداز قسط رو بدم تا فردا", "یادم بنداز زنگ بزنم به علی قبل از فردا", "یادم بنداز برم بانک فردا یا پس‌فردا",
            "یادم بنداز برم بانک دو سه روز دیگه", "یادم بنداز برم بانک حدود ساعت پنج", "یادم بنداز برم بانک ساعت پنج ساعت شش",
            "یادم بنداز ساعت ۵ نون بخرم فردا", "یادم بنداز قرصمو جمعه بخورم",
        ).toTypedArray(),
    )

    @Test fun `a time that may belong to the text is asked about`() {
        fun readings(text: String) = unclear(one(text)).values.toList()
        assertEquals(listOf("زمان یادآوری", "جزو متن"), unclear(one("یادم بنداز به علی بگم بیاد ساعت ۵")).keys.toList())
        assertEquals(
            listOf(remind("به علی بگم بیاد", null, 17), remind("به علی بگم بیاد ساعت ۵")), readings("یادم بنداز به علی بگم بیاد ساعت ۵"),
        )
        assertEquals(
            listOf(remind("بلیط بگیرم", 1), remind("بلیط بگیرم برای فردا")), readings("یادم بنداز بلیط بگیرم برای فردا"),
        )
        assertEquals(
            listOf(remind("وقت دکتر بگیرم", 1, 17), remind("وقت دکتر بگیرم فردا ساعت پنج")),
            readings("یادم بنداز وقت دکتر بگیرم فردا ساعت پنج"),
        )
        assertEquals(listOf(remind("جلسه", 1, 17), remind("جلسه فردا ساعت پنج")), readings("یادم بنداز جلسه فردا ساعت پنج"))
    }

    /** "پنجه" is when the meeting is, not when to remind. */
    @Test fun `a time inside the text is not the reminder's`() {
        val text = "یادم بنداز بگم جلسه ساعت پنجه"
        assertEquals("کی یادتان بیندازم؟ روز یا ساعت را بگویید.", asks(text).prompt)
        assertEquals(remind("بگم جلسه ساعت پنجه", 1, 16), answer(text, "فردا ساعت چهار"))
        assertEquals(timer(600, "بگم جلسه ساعت پنجه"), answer(text, "ده دقیقه دیگه"))
        assertTrue(answer(text, "سلام") is Command.Incomplete)
        assertEquals(remind("به علی بگم ساعت ۵ بیاد", 1), answer("یادم بنداز به علی بگم ساعت ۵ بیاد", "فردا"))
    }

    @Test fun `dates of the Iranian calendar`() = check(
        "یادم بنداز ۱۵ دی برم دکتر" gives on("برم دکتر", date(15, 10)),
        "یادم بنداز پانزدهم بهمن ساعت ۵ عصر برم دکتر" gives on("برم دکتر", date(15, 11), 17),
        "بیست و پنجم اسفند یادم بنداز بلیط بگیرم" gives on("بلیط بگیرم", date(25, 12)),
        "یادم بنداز سی‌ام آذر برم بانک" gives on("برم بانک", date(30, 9)),
        "یادم بنداز سی و یکم مرداد برم بانک" gives on("برم بانک", date(31, 5)),
        "یادم بنداز اول دی ماه قسط بدم" gives on("قسط بدم", date(1, 10)),
        "یادم بنداز ۱۵ دی ۱۴۰۶ برم بانک" gives on("برم بانک", date(15, 10, 1406)),
        "یادم بنداز چهارشنبه ۱۶ دی ساعت ۵ برم بانک" gives on("برم بانک", date(16, 10, weekday = 4), 17),
        "یادم بنداز ساعت ۵ ۱۲ دی برم بانک" gives on("برم بانک", date(12, 10), 17),
        "یادم بنداز ۲۵ آبان تولد مهساست" gives on("تولد مهساست", date(25, 8)),
        "۱۵ام دی ساعت هفت صبح بیدارم کن" gives Command.SetAlarm(7, 0, day = date(15, 10)),
        "برای قرصم پانزدهم دی ساعت هفت آلارم بذار" gives Command.SetAlarm(7, 0, "قرصم", day = date(15, 10)),
        "یادم بنداز به بهمن زنگ بزنم" gives remind("به بهمن زنگ بزنم"),
        *unknown(
            "یادم بنداز سی و یکم مهر برم بانک", "یادم بنداز ۳۲ خرداد برم بانک", "یادم بنداز ۱۵ دی سال بعد برم بانک",
            "یادم بنداز ۱۵ دی تا ۲۰ دی برم سفر", "یادم بنداز فردا ۱۵ دی برم بانک", "یادم بنداز پانزدهم برم بانک",
            "یادم بنداز یه مهر بخرم", "ساعت پنج و ۱۵ دی بیدارم کن", "ماه بعد یادم بنداز قسط بدم", "۱۵ دی بیدارم کن",
        ).toTypedArray(),
    )

    @Test fun `days ahead`() = check(
        "سه روز دیگه ساعت ۵ یادم بنداز برم بانک" gives remind("برم بانک", 3, 17),
        "یادم بنداز سه روز بعد برم دکتر" gives remind("برم دکتر", 3),
        "دو روز دیگه یادم بنداز کتابا رو پس بدم" gives remind("کتابا رو پس بدم", 2),
        "یه هفته دیگه یادم بنداز برم دکتر" gives remind("برم دکتر", 7),
        "یادم بنداز سه هفته دیگه چکاپ برم" gives remind("چکاپ برم", 21),
        "سه روز دیگه ساعت نه شب بیدارم کن" gives alarm(21, 0, dayOffset = 3),
        *unknown(
            "یادم بنداز سه روز بعد عمل برم دکتر", "یادم بنداز سه روز بعد از عید برم دکتر", "سه روز قبل ساعت هفت بیدارم کن",
            "یادم بنداز یه روز دیگه برم دکتر", "سه روز دیگه ساعت دوازده شب بیدارم کن", "سه روز دیگه بیدارم کن",
        ).toTypedArray(),
    )

    @Test fun `days of the week`() = check(
        "یادم بنداز جمعه برم دکتر" gives on("برم دکتر", Day.Weekday(6)),
        "یادم بنداز پنج‌شنبه ساعت ۸ قرص بخورم" gives on("قرص بخورم", Day.Weekday(5), 8),
        "دوشنبه ساعت ده یادم بنداز نوبت دکتر دارم" gives on("نوبت دکتر دارم", Day.Weekday(2), 10),
        "یادم بنداز شنبهٔ بعد برم دکتر" gives on("برم دکتر", Day.Weekday(7, Week.NEXT)),
        "یادم بنداز شنبه بعدی ساعت ۵ برم دکتر" gives on("برم دکتر", Day.Weekday(7, Week.NEXT), 17),
        "یادم بنداز شنبهٔ هفتهٔ بعد برم دکتر" gives on("برم دکتر", Day.Weekday(7, nextWeek)),
        "یادم بنداز هفتهٔ بعد شنبه ساعت ۵ برم دکتر" gives on("برم دکتر", Day.Weekday(7, nextWeek), 17),
        *unknown(
            "یادم بنداز شنبه بعد ناهار قرص بخورم", "یادم بنداز هفتهٔ بعد از عید برم دکتر", "فردا شنبه ساعت هفت بیدارم کن",
            "شنبه ساعت دو شب بیدارم کن",
        ).toTypedArray(),
    )

    @Test fun `next week is asked for its day`() {
        val text = "یادم بنداز هفتهٔ بعد برم دکتر"
        assertEquals("کدام روز هفتهٔ بعد؟", asks(text).prompt)
        assertEquals(on("برم دکتر", Day.Weekday(7, nextWeek)), answer(text, "شنبه"))
        assertEquals(on("برم دکتر", Day.Weekday(3, nextWeek), 17), answer(text, "سه‌شنبه ساعت پنج"))
        assertEquals(on("برم دکتر", Day.Weekday(7, nextWeek), 17), answer("یادم بنداز ساعت ۵ هفته بعد برم دکتر", "شنبه."))
        assertEquals(Command.SetAlarm(7, 0, day = Day.Weekday(1, nextWeek)), answer("هفتهٔ بعد ساعت هفت بیدارم کن", "یکشنبه"))
        for (said in listOf("فردا", "شنبه و یکشنبه", "شنبه‌ها", "فرقی نداره", "نه", "پنج")) {
            assertTrue(said, answer(text, said) is Command.Incomplete)
        }
    }

    @Test fun `one day of the week is one alarm`() {
        check(
            "شنبه ساعت هفت بیدارم کن" gives Command.SetAlarm(7, 0, day = Day.Weekday(7)),
            "این شنبه ساعت هفت بیدارم کن" gives Command.SetAlarm(7, 0, day = Day.Weekday(7)),
            "سه‌شنبه ساعت نه صبح آلارم بذار" gives Command.SetAlarm(9, 0, day = Day.Weekday(3)),
            "شنبهٔ بعد ساعت هفت بیدارم کن" gives Command.SetAlarm(7, 0, day = Day.Weekday(7, Week.NEXT)),
            "شنبه‌ها ساعت هفت بیدارم کن" gives alarm(7, 0, 7),
            "هر شنبه ساعت هفت بیدارم کن" gives alarm(7, 0, 7),
            "شنبه و دوشنبه هر هفته ساعت هفت بیدارم کن" gives alarm(7, 0, 7, 2),
        )
        for ((text, days) in mapOf(
            "شنبه و دوشنبه ساعت هفت بیدارم کن" to intArrayOf(7, 2), "آخر هفته ساعت هفت بیدارم کن" to intArrayOf(5, 6),
            "از شنبه تا چهارشنبه ساعت هفت بیدارم کن" to intArrayOf(7, 1, 2, 3, 4),
        )) assertEquals(text, mapOf("هر هفته" to alarm(7, 0, *days)), unclear(one(text)))
    }

    @Test fun `a command behind a reminder is now or part of it`() {
        fun second(text: String): Map<String, Command> = parse(text).let { assertEquals(text, 2, it.size); unclear(it[1]) }
        val text = "یادم بنداز فردا ساعت پنج قرص بخورم و کولر رو خاموش کن"
        assertEquals(remind("قرص بخورم", 1, 17), parse(text)[0])
        assertEquals(mapOf("همین حالا" to ac(power = false), "بعداً یادم بنداز" to remind("کولر رو خاموش کن", 1, 17)), second(text))
        assertEquals(
            listOf(ac(power = true, temp = 22), remind("کولر رو روشن کن و بذار رو ۲۲")),
            second("یادم بنداز قرص بخورم و کولر رو روشن کن و بذار رو ۲۲").values.toList(),
        )
        assertEquals(
            listOf(ac(power = false), timer(600, "کولر رو خاموش کن")),
            second("ده دقیقه دیگه یادم بنداز قرص بخورم و کولر رو خاموش کن").values.toList(),
        )
        assertEquals(
            listOf(call("علی"), remind("به علی زنگ بزن", null, 17)),
            second("ساعت پنج یادم بنداز قرص بخورم و به علی زنگ بزن").values.toList(),
        )
        assertEquals(ac(power = false), second("یادم بنداز بگم جلسه ساعت پنجه و کولر رو خاموش کن").values.first())
        check(*unknown("یادم بنداز قرص بخورم و کولر رو خاموش کن و چراغ رو خاموش کن").toTypedArray())
    }

    @Test fun `separate commands stay separate`() = check(
        "کولر رو خاموش کن و یادم بنداز فردا قرص بخورم" gives listOf(ac(power = false), remind("قرص بخورم", 1)),
        "یادم بنداز قرص بخورم و الان کولر رو خاموش کن" gives listOf(remind("قرص بخورم"), ac(power = false)),
        "یادم بنداز قرص بخورم و ساعت هفت بیدارم کن" gives listOf(remind("قرص بخورم"), alarm(7, 0)),
        "یادم بنداز قرص بخورم و ساعت چنده" gives listOf(remind("قرص بخورم"), ask(app.farman.core.Question.TIME)),
        "یادم بنداز قرص بخورم و یادم بنداز فردا نون بخرم" gives listOf(remind("قرص بخورم"), remind("نون بخرم", 1)),
        "فردا ساعت پنج جلسه رو یادم بنداز و کولر رو خاموش کن" gives listOf(remind("جلسه", 1, 17), ac(power = false)),
        "ساعت هفت بیدارم کن و کولر رو خاموش کن" gives listOf(alarm(7, 0), ac(power = false)),
        "یادم بنداز قرص بخورم و کولر رو خاموش کنم" gives remind("قرص بخورم و کولر رو خاموش کنم"),
    )

    @Test fun `nothing is asked when it was refused`() = check(
        *negated(
            "فردا صبح یادم ننداز به علی زنگ بزنم", "شنبه ساعت هفت بیدارم نکن", "۱۵ دی ساعت هفت بیدارم نکن",
            "یادم ننداز برم دکتر فردا ساعت پنج عصر", "هفتهٔ بعد ساعت هفت بیدارم نکن",
        ).toTypedArray(),
    )
}
