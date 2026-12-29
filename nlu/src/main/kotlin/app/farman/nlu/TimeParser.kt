package app.farman.nlu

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
        /** 0 for "امروز", 1 for "فردا", 2 for "پس‌فردا". */
        var dayOffset: Int? = null
        var tonight = false
        /** Index after the last word that belonged to the time. */
        var end = 0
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
        // "فردا" together with weekdays says two things at once
        if (m.dayOffset != null && m.days.isNotEmpty()) return null
        if (m.tonight && ((m.dayOffset ?: 0) != 0 || m.days.isNotEmpty())) return null
        return m
    }

    private val EARLY = PersianText.fold("زود")
    private val TONIGHT = PersianText.fold("امشب")
    private val dayOffsets = listOf("امروز", "فردا", "پسفردا").withIndex().associate { PersianText.fold(it.value) to it.index }
    private val longUnit = Lexicon.w("روز هفته ماه سال")
    /** After "صبح هشت" in free text; "صبح دو بسته شیر بخرم" is not two o'clock. */
    private val afterBareHour = Lexicon.w("به با برای واسه که") + dayOffsets.keys
    private const val AND = "و"
    private const val TO = "به"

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

        if (key in every) {
            when (key) {
                "هرشب" -> m.part = Part.NIGHT
                EVERY_MORNING -> m.part = Part.MORNING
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
        val start = if (key == "از") i + 1 else i
        val first = day(start) ?: return i
        if (m.days.size == Lexicon.week.size) return -1
        if (keyAt(start - 1) == "هر" || PLURAL.any { keyAt(start).orEmpty().endsWith(it) }) m.repeats = true
        if (keyAt(start + 1) == "تا") {
            val last = day(start + 2) ?: return -1
            if (last < first) return -1
            m.days += Lexicon.week.subList(first, last + 1)
            return start + 3
        }
        m.days += Lexicon.week[first]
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
     * two nights and gives null.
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
        if (day != null && (m.part == Part.NIGHT || m.part == Part.MIDNIGHT || h == 24)) {
            if (h in 1..4) return null
            if ((h == 12 || h == 24) && total >= 0) day++
            if (day > 2) return null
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
