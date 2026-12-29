package app.farman.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersianTextTest {
    @Test fun `letters, diacritics, digits and spacing`() {
        assertEquals("علی یکی خانه", PersianText.normalize("علي يكي خانة"))
        assertEquals("می خوام", PersianText.normalize("می‌خوام"))
        assertEquals("لطفا سلام", PersianText.normalize("  لُطفاً،   سَلام! "))
        assertEquals("09123 456", PersianText.normalize("۰۹۱۲۳ ٤٥٦"))
        assertEquals("سلام", PersianText.normalize("ســـلام"))
        assertEquals("", PersianText.normalize(" ؟! "))
        assertEquals("می‌رسم، ۵", PersianText.normalizeLetters("مي‌رسم، ۵"))
    }

    @Test fun `digit conversion`() {
        assertEquals("ساعت 7:30", PersianText.toAsciiDigits("ساعت ۷:٣۰"))
        assertEquals("۰۹۱۲", PersianText.toPersianDigits("0912"))
    }

    @Test fun `number words`() {
        val table = mapOf(
            "صفر" to 0, "یه" to 1, "هفت" to 7, "شیش" to 6, "پونزده" to 15, "بیست و دو" to 22, "بیست دو" to 22,
            "سی‌و‌پنج" to 35, "صد" to 100, "صد و پنج" to 105, "سیصد و چهل و دو" to 342, "هزار" to 1000,
            "دو هزار و بیست و چهار" to 2024, "هزار و چهارصد و پنج" to 1405, "۲۲" to 22, "۵ هزار" to 5000,
            "دویست و پنجاه هزار" to 250_000,
        )
        for ((words, value) in table) assertEquals(words, value, PersianText.parseNumber(words))
        for (bad in listOf("", "علی", "بیست و", "بیست و سی", "دو سه", "بیست علی", "پنج و بیست")) assertNull(bad, PersianText.parseNumber(bad))
    }

    @Test fun `words and back for every number up to 9999`() {
        for (n in 0..9999) assertEquals(n, PersianText.parseNumber(PersianText.numberToWords(n)))
        for (n in 10_000..999_999 step 997) assertEquals(n, PersianText.parseNumber(PersianText.numberToWords(n)))
    }

    @Test fun `numbers inside text`() {
        assertEquals("بذار رو 22 درجه", PersianText.numberWordsToDigits("بذار رو بیست و دو درجه"))
        assertEquals("یه چراغ و 2 پنکه", PersianText.numberWordsToDigits("یه چراغ و دو پنکه"))
        assertEquals("نه نمی خوام", PersianText.numberWordsToDigits("نه نمی‌خوام"))
    }

    @Test fun `folding joins spelling confusions`() {
        assertEquals(PersianText.fold("صابر"), PersianText.fold("سابر"))
        assertEquals(PersianText.fold("رضا"), PersianText.fold("رظا"))
        assertEquals(PersianText.fold("طاهره"), PersianText.fold("تاحره"))
        assertEquals(PersianText.fold("آقا"), PersianText.fold("اغا"))
    }
}
