package app.farman.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PersianTextTest {
    @Test fun phoneNumbersAreIsolatedAndPersian() {
        assertEquals("تماس با علی، \u2066۰۹۱۲۱۱۱۲۲۳۳\u2069", "تماس با علی، 09121112233".forDisplay())
        assertEquals("\u2066+۹۸ ۹۱۲ ۱۱۱ ۲۲ ۳۳\u2069", "+98 912 111 22 33".forDisplay())
    }

    @Test fun shortNumbersStayInTheSentence() {
        assertEquals("کولر روی ۲۴ درجه", "کولر روی 24 درجه".forDisplay())
        assertEquals("۱۴:۳۰", "14:30".forDisplay())
    }

    @Test fun arabicDigitsBecomePersian() = assertEquals("۴۵۶", "٤٥٦".persianDigits())
}
