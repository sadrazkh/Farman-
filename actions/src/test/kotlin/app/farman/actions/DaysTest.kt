package app.farman.actions

import app.farman.core.Day
import app.farman.core.Week
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class DaysTest {
    private fun day(text: String) = LocalDate.parse(text)

    @Test fun jalaliToGregorian() {
        for ((jalali, date) in listOf(
            JalaliDate(1405, 1, 1) to "2026-03-21", JalaliDate(1405, 10, 8) to "2026-12-29", JalaliDate(1405, 10, 15) to "2027-01-05",
            JalaliDate(1405, 12, 29) to "2027-03-20", JalaliDate(1406, 1, 1) to "2027-03-21",
            JalaliDate(1403, 12, 30) to "2025-03-20", JalaliDate(1404, 1, 1) to "2025-03-21",
            JalaliDate(1408, 12, 30) to "2030-03-20", JalaliDate(1409, 1, 1) to "2030-03-21",
        )) assertEquals(day(date), jalali.toLocalDate())
    }

    @Test fun everyDayOfTwoCenturiesThereAndBack() {
        var date = day("1921-03-21")
        while (date < day("2121-01-01")) {
            assertEquals(date, JalaliDate.from(date).toLocalDate())
            date = date.plusDays(1)
        }
    }

    @Test fun daysThatDoNotExist() {
        for (year in listOf(1404, 1405, 1406, 1407)) assertNull(JalaliDate(year, 12, 30).toLocalDate())
        assertNull(JalaliDate(1405, 7, 31).toLocalDate())
        assertNull(JalaliDate(1405, 1, 32).toLocalDate())
        assertNull(JalaliDate(1405, 13, 1).toLocalDate())
        assertNull(JalaliDate(1405, 1, 0).toLocalDate())
    }

    @Test fun yearOfADateWithoutOne() {
        val today = day("2026-12-29") // 8 Dey 1405
        assertEquals(1405, Days.nextYear(Day.Jalali(8, 10), today))
        assertEquals(1405, Days.nextYear(Day.Jalali(1, 11), today))
        assertEquals(1406, Days.nextYear(Day.Jalali(7, 10), today))
        assertEquals(1406, Days.nextYear(Day.Jalali(30, 1), today))
    }

    private fun dates(weekday: Int, week: Week, today: String, over: Boolean = false) =
        Days.weekday(Day.Weekday(weekday, week), day(today), over).map { it.toString() }

    /** 2026-12-29 is a Tuesday, 2027-01-02 a Saturday. */
    @Test fun daysOfTheWeek() {
        assertEquals(listOf("2027-01-02"), dates(7, Week.COMING, "2026-12-29"))
        assertEquals(listOf("2027-01-03"), dates(1, Week.COMING, "2026-12-29"))
        assertEquals(listOf("2027-01-04"), dates(2, Week.COMING, "2026-12-29"))
        assertEquals(listOf("2026-12-29", "2027-01-05"), dates(3, Week.COMING, "2026-12-29"))
        assertEquals(listOf("2027-01-05"), dates(3, Week.COMING, "2026-12-29", over = true))
        // Saturday begins the next week anyway, Thursday also comes in this one.
        assertEquals(listOf("2027-01-02"), dates(7, Week.NEXT, "2026-12-29"))
        assertEquals(listOf("2026-12-31", "2027-01-07"), dates(5, Week.NEXT, "2026-12-29"))
        assertEquals(listOf("2027-01-05"), dates(3, Week.NEXT, "2026-12-29"))
        assertEquals(listOf("2027-01-07"), dates(5, Week.NEXT_WEEK, "2026-12-29"))
        assertEquals(listOf("2027-01-02"), dates(7, Week.NEXT_WEEK, "2027-01-01"))
        assertEquals(listOf("2027-01-09"), dates(7, Week.NEXT_WEEK, "2027-01-02"))
        assertEquals(listOf("2027-01-09"), dates(7, Week.NEXT, "2027-01-02"))
    }
}
