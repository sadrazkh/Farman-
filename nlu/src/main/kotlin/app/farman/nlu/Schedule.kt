package app.farman.nlu

import app.farman.core.Command
import app.farman.core.Day
import app.farman.core.Option
import app.farman.core.Week
import app.farman.nlu.TimeParser.Moment

/**
 * Turns what was said about when into a command, or into a question where the words leave something open. [text] is what to
 * be reminded of or the alarm's label. [alarm]: the clock was asked for, so a missing hour is not something to talk about.
 */
internal class Schedule(private val text: String?, private val alarm: Boolean = false, private val waking: Boolean = false) {

    fun command(m: Moment): Command? {
        if (m.hour < 0 && (alarm || text == null)) return null
        if (m.fromTomorrow && m.days.isEmpty()) return onceOrDaily(m)
        if (m.days.isEmpty() && m.repeats) return null
        if (m.days.isEmpty() && m.week != null) return ask(m, DAY_OF_NEXT_WEEK)
        if (m.days.size > 1 && !m.repeats) return if (alarm) weekly(m) else null
        if (m.hour < 0) {
            if (m.part != null || m.repeats) return ask(m, hourQuestion(m))
            return Command.Remind(text!!, m.dayOffset, day = day(m))
        }
        val at = TimeParser.resolve(m, waking) ?: return null
        if (m.repeats) return Command.SetAlarm(at.hour, at.minute, text, m.days.toSet(), at.dayOffset)
        if (alarm || text == null) return Command.SetAlarm(at.hour, at.minute, text, emptySet(), at.dayOffset, day(m))
        return Command.Remind(text, at.dayOffset, at.hour, at.minute, day(m))
    }

    /** The text mentions a time that is not the reminder's: "یادم بنداز بگم جلسه ساعت پنجه". */
    fun whenQuestion(): Command = ask(Moment(), WHEN)

    private fun day(m: Moment): Day? {
        val weekday = m.days.singleOrNull()
        return m.date?.copy(weekday = weekday) ?: weekday?.let { Day.Weekday(it, m.week ?: Week.COMING) }
    }

    /** "از فردا ساعت هفت" is what the recogniser makes of "پس‌فردا", but it can also be meant. */
    private fun onceOrDaily(m: Moment): Command? {
        val once = m.copy().apply { fromTomorrow = false; dayOffset = 2 }
        val daily = m.copy().apply { days += Lexicon.week; repeats = true }
        return Command.Unclear(
            "«از فردا» را دو جور می‌شود فهمید. کدام منظورتان است؟",
            listOf(
                Option("یک بار پس‌فردا", null, command(once) ?: return null),
                Option("هر روز", null, command(daily) ?: return null),
            ),
        )
    }

    /** "شنبه و دوشنبه ساعت شش": every week or only this one? The clock can only do the first. */
    private fun weekly(m: Moment): Command? {
        val command = command(m.copy().apply { repeats = true }) ?: return null
        return Command.Unclear(
            "برنامهٔ ساعت برای چند روز فقط زنگ هفتگی می‌گذارد. هر هفته تکرار شود؟", listOf(Option("هر هفته", null, command)),
        )
    }

    private fun hourQuestion(m: Moment): String {
        val part = m.part?.let(PART_NAMES::getValue)
        val offset = m.dayOffset
        val day = when {
            m.repeats -> if (m.days.size < Lexicon.week.size) null else if (part == null) "هر روز" else "هر"
            m.tonight -> return "امشب چه ساعتی؟$ALL_DAY_HINT"
            offset != null -> listOf("امروز", "فردا", "پس‌فردا").getOrNull(offset) ?: "${PersianText.toPersianDigits("$offset")} روز دیگر"
            m.date != null -> m.date!!.let { "${PersianText.toPersianDigits("${it.day}")} ${TimeParser.monthName(it.month)}" }
            m.days.size == 1 -> WEEKDAYS[Lexicon.week.indexOf(m.days.first())] + when (m.week) {
                Week.NEXT -> "ٔ بعد"
                Week.NEXT_WEEK -> " هفتهٔ بعد"
                else -> ""
            }
            else -> null
        }
        return listOfNotNull(day, part, "چه ساعتی؟").joinToString(" ") + if (m.repeats || !m.namesDay) "" else ALL_DAY_HINT
    }

    private fun ask(m: Moment, question: String, before: String = ""): Command.Incomplete =
        Command.Incomplete(before + question) { said ->
            val words = Tokenizer.tokenize(said).filter { it.key !in Lexicon.filler }
            val problem = when {
                words.any { it.key in CANCEL } -> return@Incomplete Command.Unknown(said.trim(), negated = true)
                // "نه" is nine and no
                words.singleOrNull()?.key != "نه" -> "متوجه نشدم. "
                question == DAY_OF_NEXT_WEEK -> "برای لغو بگویید «لغو». "
                else -> "اگر منظورتان ساعت ۹ است، بگویید «ساعت نه»؛ برای لغو بگویید «لغو». "
            }
            answer(m, words) ?: ask(m, question, problem)
        }

    private fun answer(m: Moment, words: List<Token>): Command? {
        if (words.isEmpty() || words.singleOrNull()?.key == "نه") return null
        if (words.joinToString("") { it.key } in ALL_DAY) {
            if (m.repeats || !m.namesDay && !m.tonight) return null
            if (m.week != null && m.days.isEmpty()) return null
            val part = m.part?.let(PART_NAMES::getValue)
            return Command.Remind(
                if (part == null) text!! else "$text ($part)", if (m.tonight) 0 else m.dayOffset, day = day(m),
            )
        }
        if (!m.namesDay && m.part == null && m.hour < 0) {
            val wait = TimeParser.duration(words, 0)
            if (wait != null && wait.next == words.size - 1 && words.last().key in LATER) return Command.SetTimer(wait.seconds, text)
        }
        val said = TimeParser.moment(words, 0, strict = false) ?: return null
        if (said.end == 0 || words.drop(said.end).any { it.key !in TimeParser.glue }) return null
        val all = merge(m, said) ?: return null
        if (all.part == Part.MORNING && all.hour > 12) return null
        return command(all)
    }

    /** What was said first and in the answer; null if they contradict each other. */
    private fun merge(first: Moment, answer: Moment): Moment? {
        val m = first.copy()
        if (answer.hour >= 0) {
            if (m.hour >= 0) return null
            m.hour = answer.hour
            m.minute = answer.minute
            m.minutesBefore = answer.minutesBefore
        }
        if (answer.part != null) {
            if (m.part != null && m.part != answer.part) return null
            m.part = answer.part
        }
        if (answer.tonight) m.tonight = true
        if (answer.namesDay) {
            val onlyWeek = m.week == Week.NEXT_WEEK && m.days.isEmpty()
            if (onlyWeek) {
                if (answer.days.size != 1 || answer.week != null && answer.week != m.week) return null
                if (answer.repeats || answer.dayOffset != null || answer.date != null) return null
                m.days += answer.days
            } else if (m.namesDay) {
                if (m.dayOffset != answer.dayOffset || m.days != answer.days || m.date != answer.date || m.week != answer.week) return null
            } else {
                m.dayOffset = answer.dayOffset
                m.days += answer.days
                m.repeats = answer.repeats
                m.date = answer.date
                m.week = answer.week
                m.fromTomorrow = answer.fromTomorrow
            }
        }
        return m.takeIf { it.agrees() }
    }

    private companion object {
        const val ALL_DAY_HINT = " اگر ساعتش مهم نیست، بگویید «تمام روز»."
        const val DAY_OF_NEXT_WEEK = "کدام روز هفتهٔ بعد؟"
        const val WHEN = "کی یادتان بیندازم؟ روز یا ساعت را بگویید."
        val CANCEL = Lexicon.w("لغو لغوش کنسل کنسلش بیخیال بیخیالش ولش")
        val LATER = Lexicon.w("دیگه دیگر بعد")
        /** Joined, and after [Tokenizer] has made "ساعتش" into "ساعت". */
        val ALL_DAY = Lexicon.w(
            "تمامروز کلروز همهروز تمومروز فرقینداره فرقینمیکنه فرقنداره فرقنمیکنه مهمنیست بدونساعت ساعتنداره نمیدونم ساعتمهمنیست " +
                "ساعتفرقینداره ساعتفرقینمیکنه",
        )
        val WEEKDAYS = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")
        val PART_NAMES = mapOf(
            Part.MORNING to "صبح", Part.NOON to "ظهر", Part.AFTERNOON to "بعدازظهر", Part.NIGHT to "شب", Part.MIDNIGHT to "نیمه‌شب",
        )
    }
}
