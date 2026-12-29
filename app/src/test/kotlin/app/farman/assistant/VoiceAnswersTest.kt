package app.farman.assistant

import app.farman.core.Command
import app.farman.core.Option
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAnswersTest {
    private fun options(vararg labels: String) = labels.map { Option(it, null, Command.TakePhoto) }

    @Test fun agreement() {
        for (text in listOf("آره", "اره", "بله", "بله.", "آره!", "آره، بفرست.", "بفرست", "بفرستش", "آره بفرست", "تأیید", "باشه", "بله لطفا",
            "زنگ بزن", "تماس بگیر", "انجام بده", "تایید می‌کنم", "آره همین الان بفرست", "اوکی"))
            assertEquals(text, true, VoiceAnswers.yesNo(text))
    }

    @Test fun refusal() {
        for (text in listOf("نه", "نه.", "نخیر", "لغو", "لغو کن", "بیخیال", "بی‌خیال", "بی خیال", "نفرست", "نه نفرست", "کنسل",
            "نه، بله", "بله نه", "نمی‌خوام", "نمی خوام", "زنگ نزن", "صبر کن", "آره ولی نه"))
            assertEquals(text, false, VoiceAnswers.yesNo(text))
    }

    @Test fun anythingElseIsUnclear() {
        for (text in listOf("", " ", "سلام", "آره ولی به حسن بفرست", "بفرست به مریم", "علی", "کن", "لطفا"))
            assertNull(text, VoiceAnswers.yesNo(text))
    }

    @Test fun cancelOnlyAsAWholeUtterance() {
        for (text in listOf("لغو", "لغو کن", "بیخیال", "بی خیال", "ولش کن", "کنسلش کن")) assertTrue(text, VoiceAnswers.isCancel(text))
        for (text in listOf("نه", "بیخیال علی شو", "جلسه لغو شد", "ولش کن بیا خونه")) assertFalse(text, VoiceAnswers.isCancel(text))
    }

    @Test fun oneFinalFullStopIsRemoved() {
        assertEquals("دیر می‌رسم", VoiceAnswers.withoutFullStop("دیر می‌رسم. "))
        assertEquals("صبر کن...", VoiceAnswers.withoutFullStop("صبر کن..."))
        assertEquals("کجایی؟", VoiceAnswers.withoutFullStop("کجایی؟"))
    }

    @Test fun picksByNameOrPosition() {
        val people = options("علی رضایی", "علی محمدی", "علی رضا کریمی")
        assertEquals(1, VoiceAnswers.pick("محمدی.", people))
        assertEquals(0, VoiceAnswers.pick("علی رضایی", people))
        assertEquals(0, VoiceAnswers.pick("اولی", people))
        assertEquals(1, VoiceAnswers.pick("شماره دو", people))
        assertEquals(2, VoiceAnswers.pick("۳", people))
        assertEquals(2, VoiceAnswers.pick("آخری", people))
        assertEquals(VoiceAnswers.NONE, VoiceAnswers.pick("هیچکدوم نه", people))
        assertNull(VoiceAnswers.pick("علی", people))
        assertNull(VoiceAnswers.pick("پنجمی", people))
        assertNull(VoiceAnswers.pick("حسن", people))
        assertNull(VoiceAnswers.pick("", people))
    }

    @Test fun singleSuggestionTakesYesOrNo() {
        val one = options("چراغ هال")
        assertEquals(0, VoiceAnswers.pick("آره", one))
        assertEquals(VoiceAnswers.NONE, VoiceAnswers.pick("نه", one))
        assertNull(VoiceAnswers.pick("چی گفتی", one))
        assertNull(VoiceAnswers.pick("آره", options("چراغ هال", "چراغ اتاق")))
    }

    @Test fun onceOrEveryDay() {
        val days = options("یک بار پس‌فردا", "هر روز")
        for (once in listOf("پس فردا", "پس‌فردا.", "پسفردا", "یه بار", "یک بار", "یه‌بار", "فقط یه بار", "فقط پس فردا", "بله یک بار پس فردا")) {
            assertEquals(once, 0, VoiceAnswers.pick(once, days))
        }
        for (daily in listOf("هر روز", "هرروز.", "هر‌روز", "فقط هر روز", "آره هرروز")) {
            assertEquals(daily, 1, VoiceAnswers.pick(daily, days))
        }
        for (unclear in listOf("فردا", "از فردا", "فقط", "بله", "روز بار")) assertNull(unclear, VoiceAnswers.pick(unclear, days))
    }

    @Test fun agreementTogetherWithTheChoice() {
        val weekly = options("هر هفته")
        for (yes in listOf("بله", "بله هر هفته", "هر هفته", "آره، هرهفته.")) assertEquals(yes, 0, VoiceAnswers.pick(yes, weekly))
        for (no in listOf("نه", "نه هر هفته")) assertEquals(no, VoiceAnswers.NONE, VoiceAnswers.pick(no, weekly))
        assertNull(VoiceAnswers.pick("بله هر روز", weekly))
        // More than one fits, so the agreement decides nothing.
        assertNull(VoiceAnswers.pick("بله علی", options("علی رضایی", "علی محمدی")))
    }

    @Test fun picksByDetail() {
        val numbers = listOf(Option("علی", "موبایل", Command.TakePhoto), Option("علی", "خانه", Command.TakePhoto))
        assertEquals(1, VoiceAnswers.pick("خانه", numbers))
        assertNull(VoiceAnswers.pick("علی", numbers))
    }
}
