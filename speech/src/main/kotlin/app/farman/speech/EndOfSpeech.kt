package app.farman.speech

/**
 * Seconds of silence that end the turn, by what was said before it. Measured with hesitations of 0.5 to 2 s put into
 * commands: people pause inside a sentence, and a message cut short is worse than a moment of waiting.
 */
internal object Pause {
    /** After a whole command that is likely the last: "به علی زنگ بزن", "تلگرام رو باز کن", or a second one. */
    const val DONE = 0.8f

    /** After a whole command that another often follows: "کولر رو روشن کن" ... "چراغ رو خاموش کن". */
    const val NEXT = 1.2f

    /** Anything else: "زنگ بزن" (to whom?), "ساعت هفت". */
    const val USUAL = 1.6f

    /** Inside a message, where people stop to think. */
    const val MESSAGE = 2f

    /** After a word that expects another: "به", "که", "بگو". No silence is waited out longer than this. */
    const val OPEN = 2.4f

    /** More for a speaker who has fallen silent while others talk, as only the loudness tells. */
    const val OTHERS = 0.4f

    /** The same in all, where one may say a lot: some sentences of a long message are much softer than others. */
    const val OTHERS_TEXT = 5f

    /** Of talk without a word of any command, after a whole command. */
    const val TALK = 5f

    /** At most this much more if it just got loud: the first moment of a word is not yet speech to the VAD. */
    const val ONSET = 0.5f
}

/** The silence to wait for after [text], which may still lack its last word. */
internal fun pauseAfter(text: String): Float {
    val words = plain(text)
    return when {
        words.isEmpty() -> Pause.USUAL
        words.any { it in MESSAGE } -> if (words.last() in EXPECTS_MORE) Pause.OPEN else Pause.MESSAGE
        // "گالری رو" expects a verb, "باز کن گالری رو" has had it
        words.last() in OBJECT_MARKS && words.any { it in VERBS } -> Pause.USUAL
        words.last() in EXPECTS_MORE -> Pause.OPEN
        isWholeCommand(words) -> if (mayBeFollowed(words)) Pause.NEXT else Pause.DONE
        else -> Pause.USUAL
    }
}

/** The same for a turn that may be [freeText], such as a message, in which a whole command ends nothing early. */
internal fun pauseAfter(text: String, freeText: Boolean): Float =
    if (freeText) maxOf(pauseAfter(text), Pause.MESSAGE) else pauseAfter(text)

/** The silence, by loudness, to wait for after [text] while other people talk. */
internal fun pauseAmongOthers(text: String, freeText: Boolean): Float =
    if (freeText || plain(text).any { it in MESSAGE || it in FREE_TEXT }) Pause.OTHERS_TEXT else pauseAfter(text) + Pause.OTHERS

/** Whether [words] have to do with a command; other people's talk seldom does. */
internal fun nameCommands(words: List<Word>): Boolean = plain(words.joined()).any { isOfCommands(it) && !isNumber(it) }

/**
 * The whole command that [words] begin with if all that came after it, for [Pause.TALK] seconds up to [now], has no
 * word of a command in it: people beside the speaker are talking, as loud as they are. Null otherwise.
 */
internal fun commandBeforeTalk(words: List<Word>, now: Float): List<Word>? {
    for (count in words.size - 1 downTo 2) {
        if (plain(words[count].text).any(::isOfCommands)) return null
        val command = words.take(count)
        if (pauseAfter(command.joined()) <= Pause.NEXT) {
            return command.takeIf { now - words[count].start >= Pause.TALK && !takesBack(words.drop(count)) }
        }
    }
    return null
}

/**
 * Whether [after], heard behind a command, may be the speaker thinking better of it. It must not be left out as other
 * people's talk then: rather nothing understood than something done that was called off.
 */
internal fun takesBack(after: List<Word>): Boolean {
    val words = plain(after.joined())
    return words.firstOrNull() in NO || words.any { it in CALL_OFF }
}

private fun isOfCommands(word: String) = word in VERBS || word in ACTIONS || word in MESSAGE || word in FREE_TEXT || word in UNITS ||
    word in QUESTIONS || word == "شماره" || isNumber(word) || TIMED.any(word::startsWith)

/** The words of [text] without punctuation and with Persian letters. */
private fun plain(text: String): List<String> = text.replace('ي', 'ی').replace('ك', 'ک').split(' ')
    .map { w -> w.trim { !it.isLetterOrDigit() } }
    .filter { it.isNotEmpty() }

/**
 * Only what cannot well go on: an object, then its verb. Where the verb may come first ("زنگ بزن به مامان", "تایمر
 * بذار برای ده دقیقه") the missing part must have been said. Never where free text follows: reminders, searches.
 */
private fun isWholeCommand(words: List<String>): Boolean {
    if (words.size < 2 || words.any { it in FREE_TEXT }) return false
    val last = words.last()
    val before = words[words.size - 2]
    if (last in QUESTIONS) return true
    if (last in UNITS) return words.size > 2 && isNumber(before)
    if (last !in VERBS) return false

    val toSomeone = words.first() in PERSON_MARKS
    if (before == "زنگ" && last == "بزن" || before == "تماس" && last == "بگیر") return toSomeone && words.size > 3
    // "به مریم ... کن" is a message whose own verb was misheard
    if (toSomeone) return false
    val numbered = words.any(::isNumber)
    if (before !in ACTIONS || words.any { w -> TIMED.any(w::startsWith) }) return numbered
    return words.dropLast(2).any { it !in FILLERS }
}

/** Things at home, settings, timers: people name several. A call, an answer or another app ends the talking. */
private fun mayBeFollowed(words: List<String>): Boolean =
    words.first() !in PERSON_MARKS && words.last() !in QUESTIONS && words[words.size - 2] !in LEAVES &&
        words.count { it in VERBS } < 2

private fun isNumber(word: String) = word in NUMBERS || word.any(Char::isDigit)

private fun words(text: String) = text.split(' ').toSet()

private val EXPECTS_MORE = words("به با از که و رو را روی تو توی در برای واسه بگو بنویس تا یا اگه اگر چون یه شماره ساعت")
private val OBJECT_MARKS = words("رو را")
private val PERSON_MARKS = words("به با")
private val FILLERS = words("یه یک لطفا لطفاً حالا الان خب")
private val MESSAGE = words("بگو بنویس پیام پیامک پیامی اس‌ام‌اس بفرست")
private val FREE_TEXT = words("یادم یادآوری سرچ جستجو گوگل")
private val QUESTIONS = words("چنده چندمه")
private val UNITS = words("درجه درصد")
private val VERBS = words("کن بگیر بزن بذار بزار بده ببند")
private val ACTIONS = words("روشن خاموش باز زیاد کم نشون قطع پخش بی‌صدا")
private val LEAVES = words("باز نشون")
private val NO = words("نه نع نخیر")
private val CALL_OFF = words(
    "ولش بیخیال بی‌خیال خیال لغو لغوش کنسل کنسلش نکن نزن نگیر نذار نزار نفرست نده نبند نمیخواد نمی‌خواد خواد نمیخوام نمی‌خوام پشیمون پشیمان " +
        "اشتباه صبر وایسا",
)
private val TIMED = listOf("تایمر", "بیدار", "زنگ", "آلارم")
private val NUMBERS = words(
    "صفر یک دو سه چهار پنج شش هفت هشت نه ده یازده دوازده سیزده چهارده پانزده پونزده شانزده شونزده هفده هجده نوزده " +
        "بیست سی چهل پنجاه شصت هفتاد هشتاد نود صد نیم ربع",
)
