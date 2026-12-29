package app.farman.nlu

import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.Channel
import app.farman.core.Command
import app.farman.core.LevelChange
import app.farman.core.MediaAction
import app.farman.core.Option
import app.farman.core.Question
import app.farman.core.Recipient
import app.farman.core.SettingsPage
import app.farman.nlu.Lexicon.w

/**
 * The rules for one segment. Each either explains every word or gives null.
 *
 * @param first the segment starts the utterance
 * @param last the segment reaches the end of the utterance, so free text may follow
 * @param following the words after the segment
 * @param commandFollows whether another command starts after a conjunction beyond the given word of this segment
 */
internal class Rules(
    private val text: String,
    private val all: List<Token>,
    private val first: Boolean,
    private val last: Boolean,
    private val following: List<Token>,
    private val commandFollows: (Int) -> Boolean,
) {
    /** Without polite and other empty words. */
    private val ts = all.filterIndexed { i, _ -> !isFiller(i) }
    private val keys = ts.map { it.key }
    /** "کولر رو روشن و چراغ رو خاموش کن" */
    private val sharesVerb = following.firstOrNull()?.key == "و"

    /** Set for a reminder whose text comes last: the same one about something else. */
    var remindOf: ((String) -> Command?)? = null
        private set

    fun match(): List<Command>? {
        message()?.let { return it }
        if (ts.isEmpty()) return null
        val reminding = all.indices.firstOrNull(::startsReminder)
        if (reminding != null) return reminder(reminding)?.let(::listOf)
        call()?.let { return it }
        val single = question() ?: alarmOrTimer() ?: showAlarms() ?: photo() ?: flashlight() ?: settings() ?: volume()
            ?: brightness() ?: media() ?: airConditioner() ?: search() ?: navigate()
        if (single != null) return listOf(single)
        return devices() ?: openApp()?.let(::listOf)
    }

    // region helpers

    private fun isFiller(i: Int): Boolean {
        val key = all[i].key
        return when (key) {
            // "یه هفته دیگه" is not "هفته دیگه"
            "یه" -> all.getOrNull(i + 1)?.key.let { it !in COUNTED && it != WEEK }
            // "یک زنگ بزن", but "ساعت یک زنگ بذار"
            "یک" -> all.getOrNull(i + 1)?.key in COUNTABLE && all.getOrNull(i - 1)?.key.let { it == null || it !in BEFORE_NUMBER && !Numbers.isNumeric(it) }
            LATER -> all.getOrNull(i - 1)?.key.let { it !in COUNTED && it !in LONG_UNITS }
            "که" -> all.getOrNull(i - 1)?.key.let { it != null && it.startsWith(WANT) }
            else -> key in Lexicon.filler
        }
    }

    /** Free text from [t] to the end, as spoken. */
    private fun rawFrom(t: Token) = withoutStop(PersianText.normalizeLetters(text.substring(t.start)).trim().trimEnd('»', '"', '”').trim())

    /** The recogniser closes every sentence with a full stop nobody said. */
    private fun withoutStop(s: String) = if (s.endsWith(".") && !s.endsWith("..")) s.dropLast(1).trimEnd() else s

    private fun raw(span: List<Token>) = PersianText.normalizeLetters(text.substring(span.first().start, span.last().end)).trim()
    private fun norm(span: List<Token>) = span.joinToString(" ") { it.norm }

    private class Heard(val who: List<Recipient>, val end: Int)

    /** People or a number starting at [from] of [list]; null if there is none or it does not look like one. */
    private fun recipient(list: List<Token>, from: Int): Heard? {
        var i = from
        if (list.getOrNull(i)?.key in Lexicon.numberNoun || list.getOrNull(i)?.key in Lexicon.phoneDevice) {
            if (i + 1 < list.size && !Lexicon.endsName(list[i + 1].key) || Numbers.isNumeric(list.getOrNull(i + 1)?.key.orEmpty())) i++
        }
        val keys = list.map { it.key }
        val runEnd = Phone.runEnd(keys, i)
        if (runEnd > i && (runEnd == list.size || Lexicon.endsName(keys[runEnd]))) {
            val run = keys.subList(i, runEnd)
            Phone.parse(run)?.let { return Heard(listOf(Recipient.Number(it)), runEnd) }
            if (run.size > 1 || run[0].length > 2) return null
        }
        var end = i
        // "پیام" is also a man's name.
        if (keys.getOrNull(i) == "پیام" && (keys.getOrNull(i + 1) in CALL_NOUN || keys.getOrNull(i + 1) == "پیام")) end++
        else while (end < list.size && (!Lexicon.endsName(keys[end]) || People.isNamePart(keys, i, end))) end++
        while (end > i && (keys[end - 1] == "و" || keys[end - 1] in Lexicon.filler)) end--
        var begin = i
        while (begin < end && (keys[begin] == "و" || keys[begin] in Lexicon.filler)) begin++
        if (end <= begin) return null
        val names = People.split(list.subList(begin, end)) ?: return null
        for (span in names) {
            if (span.size > 5) return null
            if (span.all { Numbers.isNumeric(it.key) || it.key in Lexicon.titles && span.size == 1 && it.key.length < 3 }) return null
        }
        return Heard(names.map { Recipient.Name(norm(it)) }, end)
    }

    /** Like [recipient], and on through "به علی و به مریم". */
    private fun recipients(list: List<Token>, from: Int): Heard? {
        var heard = recipient(list, from) ?: return null
        while (list.getOrNull(heard.end)?.key == "و" && list.getOrNull(heard.end + 1)?.key == list[from - 1].key) {
            val more = recipient(list, heard.end + 2) ?: return null
            heard = Heard(heard.who + more.who, more.end)
        }
        return heard
    }

    /** Words of a device, app or place name; null if a verb, a condition or the like is among them. */
    private fun plainName(span: List<Token>, max: Int): String? {
        if (span.isEmpty() || span.size > max) return null
        if (span.any { Lexicon.endsName(it.key) && it.key !in NAME_EXCEPTIONS }) return null
        if (span.first().key == "و" || span.last().key == "و") return null
        return norm(span)
    }

    /** Marks words as explained; [complete] is true when nothing but [glue] is left. */
    private inner class Slots {
        val used = BooleanArray(ts.size)
        fun find(set: Set<String>): Int = ts.indices.firstOrNull { !used[it] && keys[it] in set } ?: -1
        fun take(set: Set<String>): Boolean {
            val i = find(set)
            if (i >= 0) used[i] = true
            return i >= 0
        }
        fun takeKey(set: Set<String>): String? {
            val i = find(set)
            if (i < 0) return null
            used[i] = true
            return keys[i]
        }
        fun has(set: Set<String>) = find(set) >= 0
        fun number(): Int? {
            for (i in ts.indices) {
                if (used[i]) continue
                val n = Numbers.read(keys, i) ?: continue
                if (keys[i] == "یه" && keys.getOrNull(i + 1) !in UNIT_AFTER_ONE) continue
                for (j in i until n.next) used[j] = true
                return n.value
            }
            return null
        }
        fun complete(glue: Set<String>) = ts.indices.all { used[it] || keys[it] in glue }
        /** Exactly one verb, taken from [allowed]. */
        fun verb(allowed: Set<String>): String? {
            val at = ts.indices.filter { keys[it] in Lexicon.verbs }
            if (at.size != 1 || keys[at[0]] !in allowed) return null
            used[at[0]] = true
            return keys[at[0]]
        }
    }

    // endregion

    // region messages and calls

    private fun message(): List<Command>? {
        var who: List<Recipient>? = null
        var channel: Channel? = null
        var noun = false
        var verb = false
        var said = false
        var p = 0
        fun key(i: Int) = all.getOrNull(i)?.key
        fun result(bodyAt: Int): List<Command>? {
            val names = who ?: return null
            val rest = all.drop(bodyAt)
            val empty = rest.isEmpty() || rest.all { it.key in POLITE }
            if (!empty && !last) return null
            val body = if (empty) null else rawFrom(rest.first())
            return names.map { Command.SendMessage(it, body, channel ?: Channel.SMS) }
        }
        /** Index of the first word of the text if "که / بگو / و بهش بگو / با این متن" stands at [at], else -1. */
        fun afterMarker(at: Int): Int {
            var i = at
            var marked = false
            if (key(i) == "و" && (key(i + 1) in SAY || key(i + 1) in TO_THEM && key(i + 2) in SAY)) i++
            while (true) {
                when {
                    key(i) == "که" -> i++
                    key(i) in SAY && !all[i].present -> i++
                    key(i) in TO_THEM && (marked || key(i + 1) in SAY) -> i++
                    key(i) == "با" && key(i + 1) in CONTENT -> i += 2
                    key(i) == "با" && key(i + 1) == THIS && key(i + 2) in CONTENT -> i += 3
                    else -> return if (marked) i else -1
                }
                marked = true
            }
        }
        while (p < all.size) {
            val k = all[p].key
            if (verb && who != null) {
                val marked = afterMarker(p)
                if (marked >= 0) return result(marked)
                val ch = channelAt(p)
                if (ch != null && channel == null && (p + ch.second >= all.size || afterMarker(p + ch.second) >= 0)) {
                    channel = ch.first
                    p += ch.second
                    continue
                }
                // "پیام بده نه ولش کن" takes it back; "بگو نه" is a text
                if (k in Lexicon.connector || !said && (k in Lexicon.negative || k == "یا")) return null
                return result(p)
            }
            if (isFiller(p)) {
                p++
                continue
            }
            val ch = channelAt(p)
            when {
                ch != null && channel == null && k != Lexicon.channelSms -> {
                    channel = ch.first
                    // "به علی واتساپ بده"
                    if (ch.second == 1) noun = true
                    p += ch.second
                }
                k in Lexicon.prepositions && k != "با" -> {
                    if (who != null) return null
                    val heard = (if (verb) recipient(all, p + 1) else recipients(all, p + 1)) ?: return null
                    // After the verb nothing marks where a name ends: "پیام بده به علی دیر میام"
                    if (verb && heard.end < all.size && afterMarker(heard.end) < 0 && channelAt(heard.end) == null &&
                        all[heard.end].key !in OPENERS && heard.who[0] is Recipient.Name
                    ) return null
                    who = heard.who
                    p = heard.end
                }
                k == "با" && key(p + 1) == Lexicon.channelSms -> { noun = true; p += 2 }
                k in Lexicon.message -> {
                    noun = true
                    p++
                    val quoted = quotedBody(p, who, channel)
                    if (quoted != null) return quoted
                }
                k in SAY -> {
                    if (all[p].present) return null
                    verb = true
                    said = true
                    p++
                }
                k in SEND && noun -> {
                    if (all[p].present) return null
                    verb = true
                    p++
                }
                k == "ارسال" && noun && key(p + 1) == "کن" -> { verb = true; p += 2 }
                else -> return null
            }
        }
        return if (verb) result(p) else null
    }

    /** "تو واتساپ", "از طریق تلگرام", "واتساپ" and how many words that is. */
    private fun channelAt(at: Int): Pair<Channel, Int>? {
        var i = at
        val k = all.getOrNull(i)?.key ?: return null
        if (k in CHANNEL_LEAD) i++
        if (k == "از" && all.getOrNull(i)?.key == THROUGH) i++
        val channel = when (all.getOrNull(i)?.key) {
            Lexicon.channelWhatsapp -> Channel.WHATSAPP
            Lexicon.channelTelegram -> Channel.TELEGRAM
            Lexicon.channelSms -> Channel.SMS
            else -> return null
        }
        return channel to i + 1 - at
    }

    /** "پیام رسیدم رو برای علی بفرست": the text stands before the object marker. */
    private fun quotedBody(from: Int, known: List<Recipient>?, channel: Channel?): List<Command>? {
        val marker = (from until all.size).lastOrNull { all[it].key in Lexicon.objectMarker } ?: return null
        val body = all.subList(from, marker)
        if (body.none { Lexicon.isSentenceWord(it.key) } || body.any { it.key in Lexicon.negative || it.key in Lexicon.verbs }) return null
        val rest = all.subList(marker + 1, all.size).filter { it.key !in Lexicon.filler }
        var who = known
        var p = 0
        if (rest.getOrNull(0)?.key in Lexicon.prepositions) {
            if (who != null) return null
            val heard = recipients(rest, 1) ?: return null
            who = heard.who
            p = heard.end
        }
        if (who == null || p != rest.size - 1 || rest[p].key !in SEND) return null
        return who.map { Command.SendMessage(it, raw(body), channel ?: Channel.SMS) }
    }

    private fun call(): List<Command>? {
        if (ts.any { it.present }) return null
        directDial()?.let { return listOf(it) }
        var who: List<Recipient>? = null
        var noun: String? = null
        var nounAt = -1
        var verb = false
        var p = 0
        while (p < ts.size) {
            val k = keys[p]
            when {
                k in Lexicon.callPrepositions && who == null -> {
                    val heard = recipients(ts, p + 1) ?: return null
                    who = heard.who
                    if (nounAt == p - 1 && nounAt >= 0) nounAt = NEXT_TO_NAME
                    p = heard.end
                }
                k in CALL_NOUN && noun == null -> {
                    noun = k
                    nounAt = p
                    p++
                }
                k in Lexicon.objectMarker && noun == "تماس" && !verb -> p++
                k == ESTABLISH && noun == "تماس" && keys.getOrNull(p + 1) == "کن" && !verb -> { verb = true; p += 2 }
                noun != null && !verb && k in CALL_VERBS.getValue(noun) -> {
                    verb = true
                    p++
                }
                verb && who == null -> { // "زنگ بزن علی"
                    val heard = recipient(ts, p) ?: return null
                    if (heard.end != ts.size) return null
                    who = heard.who
                    p = heard.end
                }
                else -> return null
            }
        }
        if (who == null || noun == null) return null
        // "تماس با علی" is enough of a command, "به علی زنگ" is not.
        if (!verb && nounAt != NEXT_TO_NAME) return null
        return who.map(Command::Call)
    }

    /** "شماره علی رو بگیر", "۰۹۱۲… رو بگیر", "مامان رو بگیر"; "تاکسی رو بگیر" is no call. */
    private fun directDial(): Command? {
        val end = ts.size - 1
        if (end < 1 || keys[end] != "بگیر") return null
        val marker = keys[end - 1] in Lexicon.objectMarker
        val heard = recipient(ts, 0) ?: return null
        val who = heard.who.singleOrNull() ?: return null
        if (heard.end != if (marker) end - 1 else end) return null
        val number = keys[0] in Lexicon.numberNoun
        return when {
            who is Recipient.Number -> Command.Call(who)
            number && ts.size > 2 -> Command.Call(who)
            marker && (keys[0] in Lexicon.kin || keys[0] in Lexicon.titles && end > 2) -> Command.Call(who)
            else -> null
        }
    }

    // endregion

    // region alarms and timers

    private fun alarmOrTimer(): Command? {
        val s = Slots()
        val timerNoun = s.take(TIMER)
        // "خبرم کن" is about anything; an alarm or being woken is about getting up
        val waking = keys.any { it in Lexicon.waking || it in ALARM_NOUN || it == WIND } || isClockSetting()
        var trigger = timerNoun
        if (!trigger) {
            val i = ts.indices.firstOrNull { keys[it] in NOTIFY && keys.getOrNull(it + 1) == "کن" } ?: -1
            when {
                i >= 0 -> { s.used[i] = true; s.used[i + 1] = true; trigger = true }
                s.has(NEWS) && ts.last().key == "بده" -> {
                    s.take(NEWS); s.take(GIVE); s.take(TO_ME); trigger = true
                }
                s.has(WAKE_UP) && s.has(BECOME) && all.any { it.key.startsWith(WANT) } -> {
                    s.take(WAKE_UP); s.take(BECOME); trigger = true
                }
                s.has(ALARM_NOUN) || keys.any { it == WIND } || isClockSetting() -> {
                    s.take(ALARM_NOUN)
                    // "ساعت رو کوک کن برای شش": the clock itself, not the hour
                    if (!s.used.any { it }) {
                        val clock = ts.indices.firstOrNull { keys[it] == CLOCK && keys.getOrNull(it + 1) in Lexicon.objectMarker }
                        if (clock != null) { s.used[clock] = true; s.used[clock + 1] = true }
                    }
                    if (!setVerb(s)) return null
                    trigger = true
                }
            }
        } else if (keys.any { it in Lexicon.verbs } && !setVerb(s)) {
            return null
        }
        if (!trigger) return null

        var rest = ts.filterIndexed { i, _ -> !s.used[i] }
        var label: String? = null
        val forWhat = rest.indices.firstOrNull { i ->
            rest[i].key in FOR && i + 1 < rest.size && !Numbers.isNumeric(rest[i + 1].key) && rest[i + 1].key !in Lexicon.time &&
                rest[i + 1].key !in WHEN && TimeParser.moment(rest, i + 1, strict = false)?.end == i + 1
        }
        if (forWhat != null) {
            var e = forWhat + 1
            while (e < rest.size && !Lexicon.endsName(rest[e].key) && !Numbers.isNumeric(rest[e].key) && rest[e].key !in WHEN &&
                !TimeParser.startsDate(rest, e)
            ) e++
            if (e - forWhat - 1 !in 1..3) return null
            label = norm(rest.subList(forWhat + 1, e))
            rest = rest.subList(0, forWhat) + rest.subList(e, rest.size)
        }

        countdown(rest, needsLater = !timerNoun)?.let { return Command.SetTimer(it, label) }
        if (timerNoun) return null
        val m = TimeParser.moment(rest, 0, strict = false) ?: return null
        if (rest.drop(m.end).any { it.key !in TimeParser.glue }) return null
        return Schedule(label, alarm = true, waking).command(m)
    }

    /** "زنگ‌هامو نشون بده". A single "زنگ" is also a door bell and a ringtone. */
    private fun showAlarms(): Command? {
        val s = Slots()
        val several = s.take(Lexicon.alarms)
        if (!several && !s.take(ALARM)) return null
        s.take(ALARM_LIST)
        val shown = s.take(SHOW) && s.verb(GIVE) != null || s.take(OPEN) && s.verb(DO) != null || s.verb(BRING) != null ||
            several && (s.take(HAVE) && s.take(WHICH) || all.last().key == LET_ME_SEE)
        return Command.ShowAlarms.takeIf { shown && s.complete(ALARMS_GLUE) }
    }

    private fun isClockSetting() = keys.contains(CLOCK) && keys.contains(ADJUST) &&
        ts.indices.any { keys[it] == CLOCK && keys.getOrNull(it + 1) in Lexicon.objectMarker }

    private fun setVerb(s: Slots): Boolean {
        val v = s.verb(SET_VERBS) ?: return false
        if (v == "کن") return s.take(SET_WORDS)
        s.take(SET_WORDS)
        return true
    }

    /** Seconds, if [rest] is a duration and nothing else. */
    private fun countdown(rest: List<Token>, needsLater: Boolean): Int? {
        var i = 0
        while (i < rest.size && TimeParser.duration(rest, i) == null && rest[i].key in DURATION_LEAD) i++
        val d = TimeParser.duration(rest, i) ?: return null
        var end = d.next
        var later = false
        while (end < rest.size && rest[end].key in AFTER) { later = true; end++ }
        if (needsLater && !later) return null
        if (rest.drop(end).any { it.key !in Lexicon.objectMarker && it.key !in ME }) return null
        return d.seconds
    }

    private fun startsReminder(i: Int) =
        all[i].key == REMIND_ME && all.getOrNull(i + 1)?.key in REMIND_VERBS || all[i].key == REMINDING && all.getOrNull(i + 1)?.key == "کن"

    /**
     * "فردا ساعت پنج یادم بنداز قرص بخورم" with the verb at [at]; day and time may stand on either side of it. What to be
     * reminded of is free text, except that a day or time in it that could be meant for the reminder makes the whole unclear.
     */
    private fun reminder(at: Int): Command? {
        val toMe = all.getOrNull(at - 1)?.key.let { it in TO_ME || it in ME } || all.getOrNull(at + 2)?.key in TO_ME || all[at].key == REMIND_ME
        val before = all.subList(0, at).filterIndexed { i, t ->
            !isFiller(i) && t.key !in ME && t.key !in TO_ME && !(t.key == "به" && all[i + 1].key in ME)
        }
        val after = all.drop(at + 2).dropWhile { it.key in REMINDER_LEAD }
        if (after.isEmpty() && before.lastOrNull()?.key in Lexicon.objectMarker) return reminderOf(before.dropLast(1))

        countdown(before, needsLater = true)?.let { return remindIn(it, after) }
        val m = TimeParser.moment(before, 0, strict = false) ?: return null
        if (before.drop(m.end).any { it.key !in if (m.end == 0) SURELY else TimeParser.glue }) return null
        if (m.end == 0) {
            val d = TimeParser.duration(after, if (after.getOrNull(0)?.key == "تا") 1 else 0)
            if (d != null && after.getOrNull(d.next)?.key in AFTER) {
                return if (after.getOrNull(d.next + 1)?.key == "از") null else remindIn(d.seconds, after.drop(d.next + 1))
            }
        }
        // "فردا ساعت پنج یادم بنداز جمعه بلیط بگیرم": everything is said, so "جمعه" is part of the text
        if (m.hour >= 0 && m.namesDay) return remindAt(m, reminderText(after))
        m.end = 0
        val dayOpen = m.hour < 0
        TimeParser.moment(after, 0, strict = true, m) ?: return null
        // "ساعت پنج یادم بنداز فردا نون بخرم": today at five, or tomorrow?
        if (!dayOpen && m.namesDay) return null
        val text = reminderText(after.drop(m.end))
        if (!toMe && text.words.firstOrNull()?.key == "به" && (text.words.any { it.key == "که" } || text.words.none(::isFirstPerson))) return null
        if (text.words.isNotEmpty() && leavesTimeOut(text.words, m)) return timeAtEnd(text, m)
        if (text.valid && m.hour < 0 && !m.namesDay && !m.tonight && mentionsTime(text.words)) {
            remindOf = { Schedule(it).whenQuestion() }
            return Schedule(text.text).whenQuestion()
        }
        return remindAt(m, text)
    }

    /**
     * "یادم بنداز برم دکتر فردا ساعت پنج". Behind "بگم", a noun or "برای" the time may as well belong to the text, and then
     * the user is asked. [m] is what was said before the text.
     */
    private fun timeAtEnd(text: ReminderText, m: TimeParser.Moment): Command? {
        val words = text.words
        if (!text.valid || text.text == null || m.hour >= 0) return null
        for (i in 1..words.lastIndex) {
            val key = words[i].key
            if (key in TimeParser.glue && key !in BEFORE_TIME) continue
            val wait = TimeParser.duration(words, i)?.takeIf { it.next == words.lastIndex && words.last().key in AFTER }
            val at = if (wait == null) TimeParser.moment(words, i, strict = true, m.copy())?.takeIf { it.end == words.size } else null
            if (wait == null && at == null) continue
            if (wait != null && (m.namesDay || m.part != null)) return null
            val before = words.subList(0, i)
            val previous = before.last().key
            if (previous in NOT_BEFORE_TIME || Numbers.isNumeric(previous) || leavesTimeOut(before, m)) return null
            val short = raw(before)
            remindOf = { t -> if (wait != null) Command.SetTimer(wait.seconds, t) else Schedule(t).command(at!!) }
            val timed = remindOf!!(short) ?: return null
            if (key !in FOR && endsBeforeTime(before)) return timed
            val untimed = Schedule(text.text).command(m) ?: return null
            // Whatever follows could not be told apart either.
            if (!last) return null
            return Command.Unclear(
                "«${raw(words.subList(i, words.size))}» زمان یادآوری است یا جزو متن آن؟",
                listOf(Option("زمان یادآوری", null, timed), Option("جزو متن", "«${text.text}»", untimed)),
            )
        }
        return null
    }

    /** Whether nothing in [words] can take a time after it: "به علی زنگ بزنم", "برم دکتر", but not "بلیط بگیرم". */
    private fun endsBeforeTime(words: List<Token>): Boolean {
        val keys = words.map { it.key }
        if (keys.any { it in SAYING || it in BOOKING }) return false
        val verb = words.indexOfLast(::isFirstPerson)
        if (verb < 0) return false
        val rest = keys.drop(verb + 1)
        return rest.isEmpty() || keys[verb] in GOING && rest.size <= 3 && rest[0] !in Lexicon.prepositions ||
            rest.size == 2 && rest[0] in Lexicon.prepositions && (rest[1] in People.firstNames || rest[1] in Lexicon.kin)
    }

    /** "جلسه ساعت پنجه" */
    private fun mentionsTime(words: List<Token>) = words.indices.any { i ->
        val next = words.getOrNull(i + 1)?.key.orEmpty()
        words[i].key == CLOCK && (Numbers.isNumeric(next) || ':' in next || next.endsWith("ه") && Numbers.isNumeric(next.dropLast(1)))
    }

    /** "فردا ساعت پنج جلسه رو یادم بنداز" */
    private fun reminderOf(words: List<Token>): Command? {
        val d = TimeParser.duration(words, 0)
        val later = d != null && words.getOrNull(d.next)?.key in AFTER
        val m = if (later) TimeParser.Moment() else TimeParser.moment(words, 0, strict = true) ?: return null
        val text = words.drop(if (later) d!!.next + 1 else m.end)
        if (text.size !in 1..6 || text.any { Lexicon.endsName(it.key) && it.key != BUYING }) return null
        if (later) return Command.SetTimer(d!!.seconds, raw(text))
        // Said to the end, so that a command after it is one of its own: no [remindOf].
        return if (leavesTimeOut(text, m)) null else Schedule(raw(text)).command(m)
    }

    /** [text] is null when there are no words, or when [valid] is false. */
    private class ReminderText(val words: List<Token>, val text: String?, val valid: Boolean = true)

    private fun reminderText(rest: List<Token>): ReminderText {
        val words = rest.dropWhile { it.key == "که" || it.key in Lexicon.objectMarker }.dropLastWhile { it.key in THANKS }
        // Without a text a command beside it could be the text: "به علی زنگ بزن ساعت پنج یادم بنداز"
        if (words.all { it.key in POLITE }) return ReminderText(emptyList(), null, valid = first && last)
        val start = words[0].key
        val bad = start in NO_TEXT_START || start in Lexicon.negative && !Numbers.isNumeric(start) || start.startsWith("نمیخوا") ||
            words.any { it.key in TAKEN_BACK } || commandFollows(all.indexOf(words[0])) ||
            !last && (!commandIsApart() || words.any { it.key in Lexicon.verbs } || words.none(::isFirstPerson))
        if (bad) return ReminderText(words, null, valid = false)
        val spoken = if (last && words.last() === all.last()) rawFrom(words[0]) else raw(words)
        return ReminderText(words, spoken.trimEnd('؟', '?', ' '))
    }

    /** "… قرص بخورم و کولر رو روشن کن"; with "بعد" the command may be meant for after the reminder. */
    private fun commandIsApart() = (sharesVerb || following[0].afterBreak) &&
        following.takeWhile { it.key in Lexicon.connector }.all { it.key == "و" }

    private fun remindIn(seconds: Int, after: List<Token>): Command? {
        remindOf = { Command.SetTimer(seconds, it) }
        return reminderText(after).takeIf { it.valid }?.let { Command.SetTimer(seconds, it.text) }
    }

    private fun remindAt(m: TimeParser.Moment, text: ReminderText): Command? {
        remindOf = { Schedule(it).command(m) }
        return if (text.valid) Schedule(text.text).command(m) else null
    }

    private fun isFirstPerson(t: Token) = t.key.endsWith("م") && t.key !in NOT_FIRST_PERSON &&
        (t.key in Lexicon.firstPerson || t.key in Lexicon.talk || t.key.startsWith("ب"))

    /**
     * Whether [words] name a day or time that [m] lacks: "یادم بنداز قرصمو جمعه بخورم". After "بگم" it is what will be said,
     * unless it stands at the very end.
     */
    private fun leavesTimeOut(words: List<Token>, m: TimeParser.Moment): Boolean {
        val keys = words.map { it.key }
        val hasDay = m.namesDay || m.tonight
        val hasTime = m.hour >= 0
        if (!hasTime && Numbers.isNumeric(keys[0]) && keys[0] != "یه" && keys.getOrNull(1) !in COUNTERS) return true
        if (!hasTime && keys[0] in RELATIVE) return true // "بعد کلاس"
        val saying = keys.indexOfFirst { it in SAYING }
        if (saying >= 0 && (saying + 1..keys.lastIndex).any { TimeParser.moment(words, it, strict = false)?.end == keys.size }) return true
        for (i in 0..if (saying < 0) keys.lastIndex else saying) {
            val k = keys[i]
            val next = keys.getOrNull(i + 1)
            val previous = keys.getOrNull(i - 1).orEmpty()
            val numbered = Numbers.isNumeric(previous) || previous in ORDINALS || previous in FIRST_OR_LAST
            val day = k in DAY_WORDS || Lexicon.weekday(k) != null || k in ORDINALS || k in LONG_UNITS && next in RELATIVE ||
                k in MONTHS && numbered || k in DATE_LEAD && Numbers.isNumeric(next.orEmpty()) || k == A_LITTLE && previous == "و" ||
                k == ORDINAL_ENDING && Numbers.isNumeric(previous)
            if (day && !hasDay) return true
            if (hasTime) continue
            if (k == CLOCK && Numbers.isNumeric(next.orEmpty()) || ':' in k || k in Lexicon.partOfDay && k !in PART_NAMES) return true
            if (k in ROUGHLY && Numbers.isNumeric(next.orEmpty())) return true
            if (k in COUNTED && next in RELATIVE || k in CONDITIONS || k in RELATIVE && next == "از") return true
        }
        return false
    }

    // endregion

    // region phone

    private fun question(): Command? {
        fun only(words: Set<String>) = keys.all { it in words || it in ASK_GLUE }
        val asks = keys.any { it in ASKING }
        if (keys.any { it in CLOCK_QUESTION } && only(CLOCK_QUESTION)) return Command.Ask(Question.TIME)
        if (CLOCK in keys && only(TIME_WORDS) && (asks || TELL in keys)) return Command.Ask(Question.TIME)
        val day = keys.any { it in DATE_WORDS }
        if (day && only(DATE_WORDS) && (asks || TELL in keys || keys.any { it in DATE_QUESTION })) return Command.Ask(Question.DATE)
        val battery = keys.any { it in BATTERY }
        if (battery && only(BATTERY_WORDS) && (asks || TELL in keys)) return Command.Ask(Question.BATTERY)
        return null
    }

    private fun photo(): Command? {
        val s = Slots()
        if (!s.take(PHOTO) || s.verb(PHOTO_VERBS) == null) return null
        return Command.TakePhoto.takeIf { s.complete(PHOTO_GLUE) }
    }

    private fun flashlight(): Command? {
        val s = Slots()
        val torch = s.take(TORCH)
        if (!torch && !(s.take(LAMP) && s.has(Lexicon.phoneDevice))) return null
        val on = switch(s) ?: return null
        return Command.Flashlight(on).takeIf { s.complete(Lexicon.phoneDevice + Lexicon.objectMarker) }
    }

    /** On or off with its verb, both marked as used. */
    private fun switch(s: Slots): Boolean? {
        val on = s.take(Lexicon.turnOn)
        val off = !on && s.take(Lexicon.turnOff)
        if (!on && !off) return null
        if (keys.none { it in Lexicon.verbs } && sharesVerb) return on
        return on.takeIf { s.verb(DO) != null }
    }

    private fun settings(): Command? {
        val s = Slots()
        val explicit = s.take(SETTINGS)
        val page = when {
            s.take(WIFI) -> SettingsPage.WIFI
            s.take(BLUETOOTH) -> SettingsPage.BLUETOOTH
            s.take(HOTSPOT) -> SettingsPage.HOTSPOT
            s.take(LOCATION) -> SettingsPage.LOCATION
            s.take(FLIGHT) -> if (explicit || s.take(MODE)) SettingsPage.AIRPLANE else return null
            s.take(DATA) -> { s.take(DATA); SettingsPage.MOBILE_DATA }
            !explicit -> return null
            s.take(BATTERY) -> SettingsPage.BATTERY
            s.take(DISPLAY) -> { s.take(DISPLAY); SettingsPage.DISPLAY }
            s.take(SOUND) -> SettingsPage.SOUND
            else -> SettingsPage.MAIN
        }
        s.take(MODE)
        val switched = s.take(Lexicon.turnOn) || s.take(Lexicon.turnOff) || s.take(OPEN)
        val v = s.verb(SETTINGS_VERBS)
        if (v == null && !(switched && sharesVerb && keys.none { it in Lexicon.verbs })) return null
        if (v == "کن" && !switched) return null
        if (v == PUT && page != SettingsPage.AIRPLANE) return null
        if (v == "بده" && !s.take(SHOW)) return null
        return Command.OpenSettings(page).takeIf { s.complete(SETTINGS_GLUE) }
    }

    private fun volume(): Command? {
        val s = Slots()
        val silent = s.take(SILENT)
        val sound = s.take(SOUND)
        if (!sound && !silent) return null
        if (silent) {
            val leaving = keys.contains("از") && (s.verb(LEAVE) != null || s.take(OUT) && s.verb(DO) != null)
            if (leaving) return Command.Volume(LevelChange.Unmute).takeIf { s.complete(SILENT_GLUE + "از") }
            if (s.verb(PUT_OR_DO) == null) return null
            return Command.Volume(LevelChange.Mute).takeIf { s.complete(SILENT_GLUE) }
        }
        if (s.take(Lexicon.turnOff)) {
            if (s.verb(DO) == null) return null
            return Command.Volume(LevelChange.Mute).takeIf { s.complete(SOUND_GLUE) }
        }
        if (s.has(CLOSE)) return Command.Volume(LevelChange.Mute).takeIf { s.verb(CLOSE) != null && s.complete(SOUND_GLUE) }
        if (s.take(Lexicon.turnOn) || s.take(OPEN)) {
            if (s.verb(DO) == null) return null
            return Command.Volume(LevelChange.Unmute).takeIf { s.complete(SOUND_GLUE) }
        }
        return level(s, SOUND_GLUE)?.let(Command::Volume)
    }

    private fun brightness(): Command? {
        val s = Slots()
        if (!s.take(LIGHT)) {
            // "صفحه رو روشن‌تر کن"
            if (!s.take(SCREEN)) return null
            val up = s.take(BRIGHTER)
            if (!up && !s.take(DARKER) || s.verb(DO) == null || !s.complete(SCREEN_GLUE)) return null
            return Command.Brightness(if (up) LevelChange.Up else LevelChange.Down)
        }
        return level(s, SCREEN_GLUE)?.let(Command::Brightness)
    }

    private fun level(s: Slots, glue: Set<String>): LevelChange? {
        val number = s.number()
        val percent = s.take(PERCENT)
        val half = s.take(HALF)
        val toEnd = s.take(END)
        val max = s.take(MAXIMUM)
        val min = !max && s.take(MINIMUM)
        val up = s.take(Lexicon.up)
        val down = !up && s.take(Lexicon.down)
        if (s.verb(LEVEL_VERBS) == null || !s.complete(glue)) return null
        return when {
            number != null -> when {
                number !in 0..100 || half || toEnd || max || min -> null
                // "ده درصد زیاد کن" changes by, "تا ده درصد" changes to
                (up || down) && "تا" !in keys -> if (up) LevelChange.Up else LevelChange.Down
                else -> LevelChange.Percent(number)
            }
            percent -> null
            half -> LevelChange.Percent(50).takeIf { !up && !down }
            max || toEnd && up -> LevelChange.Max
            min || toEnd && down -> LevelChange.Min
            toEnd -> null
            up -> LevelChange.Up
            down -> LevelChange.Down
            else -> null
        }
    }

    private fun media(): Command? {
        val s = Slots()
        val noun = s.take(MUSIC)
        if (noun) s.take(MUSIC)
        fun result(action: MediaAction) = Command.Media(action).takeIf { s.complete(MEDIA_GLUE) }
        if (s.take(NEXT) || noun && s.take(LATER_ONE)) {
            s.take(PLAYING)
            if (keys.any { it in Lexicon.verbs } && s.verb(TRACK_VERBS) == null) return null
            return result(MediaAction.NEXT)
        }
        if (s.take(PREVIOUS)) {
            s.take(PLAYING)
            if (keys.any { it in Lexicon.verbs } && s.verb(TRACK_VERBS) == null) return null
            return result(MediaAction.PREVIOUS)
        }
        if (noun && s.take(CHANGE)) return if (s.verb(DO) != null) result(MediaAction.NEXT) else null
        if (s.take(PAUSE_WORDS) || noun && s.take(Lexicon.turnOff)) return if (s.verb(DO) != null) result(MediaAction.PAUSE) else null
        if (noun && s.has(HOLD)) return if (s.verb(HOLD) != null) result(MediaAction.PAUSE) else null
        if (s.take(PLAYING) || noun && keys.contains("پخش") && keys.last() == "کن") {
            return if (s.verb(DO) != null) result(MediaAction.PLAY) else null
        }
        if (noun && s.take(CONTINUE)) return if (s.verb(GIVE) != null) result(MediaAction.PLAY) else null
        if (noun && s.verb(PLAY_VERBS) != null) return result(MediaAction.PLAY)
        return null
    }

    // endregion

    // region home

    /** End of the room that starts at [at]: "اتاق خواب", "آشپزخونه", "طبقه بالا". */
    private fun roomEnd(at: Int): Int {
        var end = at + 1
        if (keys[at] !in Lexicon.roomWithName) return end
        val floor = keys[at] == FLOOR
        while (end < ts.size && end - at <= 3) {
            val k = keys[end]
            if (floor && end == at + 1 && (k in UPSTAIRS || Numbers.isNumeric(k))) { end++; break }
            if (k == "و" || k in Lexicon.deviceNoun || k in Lexicon.acNoun || Numbers.isNumeric(k) || Lexicon.endsName(k)) break
            end++
        }
        return end
    }

    private fun airConditioner(): Command? {
        val s = Slots()
        val named = s.find(Lexicon.acNoun)
        if (named >= 0) {
            s.used[named] = true
            if (keys.getOrNull(named + 1) in AC_KIND) s.used[named + 1] = true
        }
        var room: String? = null
        val r = s.find(Lexicon.room)
        if (r >= 0) {
            if (named < 0) return null
            val end = roomEnd(r)
            room = norm(ts.subList(r, end))
            for (i in r until end) s.used[i] = true
        }
        val aboutTemperature = s.take(TEMPERATURE)
        val swing = s.take(SWING)
        val wind = s.has(WIND_WORDS)

        // Without "کولر" only wording that fits nothing else in the house is accepted.
        val implied = aboutTemperature || swing || s.has(Lexicon.colder) || s.has(Lexicon.warmer) || s.has(DEGREE) ||
            wind && WIND_NOUN in keys || keys.any { it == PUT } && keys.any { it in Lexicon.on }
        if (named < 0 && !implied) return null

        val shared = sharesVerb && keys.none { it in Lexicon.verbs }
        if (swing) {
            val on = when {
                s.has(TURN) -> { s.verb(TURN) ?: return null; true }
                s.take(FIXED) || s.take(Lexicon.turnOff) -> { s.verb(PUT_OR_DO) ?: if (shared) "" else return null; false }
                s.take(Lexicon.turnOn) -> { s.verb(DO) ?: if (shared) "" else return null; true }
                else -> return null
            }
            return Command.AirConditioner(swing = on, room = room).takeIf { s.complete(AC_GLUE) }
        }

        val number = s.number()
        val degree = s.take(DEGREE)
        val power = if (s.take(Lexicon.turnOn)) true else if (s.take(Lexicon.turnOff)) false else null
        val fanLevel = if (!wind) null else when {
            s.take(FAN_AUTO) -> AcFan.AUTO
            s.take(FAN_MEDIUM) -> AcFan.MEDIUM
            s.take(FAN_HIGH) -> AcFan.HIGH
            s.take(FAN_LOW) -> AcFan.LOW
            else -> null
        }
        if (fanLevel != null) {
            while (s.take(WIND_WORDS)) Unit
            s.take(MODE)
            if (number != null || power != null || s.verb(AC_VERBS) == null) return null
            return Command.AirConditioner(fan = fanLevel, room = room).takeIf { s.complete(AC_GLUE + "تا") }
        }

        val adjusts = keys.any { it == ADJUST }
        val beVerb = !shared && keys.none { it in Lexicon.verbs } && s.take(BE)
        val verb = if (beVerb) PUT else if (shared && power != null) "کن" else s.verb(AC_VERBS + CLOSE) ?: return null
        val placing = verb in PLACE || adjusts || s.has(MODE)
        val mode = when {
            !placing || power != null -> null
            s.take(HEAT) -> AcMode.HEAT
            s.take(COOL) -> AcMode.COOL
            s.take(DRY) -> AcMode.DRY
            s.take(FAN_AUTO) -> AcMode.AUTO
            wind && named >= 0 && s.take(FAN_MODE) -> AcMode.FAN
            else -> null
        }
        val warmer = s.take(Lexicon.warmer)
        val colder = !warmer && s.take(Lexicon.colder)
        val up = !warmer && !colder && s.take(Lexicon.up)
        val down = !warmer && !colder && !up && s.take(Lexicon.down)
        val changes = warmer || colder || up || down
        if (!s.complete(AC_GLUE + if (number != null) setOf("تا") else emptySet())) return null
        if (named < 0 && power != null) return null

        if (verb in CLOSE) return Command.AirConditioner(power = false, room = room).takeIf { named >= 0 && number == null && !changes && power == null }
        if (changes) {
            if (power != null || mode != null || !(aboutTemperature || degree || warmer || colder)) {
                // "کولر رو زیاد کن" could mean the temperature or the fan
                if (power != null || mode != null || named < 0 || number == null) return null
            }
            if (number != null && number in TEMPERATURES) return Command.AirConditioner(temperature = number, room = room)
            val step = number ?: 1
            if (step !in 1..10) return null
            return Command.AirConditioner(temperatureDelta = if (warmer || up) step else -step, room = room)
        }
        if (number != null && number !in TEMPERATURES) return null
        if (number != null && power == false) return null
        if (number != null && named < 0 && !aboutTemperature && !degree && keys.none { it in Lexicon.on }) return null
        if (number != null || mode != null || power != null) {
            if (named < 0 && mode != null && !aboutTemperature) return null
            return Command.AirConditioner(power = power, temperature = number, mode = mode, room = room)
        }
        // "کولر رو بزن"
        return Command.AirConditioner(power = true, room = room).takeIf { verb == "بزن" && named >= 0 && !aboutTemperature && !wind }
    }

    private fun devices(): List<Command>? {
        val s = Slots()
        val on = switch(s) ?: return null
        var span = ts.filterIndexed { i, t -> !s.used[i] && t.key !in Lexicon.objectMarker }
        // The name must be one piece: nothing on both sides of the verb.
        val free = ts.indices.filter { !s.used[it] && keys[it] !in Lexicon.objectMarker }
        if (free.isEmpty() || (free.first()..free.last()).any { it !in free }) return null

        // "تو اتاق خواب چراغ رو روشن کن"
        var sharedRoom: String? = null
        var lead = 0
        if (span[0].key in Lexicon.inside) lead++
        if (span.getOrNull(lead)?.key in Lexicon.room) {
            val end = roomEnd(free[lead]) - free[0]
            if (end >= span.size) return null
            sharedRoom = norm(span.subList(lead, end))
            span = span.subList(end, span.size)
        } else if (lead > 0) return null

        class Part(val name: List<Token>, val room: List<Token>)
        fun part(words: List<Token>): Part {
            val r = words.indexOfFirst { it.key in Lexicon.room }
            if (r < 0) return Part(words, emptyList())
            return Part(words.subList(0, r).dropLastWhile { it.key in Lexicon.inside }, words.subList(r, words.size))
        }
        val pieces = ArrayList<List<Token>>()
        var from = 0
        for (i in 0..span.size) {
            if (i == span.size || span[i].key == "و") {
                if (i == from) return null
                pieces += span.subList(from, i)
                from = i + 1
            }
        }
        val parts = pieces.map(::part)
        val separate = parts.all { it.name.firstOrNull()?.key.let { k -> k in Lexicon.deviceNoun || k in Lexicon.acNoun } }
        val sameInRooms = !separate && parts.first().name.isNotEmpty() && parts.drop(1).all { it.name.isEmpty() }

        fun command(name: List<Token>, room: String?): Command? {
            if (name.isEmpty() || name.any { it.key in Lexicon.notSwitchable }) return null
            if (name[0].key in Lexicon.acNoun && name.drop(1).all { it.key in AC_KIND }) return Command.AirConditioner(power = on, room = room)
            if (name.any { it.key in Lexicon.acNoun }) return null
            return plainName(name, 4)?.let { Command.Device(it, on, room) }
        }
        fun room(p: Part): String? = sharedRoom ?: p.room.takeIf { it.isNotEmpty() }?.let { plainName(it, 4) ?: return null }
        if (parts.any { it.room.isNotEmpty() && (sharedRoom != null || plainName(it.room, 4) == null) }) return null
        val commands = when {
            separate -> {
                val common = parts.last().let(::room).takeIf { parts.dropLast(1).all { it.room.isEmpty() } }
                parts.map { command(it.name, room(it) ?: common) }
            }
            sameInRooms -> parts.map { command(parts.first().name, room(it)) }
            else -> part(span).let { listOf(command(it.name, room(it))) }
        }
        return commands.map { it ?: return null }
    }

    // endregion

    // region apps, maps, web

    private fun openApp(): Command? {
        if (keys.any { it in Lexicon.negative }) return null
        var span: List<Token>
        val opening = ts.indices.firstOrNull { keys[it] in OPENING && keys.getOrNull(it + 1) == "کن" }
        val needsKnown: Boolean
        when {
            opening != null -> {
                val before = ts.subList(0, opening)
                val after = ts.drop(opening + 2)
                if (before.isNotEmpty() && after.isNotEmpty()) return null
                span = before + after
                needsKnown = false
            }
            keys[0] == "برو" && keys.getOrNull(1) in GO_INTO -> { span = ts.drop(2); needsKnown = true }
            keys[0] == ENTER && keys.last() == "شو" -> { span = ts.subList(1, ts.size - 1); needsKnown = true }
            keys.last() == "بده" && keys.getOrNull(ts.size - 2) in SHOW -> { span = ts.dropLast(2); needsKnown = true }
            keys.last() == "بیار" -> { span = ts.dropLast(1); needsKnown = true }
            else -> return null
        }
        while (span.isNotEmpty() && span.last().key in Lexicon.objectMarker) span = span.dropLast(1)
        val explicit = span.firstOrNull()?.key in APP
        if (explicit) span = span.drop(1)
        val known = span.joinToString("") { it.key } in Lexicon.knownApps
        val name = if (known) norm(span) else plainName(span, 4) ?: return null
        if (!explicit && !known && (needsKnown || span.any { it.key in Lexicon.notAnApp || it.key in Lexicon.room })) return null
        return Command.OpenApp(name)
    }

    private fun navigate(): Command? {
        fun place(words: List<Token>): Command? {
            var w = words.dropWhile { it.key in TOWARDS }.dropLastWhile { it.key in Lexicon.objectMarker }
            val origin = w.indexOfLast { it.key == "تا" }
            if (origin >= 0) w = w.drop(origin + 1)
            if (w.isEmpty() || w.size > 8) return null
            if (w.any { it.key in PLACE_STOP || it.key in Lexicon.negative || it.key in Lexicon.talk || it.key in Lexicon.verbs }) return null
            return Command.Navigate(raw(w))
        }
        val shows = when {
            ts.size >= 3 && keys.last() == "بده" && keys[ts.size - 2] in SHOW -> 2
            ts.size >= 3 && keys.last() == "کن" && keys[ts.size - 2] in FIND -> 2
            else -> 0
        }
        if (keys[0] in ROUTE && shows > 0) return place(ts.subList(1, ts.size - shows))
        if (keys[0] in ROUTING) {
            val rest = if (keys.getOrNull(1) == "کن") ts.drop(2) else ts.drop(1)
            return place(rest)
        }
        if (keys[0] == WAY && keys.getOrNull(1) in TOWARDS) return place(ts.drop(1))
        if (keys.last() == "کن" && ts.size > 3 && keys[ts.size - 2] in ROUTING && keys[0] in TOWARDS) return place(ts.dropLast(2))
        if (keys[0] in ME && ts.size > 2) {
            val from = if (keys[1] in Lexicon.objectMarker) 2 else 1
            if (keys.getOrNull(from) in CARRY) return place(ts.drop(from + 1))
            if (keys.last() in CARRY && keys.getOrNull(from) in TOWARDS) return place(ts.subList(from, ts.size - 1))
        }
        if (keys[0] in HOW && keys.getOrNull(1) == GO) return place(ts.drop(2))
        return null
    }

    private fun search(): Command? {
        val web = Slots()
        // "تو گوگل" / "تو اینترنت" anywhere before the query's verb
        val engine = ts.indices.firstOrNull { keys[it] in ENGINE && keys.getOrNull(it - 1) in SEARCH_IN }
        if (engine != null) { web.used[engine] = true; web.used[engine - 1] = true }
        val rest = ts.filterIndexed { i, _ -> !web.used[i] }
        val k = rest.map { it.key }
        fun query(words: List<Token>, free: Boolean): Command? {
            var w = words.dropLastWhile { !free && it.key in Lexicon.objectMarker }
            while (w.isNotEmpty() && (w[0].key in ABOUT || w[0].key == "که" || w[0].key == ":")) w = w.drop(1)
            if (w.isEmpty()) return null
            if (free) {
                if (commandFollows(all.indexOf(w[0]))) return null
            } else if (w.size > 10 || w.any { it.key in QUERY_STOP || it.key in Lexicon.negative || it.key in Lexicon.verbs }) return null
            if (free) while (w.isNotEmpty() && w.last().key in Lexicon.objectMarker) w = w.dropLast(1)
            return if (w.isEmpty()) null else Command.WebSearch(raw(w))
        }
        val at = k.indices.firstOrNull { k[it] in SEARCH && k.getOrNull(it + 1) == "کن" }
        if (at != null) {
            val before = rest.subList(0, at)
            val after = rest.drop(at + 2)
            return if (before.isEmpty()) query(after, free = true) else if (after.isEmpty()) query(before, free = false) else null
        }
        if (k.firstOrNull() == AFTER_IT && k.lastOrNull() == "بگرد") return query(rest.subList(1, rest.size - 1), free = false)
        if (engine == null || rest.isEmpty()) return null
        if (k[0] in SEARCH_VERBS) return query(rest.drop(1), free = true)
        if (k.last() in SEARCH_VERBS) return query(rest.dropLast(1), free = false)
        if (k.last() == "کن" && k.getOrNull(k.size - 2) in FIND) return query(rest.dropLast(2), free = false)
        return null
    }

    // endregion

    private companion object {
        fun k(word: String) = PersianText.fold(word)

        val LONG_UNITS = w("روز هفته ماه سال شب")
        val COUNTED = w("ربع ساعت ساعته دقیقه دیقه دقه دقیقهای دیقهای ثانیه ثانیهای درجه نیم")
        val COUNTABLE = w("زنگ تماس پیام پیامک آلارم تایمر عکس سلفی آهنگ موزیک")
        val BEFORE_NUMBER = w("ساعت برای واسه به رو روی و")
        val UNIT_AFTER_ONE = w("درجه")
        val LATER = k("دیگه")
        val WANT = k("میخوا")
        val PUT = k("بذار")
        const val NEXT_TO_NAME = -2
        val NAME_EXCEPTIONS = w("شب همه")

        val SAY = w("بگو بنویس")
        val POLITE = w("لطفا لطفن ممنون ممنونم مرسی دیگه سریع زود فوری فورا الان بیزحمت لطفکن")
        val SEND = w("بده بزن بفرست بذار بنویس")
        val TO_THEM = w("بهش بهشون براش")
        val CONTENT = w("متن مضمون محتوا متنی")
        val THIS = k("این")
        val THROUGH = k("طریق")
        val CHANNEL_LEAD = w("تو توی در داخل از با روی رو")
        val OPENERS = w("سلام دارم من ما کجایی چرا کی")

        val CALL_NOUN = w("زنگ تماس تلفن")
        val CALL_VERBS = mapOf("زنگ" to w("بزن"), "تماس" to w("بگیر بزن"), k("تلفن") to w("کن بزن"))
        val ESTABLISH = k("برقرار")

        val TIMER = w("تایمر")
        val NOTIFY = w("بیدارم خبرم خبردارم صدام بیدار")
        val NEWS = w("خبر")
        val GIVE = w("بده")
        val TO_ME = w("بهم")
        val WAKE_UP = w("بیدار")
        val BECOME = w("شم بشم")
        val ALARM_NOUN = w("آلارم هشدار زنگ")
        val WIND = k("کوک")
        val CLOCK = k("ساعت")
        val WEEK = k("هفته")
        val ADJUST = k("تنظیم")
        val SET_VERBS = w("کن بذار بگیر")
        val SET_WORDS = w("تنظیم کوک ست فعال روشن شروع ثبت")
        val FOR = w("برای واسه")
        val WHEN = w("هر هرروز هرشب هرصبح تا روز روزهای روزای") + Lexicon.partOfDay.keys
        val AFTER = w("دیگه بعد")
        val DURATION_LEAD = w("برای واسه تا رو روی را یه من منو منرا به")
        val ME = w("من منو منرا ما مارو")
        val REMIND_ME = k("یادم")
        val REMIND_VERBS = w("بنداز بیار")
        val REMINDING = k("یادآوری")
        val REMINDER_LEAD = w("که لطفا لطفن بیزحمت بهم")
        val SURELY = w("حتما دقیقا")
        val BUYING = k("خرید")
        val THANKS = w("لطفا لطفن ممنون ممنونم مرسی بیزحمت")
        val MONTHS = w("فروردین اردیبهشت خرداد تیر مرداد شهریور مهر آبان آذر دی بهمن اسفند برج")
        /** The month: "ساعت ۵ ۱۲ دی" is not twelve minutes past five. */
        val NO_TEXT_START = w("و تا یا ام") + MONTHS
        val TAKEN_BACK = w("ولش بیخیال")
        val NOT_FIRST_PERSON = w("بهم باهم بازم بام بادام بیرم")
        val SAYING = w("بگم بپرسم بنویسم")
        /** What is arranged for a time: "بلیط بگیرم فردا" may be about a ticket for tomorrow. */
        val BOOKING = w("قرار وقت نوبت بلیط بلیت رزرو میز جا دعوت")
        val GOING = w("برم بریم بیام برسم برگردم ببرم")
        /** Of the words that may stand in a time, those that can begin it. */
        val BEFORE_TIME = w("امروز فردا پسفردا برای واسه سر راس روز در")
        val NOT_BEFORE_TIME = w("تا از قبل بعد و یا نه ولی که مگر پس هر حدود حدودای حوالی طرفای نزدیک نزدیکای دور غیر بجز جز به با مثل")
        val DAY_WORDS = w("امروز فردا فردای پسفردا پسفردای امشب هفته ماه هرروز هرشب هرصبح عید نوروز یلدا تعطیلات")
        val FIRST_OR_LAST = w("اول یکم اوایل آخر اواخر")
        val DATE_LEAD = w("روز تاریخ")
        /** Also the end of "سی و یکم". */
        val A_LITTLE = k("یکم")
        val ORDINAL_ENDING = k("ام")
        val ROUGHLY = w("حدود حدودای حوالی طرفای نزدیک نزدیکای سر دور")
        val ORDINALS = w(
            "دوم سوم چهارم پنجم ششم شیشم هفتم هشتم نهم دهم یازدهم دوازدهم سیزدهم چهاردهم پانزدهم پونزدهم شانزدهم شونزدهم هفدهم " +
                "هجدهم هیجدهم نوزدهم بیستم سیم سیام",
        )
        val RELATIVE = w("دیگه بعد بعدی قبل آینده مونده مانده")
        val CONDITIONS = w("وقتی اگه اگر موقع موقعی")
        val PART_NAMES = w("سحر سپیده")
        val COUNTERS = w(
            "تا بسته کیلو عدد دونه دانه جفت لیتر متر گرم هزار میلیون تومن تومان نفر جلد برگ لیوان قوطی شیشه ساعت دقیقه روز هفته ماه بار",
        )

        val ALARM = w("آلارم")
        val ALARM_LIST = w("لیست فهرست")
        val BRING = w("بیار")
        val HAVE = w("دارم")
        val WHICH = w("چه چندتا")
        val LET_ME_SEE = k("ببینم")
        val ALARMS_GLUE = w("را رو به من بهم همه ساعت فعال")

        val TELL = k("بگو")
        val ASK_GLUE = w("بگو من به بهم را رو ببینم است هست شده لطفا دقیقا میدونی")
        val ASKING = w("چنده چند چیه چقدره چقدر چقد چقده چه چطوره")
        val CLOCK_QUESTION = w("ساعتیه")
        val TIME_WORDS = w("ساعت چنده چند چه ساعتیه چیه")
        val DATE_WORDS = w("امروز تاریخ چندم چندمه چندمیه چندشنبه چندشنبهست چندشنبهس چندشنبس چندشنبست تاریخیه روزیه روزی چه چیه چند چنده ماهه ماه برجه")
        val DATE_QUESTION = w("تاریخیه چندم چندمه چندشنبه چندشنبهست چندشنبهس چندشنبس چندشنبست")
        val BATTERY = w("باتری شارژ شارژم باتریم شارژش باتریش")
        val BATTERY_WORDS = BATTERY + w("چقدره چقدر چقد چقده چنده چند درصد درصده دارم داره مونده گوشی گوشیم موبایل موبایلم چطوره وضعیت هنوز چه")

        val PHOTO = w("عکس سلفی عکسی")
        val PHOTO_VERBS = w("بگیر بنداز")
        val PHOTO_GLUE = w("ازم ازمون را رو یه دستهجمعی سلفی")
        val TORCH = w("چراغقوه فلش فلاش")
        val LAMP = w("چراغ")
        val DO = w("کن")

        val SETTINGS = w("تنظیمات")
        val WIFI = w("وایفای")
        val BLUETOOTH = w("بلوتوث")
        val HOTSPOT = w("هاتاسپات")
        val LOCATION = w("لوکیشن")
        val FLIGHT = w("هواپیما پرواز")
        val MODE = w("حالت مد")
        val DATA = w("دیتا دیتای داده اینترنت نت")
        val DISPLAY = w("صفحه نمایش صفحهنمایش نمایشگر")
        val SOUND = w("صدا صدای ولوم ولومه")
        val OPEN = w("باز")
        val SHOW = w("نشون نشونم نشان نشانم")
        val SETTINGS_VERBS = w("کن برو بیار بذار بده")
        val SETTINGS_GLUE = w("را رو روی تو توی به گوشی گوشیم موبایل صفحه بخش قسمت برنامه خونه")

        val SILENT = w("سایلنت بیصدا میوت")
        val LEAVE = w("دربیار")
        val OUT = w("خارج")
        val PUT_OR_DO = w("بذار کن")
        val CLOSE = w("ببند")
        val SILENT_GLUE = w("گوشی گوشیم موبایل را رو روی حالت تو توی")
        val SOUND_GLUE = w("را رو روی تا به یکم خیلی یه گوشی گوشیم موبایل آهنگ موزیک موسیقی زنگ مدیا پخش زیاده کمه بلنده پایینه")
        val LIGHT = w("نور روشنایی برایتنس")
        val SCREEN = w("صفحه نمایشگر مانیتور")
        val BRIGHTER = w("روشنتر")
        val DARKER = w("تاریکتر")
        val SCREEN_GLUE = w("را رو روی تا به یکم خیلی یه گوشی گوشیم موبایل صفحه نمایش صفحهنمایش نمایشگر مانیتور زیاده کمه")
        val PERCENT = w("درصد")
        val HALF = w("نصف")
        val END = w("آخر ته")
        val MAXIMUM = w("حداکثر ماکسیمم")
        val MINIMUM = w("حداقل مینیمم")
        val LEVEL_VERBS = w("کن بذار ببر بیار برسون")

        val MUSIC = w("آهنگ موزیک موسیقی ترانه پخش پلیر آهنگی")
        val NEXT = w("بعدی")
        val LATER_ONE = w("بعد")
        val PREVIOUS = w("قبلی قبل")
        val CHANGE = w("عوض رد")
        val PLAYING = w("پخش پلی پلیش")
        val PAUSE_WORDS = w("متوقف استاپ پاز")
        val HOLD = w("نگهدار")
        val CONTINUE = w("ادامه")
        val TRACK_VERBS = w("برو بزن بذار کن")
        val PLAY_VERBS = w("بذار بزن")
        val MEDIA_GLUE = w("را رو به یه سراغ")

        val FLOOR = k("طبقه")
        val UPSTAIRS = w("بالا پایین")
        val AC_KIND = w("گازی اسپلیت")
        val TEMPERATURE = w("دما دمای درجهی")
        val DEGREE = w("درجه")
        val SWING = w("پره پرهها پرههای پرههاش سوینگ سوئینگ")
        val TURN = w("بچرخون")
        val FIXED = w("ثابت")
        val WIND_NOUN = k("باد")
        val WIND_WORDS = w("باد فن سرعت دور")
        val FAN_MODE = w("فن باد")
        val FAN_AUTO = w("خودکار اتومات اتوماتیک اتو")
        val FAN_MEDIUM = w("متوسط وسط معمولی")
        val FAN_HIGH = Lexicon.up + w("تند تندتر قوی حداکثر آخر")
        val FAN_LOW = Lexicon.down + w("ملایم ملایمتر ضعیف حداقل")
        val HEAT = w("گرمایش گرمایشی گرم گرما هیتر گرمکننده")
        val COOL = w("سرمایش سرمایشی سرد سرما خنک خنککننده")
        val DRY = w("رطوبتگیر خشک درای")
        val AC_VERBS = w("کن بذار ببر بیار بزن برسون")
        val PLACE = w("بذار ببر بزن")
        val BE = w("باشه")
        val AC_GLUE = w("و را رو روی حالت مد تو توی تنظیم یکم خیلی به سانتیگراد هوا")
        val TEMPERATURES = 16..30

        val OPENING = w("باز اجرا")
        val GO_INTO = w("تو توی به داخل")
        val ENTER = k("وارد")
        val APP = w("برنامه برنامهی اپلیکیشن اپ نرمافزار")

        val ROUTE = w("مسیر راه نقشه آدرس")
        val WAY = k("مسیر")
        val ROUTING = w("مسیریابی")
        val TOWARDS = w("به سمت تا برای رسیدن طرف")
        val FIND = w("پیدا")
        val CARRY = w("ببر برسون")
        val HOW = w("چطوری چطور چجوری چگونه")
        val GO = k("برم")
        val PLACE_STOP = w("که اگه وقتی یا ولی چرا چند ساعت دقیقه فردا حل")

        val ENGINE = w("گوگل اینترنت وب نت")
        val SEARCH_IN = w("تو توی در داخل از")
        val SEARCH = w("سرچ جستجو گوگل")
        val SEARCH_VERBS = w("بزن بگرد بنویس")
        val AFTER_IT = k("دنبال")
        val ABOUT = w("درباره دربارهی راجع مورد به در راجب")
        val QUERY_STOP = w("که اگه وقتی باید بهش بهم زنگ پیام پیامک")
    }
}
