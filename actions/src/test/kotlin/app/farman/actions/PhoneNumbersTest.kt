package app.farman.actions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumbersTest {
    @Test fun oneNumberWrittenInManyWays() {
        listOf(
            "+989121234567", "+98 912 123 4567", "0098-912-1234567", "989121234567", "9121234567",
            "0912 123 45 67", "(0912) 1234567", "۰۹۱۲۱۲۳۴۵۶۷", "٠٩١٢١٢٣٤٥٦٧", "+98 0912 123 4567",
        ).forEach { assertEquals(it, "09121234567", PhoneNumbers.key(it)) }
        assertEquals("02188776655", PhoneNumbers.key("+982188776655"))
        assertEquals("+447911123456", PhoneNumbers.key("00447911123456"))
        assertEquals("110", PhoneNumbers.key("۱۱۰"))
    }

    @Test fun dialableKeepsWhatWorks() {
        assertEquals("09121234567", PhoneNumbers.dialable("912 123 4567"))
        assertEquals("+989121234567", PhoneNumbers.dialable("+98 (0) 912 123 4567"))
        assertEquals("+989121234567", PhoneNumbers.dialable("0098 0912 123 4567"))
        assertEquals("+989121234567", PhoneNumbers.dialable("+98 912 123 4567"))
        assertEquals("*140*11#", PhoneNumbers.dialable("*140*11#"))
    }

    @Test fun internationalForm() {
        assertEquals("989121234567", PhoneNumbers.international("0912 123 4567"))
        assertEquals("447911123456", PhoneNumbers.international("+44 7911 123456"))
        assertNull(PhoneNumbers.international("88776655"))
        assertNull(PhoneNumbers.international("*140#"))
    }

    @Test fun kinds() {
        assertTrue(PhoneNumbers.isMobile("+989121234567"))
        assertFalse(PhoneNumbers.isMobile("02188776655"))
        listOf("110", "112", "115", "۱۲۵").forEach { assertTrue(it, PhoneNumbers.isEmergency(it)) }
        assertFalse(PhoneNumbers.isEmergency("1100"))
        assertTrue(PhoneNumbers.isServiceCode("*140#"))
    }

    @Test fun mergingPrefersInternationalFormAndMobiles() {
        val phones = mergePhones(
            listOf(
                PhoneEntry("02188776655", false, "خانه"),
                PhoneEntry("09121234567", true, null),
                PhoneEntry("+989121234567", true, "موبایل"),
            ),
        )
        assertEquals(
            listOf(PhoneEntry("+989121234567", true, "موبایل"), PhoneEntry("02188776655", false, "خانه")),
            phones,
        )
    }
}
