package app.farman.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class EndOfSpeechTest {
    private fun check(pause: Float, vararg texts: String) {
        for (text in texts) for (end in listOf("", ".", "؟", "...")) assertEquals("$text$end", pause, pauseAfter(text + end), 0f)
    }

    @Test fun `a whole command that is likely the last ends soon`() = check(
        Pause.DONE,
        "به علی رضایی زنگ بزن", "با شماره ۰۹۱۲۳۴۵۶۷۸۹ تماس بگیر", "تلگرام رو باز کن", "مسیر میدان آزادی رو نشون بده", "ساعت چنده",
        // the second of two
        "کولر رو روشن کن و چراغ رو خاموش کن", "کولر رو روشن کن و بذار روی ۲۲ درجه",
    )

    @Test fun `a whole command that another may follow waits a little longer`() = check(
        Pause.NEXT,
        "کولر رو روشن کن", "چراغ آشپزخونه رو خاموش کن", "کولر رو بذار روی ۲۲ درجه", "کولر رو بذار روی بیست و دو درجه",
        "یه تایمر ده دقیقه‌ای بذار", "ساعت هفت و نیم صبح بیدارم کن", "صدا رو زیاد کن", "آهنگ بعدی رو پخش كن",
    )

    @Test fun `a sentence that cannot end here waits longest`() = check(
        Pause.OPEN,
        "به", "به مریم بگو", "به مریم پیامک بده که", "کولر رو", "کولر رو بذار روی", "ساعت هفت و", "زنگ بزن به", "یه",
        "کولر رو روشن کن و", "منو ببر به",
    )

    @Test fun `what may go on waits as usual`() = check(
        Pause.USUAL,
        // the verb came first
        "زنگ بزن", "یه زنگ بزن", "زنگ بزن به مامان", "بیدارم کن", "فردا بیدارم کن", "یه تایمر بذار", "باز کن", "باز کن گالری رو",
        // half a name or number
        "با شهرام", "با شماره صفر نهصد و دوازده", "ساعت هفت", "کولر",
        "بله", "نه", "",
    )

    @Test fun `messages get time to think, whatever they say`() = check(
        Pause.MESSAGE,
        "به مریم بگو کولر رو روشن کن", "به علی پیام بده به من زنگ بزن", "تو واتساپ به زهرا بنویس در رو باز کن",
        "به مریم پیامک بده", "به مریم پیامک بده که دیر می‌رسم",
    )

    @Test fun `reminders and searches never end early`() = check(
        Pause.USUAL,
        "یادم بنداز چراغ رو خاموش کن", "تو گوگل سرچ کن",
        // "بگو" misheard
        "به مریم بگه در رو باز کن",
    )

    @Test fun `among others a message gets much more time than a command`() {
        assertEquals(Pause.NEXT + Pause.OTHERS, pauseAmongOthers("کولر رو روشن کن", false), 0f)
        for (text in listOf("به مریم بگو دیر می‌رسم", "یادم بنداز نون بخرم")) assertEquals(Pause.OTHERS_TEXT, pauseAmongOthers(text, false), 0f)
        assertEquals(Pause.OTHERS_TEXT, pauseAmongOthers("کولر رو روشن کن", true), 0f)
    }

    private fun before(text: String, seconds: Float, now: Float) =
        commandBeforeTalk(text.split(' ').mapIndexed { i, w -> Word(w, i * seconds) }, now)?.joined()

    @Test fun `talk after a whole command is left out once it has gone on for long`() {
        val talk = "کولر رو روشن کن. دیروز با بچه‌ها رفتیم پارک و هوا خیلی خوب بود"
        assertEquals("کولر رو روشن کن.", before(talk, 0.4f, 4 * 0.4f + 5.1f))
        assertEquals(null, before(talk, 0.4f, 4 * 0.4f + 4.9f))
    }

    @Test fun `a command called off is not carried out by leaving that out`() {
        for (more in listOf("نه بابا هوا خوبه امروز", "وای پشیمون شدم هوا خوبه", "اصلا ولش هوا خوبه", "نمی خواد هوا خوبه")) {
            assertEquals(null, before("کولر رو روشن کن $more", 0.4f, 60f))
        }
        // "no" later in other people's talk is not about the command
        fun words(text: String) = text.split(' ').map { Word(it, 0f) }
        assertEquals(false, takesBack(words("دیروز گفت نه هوا خوبه")))
        assertEquals(true, takesBack(words("نه، هوا خوبه")))
    }

    @Test fun `a second command is never taken for talk`() {
        for (more in listOf("و به علی رضایی بگو دیر می‌رسم خونه", "بعد هم چراغ رو خاموش", "با شماره صفر نهصد و دوازده", "و یادم بنداز نون بخرم")) {
            assertEquals(null, before("کولر رو روشن کن $more", 0.4f, 60f))
        }
        assertEquals(null, before("به مریم بگو کولر رو روشن کن من دارم میام خونه", 0.4f, 60f))
        assertEquals(null, before("کولر رو روشن کن", 0.4f, 60f))
        assertEquals(null, before("دیروز با بچه‌ها رفتیم پارک و هوا خوب بود", 0.4f, 60f))
    }
}
