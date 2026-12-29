package app.farman.actions

import app.farman.core.Day
import app.farman.core.Week
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Works out which date a day of the week or a yearless date means. The Iranian week starts on Saturday. */
internal object Days {
    /** java.util.Calendar number of the day of the week: SUNDAY = 1. */
    fun calendarNumber(date: LocalDate): Int = date.dayOfWeek.value % 7 + 1

    fun startOfNextWeek(today: LocalDate): LocalDate = today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY))

    /** Two dates when both may be meant. [todayIsOver]: the time said has passed, so today cannot be. */
    fun weekday(day: Day.Weekday, today: LocalDate, todayIsOver: Boolean): List<LocalDate> {
        val name = DayOfWeek.of((day.weekday + 5) % 7 + 1)
        val coming = today.with(TemporalAdjusters.next(name))
        val nextWeek = startOfNextWeek(today).with(TemporalAdjusters.nextOrSame(name))
        return when (day.week) {
            // "شنبه", said on a Saturday
            Week.COMING -> if (today.dayOfWeek == name && !todayIsOver) listOf(today, coming) else listOf(coming)
            Week.NEXT -> listOf(coming, nextWeek).distinct()
            Week.NEXT_WEEK -> listOf(nextWeek)
        }
    }

    /** This year, or next year if the date has passed. */
    fun nextYear(date: Day.Jalali, today: LocalDate): Int {
        val now = JalaliDate.from(today)
        val passed = date.month < now.month || date.month == now.month && date.day < now.day
        return if (passed) now.year + 1 else now.year
    }
}
