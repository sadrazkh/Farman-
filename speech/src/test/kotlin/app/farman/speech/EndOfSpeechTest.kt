package app.farman.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class EndOfSpeechTest {
    private fun check(pause: Float, vararg texts: String) {
        for (text in texts) for (end in listOf("", ".", "؟", "...")) assertEquals("$text$end", pause, pauseAfter(text + end), 0f)
    }

    @Test fun `a whole command ends soon`() = check(
        Pause.DONE,
        "کولر رو روشن کن", "چراغ آشپزخونه رو خاموش کن", "کولر رو بذار روی ۲۲ درجه", "کولر رو بذار روی بیست و دو درجه",
        "به علی رضایی زنگ بزن", "با شماره ۰۹۱۲۳۴۵۶۷۸۹ تماس بگیر", "تلگرام رو باز کن", "مسیر میدان آزادی رو نشون بده",
        "یه تایمر ده دقیقه‌ای بذار", "ساعت هفت و نیم صبح بیدارم کن", "صدا رو زیاد کن", "ساعت چنده", "آهنگ بعدی رو پخش كن",
        "کولر رو روشن کن و چراغ رو خاموش کن",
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
}
