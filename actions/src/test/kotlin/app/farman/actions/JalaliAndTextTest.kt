package app.farman.actions

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Calendar

class JalaliAndTextTest {
    private fun jalali(iso: String) = JalaliDate.from(LocalDate.parse(iso)).let { Triple(it.year, it.month, it.day) }

    @Test fun knownDates() {
        assertEquals(Triple(1403, 1, 1), jalali("2024-03-20"))
        assertEquals(Triple(1404, 1, 1), jalali("2025-03-21"))
        assertEquals(Triple(1405, 10, 8), jalali("2026-12-29"))
        assertEquals(Triple(1357, 11, 22), jalali("1979-02-11"))
        assertEquals(Triple(1348, 10, 11), jalali("1970-01-01"))
    }

    @Test fun leapYearsHaveThirtyDaysInEsfand() {
        assertEquals(Triple(1399, 12, 30), jalali("2021-03-20"))
        assertEquals(Triple(1403, 12, 30), jalali("2025-03-20"))
        assertEquals(Triple(1402, 12, 29), jalali("2024-03-19"))
        assertEquals(Triple(1408, 12, 30), jalali("2030-03-20"))
    }

    @Test fun everyDayFollowsThePreviousOne() {
        var previous = JalaliDate.from(LocalDate.of(1990, 1, 1))
        for (offset in 1L..36_525L) {
            val day = JalaliDate.from(LocalDate.of(1990, 1, 1).plusDays(offset))
            val length = if (previous.month <= 6) 31 else 30
            val follows = when {
                day.day != 1 -> day == previous.copy(day = previous.day + 1) && day.day <= length
                day.month != 1 -> day.year == previous.year && day.month == previous.month + 1 && previous.day == length
                else -> day.year == previous.year + 1 && previous.month == 12 && previous.day in 29..30
            }
            assertEquals("$previous -> $day", true, follows)
            previous = day
        }
    }

    @Test fun words() {
        assertEquals("صفر", PersianText.number(0))
        assertEquals("بیست", PersianText.number(20))
        assertEquals("صد و پنج", PersianText.number(105))
        assertEquals("هزار و چهارصد و پنج", PersianText.number(1405))
        assertEquals("دو هزار و بیست و شش", PersianText.number(2026))
        assertEquals("هشتم", PersianText.ordinal(8))
        assertEquals("بیست و سوم", PersianText.ordinal(23))
        assertEquals("سی‌ام", PersianText.ordinal(30))
        assertEquals("سی و یکم", PersianText.ordinal(31))
    }

    @Test fun timesAndDates() {
        assertEquals("هفت و سی دقیقهٔ شب", PersianText.time(19, 30))
        assertEquals("دوازده ظهر", PersianText.time(12, 0))
        assertEquals("دوازده و پنج دقیقهٔ شب", PersianText.time(0, 5))
        assertEquals("یک ساعت و پنج ثانیه", PersianText.duration(3605))
        assertEquals("سه‌شنبه، هشتم دی هزار و چهارصد و پنج", PersianText.date(LocalDate.of(2026, 12, 29)))
        assertEquals("هر شنبه و دوشنبه", PersianText.weekdays(setOf(Calendar.MONDAY, Calendar.SATURDAY)))
        assertEquals("هر روز", PersianText.weekdays((1..7).toSet()))
    }
}
