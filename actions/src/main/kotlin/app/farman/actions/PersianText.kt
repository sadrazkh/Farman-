package app.farman.actions

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Calendar

/** Numbers, times and dates in words, because speech engines often read digits badly in Persian. */
internal object PersianText {
    private val ONES = listOf(
        "صفر", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه", "ده",
        "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده",
    )
    private val TENS = listOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
    private val HUNDREDS =
        listOf("", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")

    fun number(value: Int): String {
        require(value in 0..999_999)
        if (value < 20) return ONES[value]
        val thousands = value / 1000
        return listOfNotNull(
            when (thousands) { 0 -> null; 1 -> "هزار"; else -> number(thousands) + " هزار" },
            HUNDREDS[value % 1000 / 100].ifEmpty { null },
            (value % 100).takeIf { it in 1..19 }?.let { ONES[it] },
            (value % 100).takeIf { it >= 20 }?.let { TENS[it / 10] },
            (value % 100).takeIf { it >= 20 && it % 10 > 0 }?.let { ONES[it % 10] },
        ).joinToString(" و ")
    }

    fun ordinal(value: Int): String {
        val words = number(value)
        return when {
            words.endsWith("سه") -> words.removeSuffix("سه") + "سوم"
            words.endsWith("سی") -> "$words‌ام"
            else -> words + "م"
        }
    }

    /** "هفت و سی دقیقهٔ شب" */
    fun time(hour: Int, minute: Int): String {
        val part = when (hour) {
            0 -> "شب"
            in 1..4 -> "بامداد"
            in 5..11 -> "صبح"
            12 -> "ظهر"
            in 13..15 -> "بعدازظهر"
            in 16..18 -> "عصر"
            else -> "شب"
        }
        val spokenHour = number(if (hour % 12 == 0) 12 else hour % 12)
        return if (minute == 0) "$spokenHour $part" else "$spokenHour و ${number(minute)} دقیقهٔ $part"
    }

    fun duration(seconds: Int): String = listOfNotNull(
        (seconds / 3600).takeIf { it > 0 }?.let { "${number(it)} ساعت" },
        (seconds % 3600 / 60).takeIf { it > 0 }?.let { "${number(it)} دقیقه" },
        (seconds % 60).takeIf { it > 0 }?.let { "${number(it)} ثانیه" },
    ).joinToString(" و ")

    fun weekday(date: LocalDate): String = when (date.dayOfWeek!!) {
        DayOfWeek.SATURDAY -> "شنبه"
        DayOfWeek.SUNDAY -> "یکشنبه"
        DayOfWeek.MONDAY -> "دوشنبه"
        DayOfWeek.TUESDAY -> "سه‌شنبه"
        DayOfWeek.WEDNESDAY -> "چهارشنبه"
        DayOfWeek.THURSDAY -> "پنجشنبه"
        DayOfWeek.FRIDAY -> "جمعه"
    }

    fun date(date: LocalDate): String = "${weekday(date)}، ${dayAndMonth(date)} ${number(JalaliDate.from(date).year)}"

    /** "پانزدهم دی" */
    fun dayAndMonth(date: LocalDate): String = JalaliDate.from(date).let { "${ordinal(it.day)} ${it.monthName}" }

    /** [days] are java.util.Calendar numbers; the week starts on Saturday. */
    fun weekdays(days: Set<Int>): String {
        if (days.size == 7) return "هر روز"
        return listOf(
            Calendar.SATURDAY to "شنبه",
            Calendar.SUNDAY to "یکشنبه",
            Calendar.MONDAY to "دوشنبه",
            Calendar.TUESDAY to "سه‌شنبه",
            Calendar.WEDNESDAY to "چهارشنبه",
            Calendar.THURSDAY to "پنجشنبه",
            Calendar.FRIDAY to "جمعه",
        ).filter { it.first in days }.joinToString(" و ", prefix = "هر ") { it.second }
    }

    /** For comparing names: one spelling of ی and ک, no spaces or half-spaces, lower case. */
    fun key(text: String): String = buildString {
        for (c in text) when (c) {
            'ي', 'ى' -> append('ی')
            'ك' -> append('ک')
            'أ', 'إ' -> append('ا')
            'ة' -> append('ه')
            else -> if (c.isLetterOrDigit()) append(c.lowercaseChar())
        }
    }
}
