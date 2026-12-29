package app.farman.actions

import java.time.LocalDate

internal data class JalaliDate(val year: Int, val month: Int, val day: Int) {
    val monthName: String get() = MONTHS[month - 1]

    /** Null for a day that does not exist, such as 30 Esfand of a common year. */
    fun toLocalDate(): LocalDate? {
        if (month !in 1..12 || day !in 1..31) return null
        val years = year + 1595L
        val dayOfYear = if (month <= 6) (month - 1) * 31 else 186 + (month - 7) * 30
        val days = 365 * years + years / 33 * 8 + (years % 33 + 3) / 4 + dayOfYear + day - 1
        return LocalDate.ofEpochDay(days - EPOCH_OFFSET).takeIf { from(it) == this }
    }

    companion object {
        private val MONTHS = listOf(
            "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
            "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند",
        )

        /** Days from the start of the Jalali year -1595 to 1970-01-01. */
        private const val EPOCH_OFFSET = 1_075_195L
        private const val DAYS_IN_33_YEARS = 12_053L
        private const val DAYS_IN_4_YEARS = 1_461L

        /** The 33-year leap cycle; it agrees with the official calendar for all dates a phone will show. */
        fun from(date: LocalDate): JalaliDate {
            var days = date.toEpochDay() + EPOCH_OFFSET
            var year = -1595 + 33 * (days / DAYS_IN_33_YEARS)
            days %= DAYS_IN_33_YEARS
            year += 4 * (days / DAYS_IN_4_YEARS)
            days %= DAYS_IN_4_YEARS
            if (days > 365) {
                year += (days - 1) / 365
                days = (days - 1) % 365
            }
            val dayOfYear = days.toInt()
            return if (dayOfYear < 186) {
                JalaliDate(year.toInt(), 1 + dayOfYear / 31, 1 + dayOfYear % 31)
            } else {
                JalaliDate(year.toInt(), 7 + (dayOfYear - 186) / 30, 1 + (dayOfYear - 186) % 30)
            }
        }
    }
}
