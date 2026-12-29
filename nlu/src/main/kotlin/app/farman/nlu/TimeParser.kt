package app.farman.nlu

import app.farman.core.Day
import app.farman.core.Week

/** Times of day, weekdays and durations. All functions work on filler-free tokens. */
internal object TimeParser {
    /** What was said about when; [hour] is on the 24 hour clock once [resolve] has run. */
    class Moment {
        var hour = -1
        var minute = 0
        var minutesBefore = 0
        var part: Part? = null
        val days = LinkedHashSet<Int>()
        /** The days are said to repeat ("شنبه‌ها", "هر شنبه"); a bare "شنبه" may mean only the next one. */
        var repeats = false
        /** 0 for "امروز", 1 for "فردا", 2 for "پس‌فردا", 3 for "سه روز دیگه". */
        var dayOffset: Int? = null
        var tonight = false
        /** "از فردا"; [dayOffset] is 1 then. */
        var fromTomorrow = false
        var date: Day.Jalali? = null
        /** "شنبهٔ بعد" or "هفتهٔ بعد", the latter also without a day of the week. */
        var week: Week? = null
        /** Index after the last word that belonged to the time. */
        var end = 0

        val namesDay get() = dayOffset != null || days.isNotEmpty() || date != null || week != null

        fun copy() = Moment().also {
            it.hour = hour
            it.minute = minute
            it.minutesBefore = minutesBefore
            it.part = part
            it.days += days
            it.repeats = repeats
            it.dayOffset = dayOffset
            it.tonight = tonight
            it.fromTomorrow = fromTomorrow
            it.date = date
            it.week = week
            it.end = end
        }

        /** Whether everything said about the day can be true together. */
        fun agrees(): Boolean {
            // "هر روز از فردا" is fine, "فردا" together with a weekday says two things at once
            if (fromTomorrow) {
                if (date != null || week != null || days.isNotEmpty() && !(repeats && days.size == Lexicon.week.size)) return false
            } else if (dayOffset != null && (days.isNotEmpty() || date != null || week != null)) {
                return false
            }
            if ((date != null || week != null) && (repeats || days.size > 1)) return false
            if (date != null && week != null) return false
            return !tonight || (dayOffset ?: 0) == 0 && days.isEmpty() && date == null && week == null
        }
    }

    class Duration(val seconds: Int, val next: Int)
    class Clock(val hour: Int, val minute: Int, val dayOffset: Int?)

    val glue = Lexicon.w("را رو روی برای واسه در تو توی سر یه من منو منرا حتما راس دقیقا روز روزها امروز فردا پسفردا")
    private val every = Lexicon.w("هر هرروز هرشب هرصبح")
    private val quarter = Lexicon.w("ربع")
    private val half = Lexicon.w("نیم نیمه")
    private val remaining = Lexicon.w("مونده مانده")
    private val oclock = Lexicon.w("ساعت ساعتای")
    private val minuteWord = Lexicon.w("دقیقه دیقه دقه")
    private val minuteUnit = Lexicon.w("دقیقه دیقه دقه دقیقهای دقیقههایی دیقهای دقیقهی")
    private val hourUnit = Lexicon.w("ساعت ساعته ساعتهای")
    private val secondUnit = Lexicon.w("ثانیه ثانیهای")
    private val daysWord = Lexicon.w("روز روزها روزهای روزای")
    private val workdays = Lexicon.w("کاری")
    private val even = Lexicon.w("زوج")
    private val odd = Lexicon.w("فرد")
    private val weekend = Lexicon.w("اخر")
    private val weekWord = Lexicon.w("هفته هفتهها")
    private val except = Lexicon.w("بجز جز")

    /**
     * Reads as much of [ts] from [from] as is about time. With [strict], a bare number is not taken for an hour, so that
     * "یادم بنداز دو تا نون بخرم" does not become two o'clock. Null if the time is contradictory or impossible. What was
     * said elsewhere in the sentence can be passed as [m].
     */
    fun moment(ts: List<Token>, from: Int, strict: Boolean, m: Moment = Moment()): Moment? {
        m.end = from
        var i = from
        while (i < ts.size) {
            val key = ts[i].key
            val dayEnd = days(ts, i, m)
            if (dayEnd < 0) return null
            if (dayEnd > i) {
                i = dayEnd
                m.end = i
                continue
            }
            val part = Lexicon.partOfDay[key]
            if (part != null) {
                if (m.part != null && m.part != part && !(m.part == Part.NIGHT && part == Part.MIDNIGHT)) return null
                m.part = part
                if (key == TONIGHT) m.tonight = true
                i++
                if (ts.getOrNull(i)?.key == EARLY) i++
                m.end = i
                continue
            }
            val clockEnd = clock(ts, i, m, strict)
            if (clockEnd < 0) return null
            if (clockEnd > i) {
                i = clockEnd
                m.end = i
                continue
            }
            if (key !in glue) break
            i++
            val offset = dayOffsets[key]
            if (offset != null) {
                if (m.dayOffset != null && m.dayOffset != offset) return null
                m.dayOffset = offset
                m.end = i
            }
        }
        return m.takeIf { it.agrees() }
    }

    private val EARLY = PersianText.fold("زود")
    private val TONIGHT = PersianText.fold("امشب")
    private val dayOffsets = listOf("امروز", "فردا", "پسفردا").withIndex().associate { PersianText.fold(it.value) to it.index }
    private val longUnit = Lexicon.w("روز هفته ماه سال")
    /** After "صبح هشت" in free text; "صبح دو بسته شیر بخرم" is not two o'clock. */
    private val afterBareHour = Lexicon.w("به با برای واسه که") + dayOffsets.keys
    private const val AND = "و"
    private const val TO = "به"
    private const val FROM = "از"
    private val TOMORROW = PersianText.fold("فردا")
    private val AFTER = PersianText.fold("بعد")
    private val DAY = PersianText.fold("روز")
    private val YEAR = PersianText.fold("سال")
    private val MONTH = PersianText.fold("ماه")
    private val DATE = PersianText.fold("تاریخ")
    private val thisOne = Lexicon.w("این همین")
    private val following = Lexicon.w("بعد بعدی آینده")
    private val later = Lexicon.w("دیگه دیگر بعد")
    private val holidays = Lexicon.w("عید نوروز یلدا تعطیلات محرم رمضان")
    private val ordinalEnding = Lexicon.w("ام م")

    private val monthNames =
        listOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
    fun monthName(month: Int) = monthNames[month - 1]
    private val months = monthNames.withIndex().associate { PersianText.fold(it.value) to it.index + 1 }
    private val ordinals: Map<String, Int> = buildMap {
        fun add(value: Int, forms: String) = Lexicon.w(forms).forEach { put(it, value) }
        add(1, "اول یکم"); add(2, "دوم"); add(3, "سوم"); add(4, "چهارم"); add(5, "پنجم"); add(6, "ششم شیشم"); add(7, "هفتم")
        add(8, "هشتم"); add(9, "نهم"); add(10, "دهم"); add(11, "یازدهم"); add(12, "دوازدهم"); add(13, "سیزدهم")
        add(14, "چهاردهم"); add(15, "پانزدهم پونزدهم"); add(16, "شانزدهم شونزدهم"); add(17, "هفدهم هیفدهم")
        add(18, "هجدهم هیجدهم"); add(19, "نوزدهم"); add(20, "بیستم"); add(30, "سیم سیام")
    }

    private class Date(val date: Day.Jalali?, val next: Int)

    /** "15 دی", "پانزدهم دی ماه", "۱۵ دی ۱۴۰۶"; null if there is none at [i]. The date in it is null if it cannot exist. */
    private fun date(keys: List<String>, i: Int): Date? {
        val first = keys.getOrNull(i) ?: return null
        var day: Int
        var p: Int
        if (first in ordinals) {
            day = ordinals.getValue(first)
            p = i + 1
        } else {
            if (first == "یه") return null
            val n = Numbers.read(keys, i) ?: return null
            day = n.value
            p = n.next
            // "بیست و پنجم"
            val unit = ordinals[keys.getOrNull(if (keys.getOrNull(p) == AND) p + 1 else p)]
            if ((day == 20 || day == 30) && unit != null && unit < 10) {
                day += unit
                p += if (keys[p] == AND) 2 else 1
            } else if (keys.getOrNull(p) in ordinalEnding) {
                p++
            }
        }
        val month = months[keys.getOrNull(p)] ?: return null
        p++
        if (keys.getOrNull(p) == MONTH) p++
        val named = keys.getOrNull(p) == YEAR
        val year = Numbers.read(keys, if (named) p + 1 else p, loose = false)?.takeIf { it.value in 1400..1499 }
        if (year != null) p = year.next else if (named) return Date(null, p)
        val possible = day in 1..if (month <= 6) 31 else 30
        return Date(if (possible) Day.Jalali(day, month, year?.value) else null, p)
    }

    fun startsDate(ts: List<Token>, i: Int) = date(ts.map { it.key }, i) != null

    /** "شنبه بعد ساعت پنج" and "شنبه بعد برم", but not "شنبه بعد ناهار", where "بعد" is "after". */
    private fun closes(key: String?) = key == null || key in oclock || key in Lexicon.partOfDay || key in glue || ':' in key ||
        Numbers.isNumeric(key) || key == TO || key == "با" || key == "که" || key.length > 2 && key[0] == 'ب' && key.endsWith("م")

    /** "سه روز دیگه", "دو هفته بعد"; like [clock]. */
    private fun daysAhead(keys: List<String>, i: Int, m: Moment): Int {
        val n = Numbers.read(keys, i) ?: return i
        val unit = when (keys.getOrNull(n.next)) {
            DAY -> 1
            WEEK -> 7
            else -> return i
        }
        val after = keys.getOrNull(n.next + 1)
        if (after !in later) return i
        if (after == AFTER && !closes(keys.getOrNull(n.next + 2))) return -1
        // "یه روز دیگه" is also "some other day"
        if (n.value !in (if (unit == 1) 2 else 1)..366 / unit) return -1
        if (m.dayOffset != null) return -1
        m.dayOffset = n.value * unit
        return n.next + 2
    }

    /** New index, [i] if there is no time here, -1 if it is not a possible one. */
    private fun clock(ts: List<Token>, i: Int, m: Moment, strict: Boolean): Int {
        val keys = ts.map { it.key }
        var p = i
        val explicit = keys[p] in oclock
        if (explicit) p++
        if (p >= keys.size) return i

        // یه ربع به هشت / ده دقیقه مونده به هشت
        var q = p
        var before = -1
        if (keys[q] in quarter) {
            before = 15
            q++
        } else {
            val n = Numbers.read(keys, q)
            if (n != null && ':' !in keys[q]) {
                if (n.value == 1 && keys.getOrNull(n.next) in quarter) {
                    before = 15
                    q = n.next + 1
                } else {
                    before = n.value
                    q = n.next
                    if (keys.getOrNull(q) in minuteWord) q++
                }
            }
        }
        if (before >= 0) {
            if (keys.getOrNull(q) in remaining) q++
            if (keys.getOrNull(q) == TO) {
                val hour = Numbers.read(keys, q + 1)
                if (hour != null) {
                    if (m.hour >= 0 || before !in 1..59 || hour.value !in 1..24) return -1
                    m.hour = hour.value
                    m.minutesBefore = before
                    return hour.next
                }
            }
        }

        if (':' in keys[p]) {
            val (h, min) = keys[p].split(':').map { it.toInt() }
            if (m.hour >= 0 || h !in 0..24 || min !in 0..59) return -1
            m.hour = h
            m.minute = min
            return p + 1
        }

        val hour = Numbers.read(keys, p) ?: return i
        var next = hour.next
        var clear = explicit
        var minute = 0
        val joined = keys.getOrNull(next) == AND
        val at = if (joined) next + 1 else next
        val one = Numbers.read(keys, at)
        when {
            keys.getOrNull(at) in half -> { minute = 30; next = at + 1; clear = true }
            keys.getOrNull(at) in quarter -> { minute = 15; next = at + 1; clear = true }
            one != null && one.value == 1 && keys.getOrNull(one.next) in quarter -> {
                minute = 15; next = one.next + 1; clear = true
            }
            // "ساعت ۵ ۱۲ دی"
            one != null && date(keys, at) != null -> if (joined) return -1
            one != null && (joined || Numbers.isDigits(keys[at])) -> {
                val named = keys.getOrNull(one.next) in minuteWord
                // "هفت و هشت" is more likely two hours than 7:08
                if (one.value !in 0..59 || !named && one.value < 10 && one.value != 5) return -1
                minute = one.value
                next = if (named) one.next + 1 else one.next
            }
        }
        if (keys.getOrNull(next) in minuteUnit || keys.getOrNull(next) in hourUnit || keys.getOrNull(next) in secondUnit) {
            return if (explicit) -1 else i // a duration, not a time
        }
        if (!explicit) {
            if (keys.getOrNull(next) in longUnit) return if (strict) i else -1 // "دو روز دیگه"
            if (keys[p] == "یه" && minute == 0) return i // "یه شب"
        }
        val nextPart = Lexicon.partOfDay[keys.getOrNull(next)]
        when {
            nextPart != null -> if (nextPart != Part.NIGHT || hour.value > 4) clear = true // "دو شب" may be two nights
            m.part != null -> if (!strict || keys.getOrNull(next) in afterBareHour) clear = true
        }
        if (strict && !clear) return i
        if (m.hour >= 0 || hour.value !in 0..24) return -1
        m.hour = hour.value
        m.minute = minute
        return next
    }

    /** Like [clock], for days of the week. */
    private fun days(ts: List<Token>, i: Int, m: Moment): Int {
        val key = ts[i].key
        fun keyAt(p: Int) = ts.getOrNull(p)?.key
        fun day(p: Int) = keyAt(p)?.let(Lexicon::weekday)

        if (key == FROM && keyAt(i + 1) == TOMORROW) {
            if (m.dayOffset != null) return -1
            m.fromTomorrow = true
            m.dayOffset = 1
            if (keyAt(i + 2) != TO || keyAt(i + 3) != AFTER) return i + 2
            m.days += Lexicon.week
            m.repeats = true
            return i + 4
        }
        val keys = ts.map { it.key }
        val dateAt = if (key == DATE) i + 1 else i
        date(keys, dateAt)?.let {
            if (it.date == null || m.date != null) return -1
            m.date = it.date
            return it.next
        }
        daysAhead(keys, i, m).let { if (it != i) return it }
        if (key == WEEK && (keyAt(i + 1) in following || keyAt(i + 1) in later)) {
            if (m.week != null || keyAt(i + 2) == FROM || keyAt(i + 2) in holidays) return -1
            m.week = Week.NEXT_WEEK
            return i + 2
        }
        if (key in thisOne && day(i + 1) != null) return i + 1

        if (key in every) {
            when (key) {
                "هرشب" -> m.part = Part.NIGHT
                EVERY_MORNING -> m.part = Part.MORNING
            }
            if (key == "هر" && keyAt(i + 1) == WEEK) { // "شنبه و دوشنبه هر هفته"
                m.repeats = true
                return i + 2
            }
            if (key == "هر") return if (day(i + 1) != null) i + 1 else -1
            m.days += Lexicon.week
            m.repeats = true
            return if (keyAt(i + 1) in weekWord) i + 2 else i + 1
        }
        if (key == NIGHTS || key == MORNINGS) {
            if (m.days.isEmpty()) m.days += Lexicon.week // not in "جمعه شب‌ها"
            m.repeats = true
            m.part = if (key == NIGHTS) Part.NIGHT else Part.MORNING
            return i + 1
        }
        if (key in except) {
            if (m.days.isEmpty()) return -1
            var p = i + 1
            if (keyAt(p) in daysWord) p++
            var d = day(p) ?: return -1
            while (true) {
                m.days.remove(Lexicon.week[d])
                p++
                if (keyAt(p) != AND) return p
                d = day(p + 1) ?: return p
                p++
            }
        }
        if (key in weekend && keyAt(i + 1) in weekWord) {
            m.days += Lexicon.week.takeLast(2)
            if (keyAt(i + 1) != WEEK) m.repeats = true
            return i + 2
        }
        if (key in daysWord) {
            val set = when (keyAt(i + 1)) {
                in workdays -> Lexicon.week.take(5)
                in even -> listOf(0, 2, 4).map(Lexicon.week::get)
                in odd -> listOf(1, 3, 5).map(Lexicon.week::get)
                else -> return i
            }
            m.days += set
            m.repeats = true
            return i + 2
        }
        val start = if (key == FROM) i + 1 else i
        val first = day(start) ?: return i
        if (m.days.size == Lexicon.week.size) return -1
        if (keyAt(start - 1) == "هر" || PLURAL.any { keyAt(start).orEmpty().endsWith(it) }) m.repeats = true
        if (keyAt(start + 1) == "تا") {
            val last = day(start + 2) ?: return -1
            if (last < first) return -1
            m.days += Lexicon.week.subList(first, last + 1)
            return start + 3
        }
        if (start > i) return -1 // "از شنبه": every day from then on?
        m.days += Lexicon.week[first]
        if (keyAt(start + 1) in following) {
            if (m.week != null || keyAt(start + 1) == AFTER && !closes(keyAt(start + 2))) return -1
            m.week = Week.NEXT
            return start + 2
        }
        return if (keyAt(start + 1) == AND && day(start + 2) != null) start + 2 else start + 1
    }

    private val EVERY_MORNING = PersianText.fold("هرصبح")
    private val MORNINGS = PersianText.fold("صبحها")
    private val NIGHTS = "شبها"
    private val WEEK = PersianText.fold("هفته")
    private val PLURAL = Lexicon.w("ها های")

    /**
     * Hour and minute on the 24 hour clock. Without a part of the day: 13 to 24 as said; waking up and plain alarms at 4 to
     * 11 are in the morning and 12 to 3 around noon; reminders at 7 to 11 are in the morning and 12 to 6 in the afternoon.
     *
     * "فردا ساعت ۱۲ شب" is the midnight that ends tomorrow, so it falls on the day after. "فردا ساعت ۲ شب" may be either of
     * two nights and gives null, as does midnight on any later day.
     */
    fun resolve(m: Moment, waking: Boolean): Clock? {
        val h = m.hour
        if (h < 0) return null
        val hour = when {
            h == 0 || h == 24 -> 0
            h > 12 -> h
            else -> when (m.part) {
                Part.MORNING -> h % 12
                Part.NOON -> if (h in 10..12) h else h + 12
                Part.AFTERNOON -> h % 12 + 12
                Part.NIGHT -> if (h == 12) 0 else if (h < 5) h else h + 12
                Part.MIDNIGHT -> h % 12
                null -> {
                    val firstMorningHour = if (waking) 4 else 7
                    if (h == 12 || h >= firstMorningHour) h else h + 12
                }
            }
        }
        val total = hour * 60 + m.minute - m.minutesBefore
        val clock = (total + 1440) % 1440
        var day = m.dayOffset
        val oneDay = day != null || m.date != null || m.days.size == 1 && !m.repeats
        if (oneDay && (m.part == Part.NIGHT || m.part == Part.MIDNIGHT || h == 24)) {
            if (h in 1..4) return null
            if ((h == 12 || h == 24) && total >= 0) {
                if (day == null || day > 1) return null
                day++
            }
        }
        return Clock(clock / 60, clock % 60, day)
    }

    /** "یک ساعت و نیم", "یه ربع", "ده دقیقه و سی ثانیه"; null if there is no duration at [from]. */
    fun duration(ts: List<Token>, from: Int): Duration? {
        val keys = ts.map { it.key }
        var i = from
        var total = 0L
        var any = false
        while (i < keys.size) {
            val at = if (any && keys[i] == AND) i + 1 else i
            val piece = piece(keys, at) ?: break
            total += piece.first
            i = piece.second
            any = true
        }
        if (!any || total !in 1..86_400) return null
        return Duration(total.toInt(), i)
    }

    private fun unit(key: String?): Int? = when (key) {
        null -> null
        in hourUnit -> 3600
        in minuteUnit -> 60
        in secondUnit -> 1
        else -> null
    }

    private fun piece(keys: List<String>, i: Int): Pair<Long, Int>? {
        val key = keys.getOrNull(i) ?: return null
        if (key in half) return unit(keys.getOrNull(i + 1))?.let { it / 2L to i + 2 }
        if (key in quarter) return 900L to if (keys.getOrNull(i + 1) in hourUnit) i + 2 else i + 1
        val n = Numbers.read(keys, i) ?: return null
        val next = keys.getOrNull(n.next)
        if (next in quarter && n.value in 1..3) {
            return n.value * 900L to if (keys.getOrNull(n.next + 1) in hourUnit) n.next + 2 else n.next + 1
        }
        if (next == AND && keys.getOrNull(n.next + 1) in half) { // دو و نیم ساعت
            val u = unit(keys.getOrNull(n.next + 2)) ?: return null
            return n.value * u.toLong() + u / 2 to n.next + 3
        }
        val u = unit(next) ?: return null
        var end = n.next + 1
        var seconds = n.value * u.toLong()
        if (keys.getOrNull(end) == AND && keys.getOrNull(end + 1) in half && unit(keys.getOrNull(end + 2)) == null) {
            seconds += u / 2
            end += 2
        }
        return seconds to end
    }
}
