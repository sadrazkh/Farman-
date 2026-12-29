package app.farman.speech

/**
 * Seconds of silence that end the turn, by what was said before it. Measured with hesitations of 0.5 to 2 s put into
 * commands: people pause inside a sentence, and a message cut short is worse than a moment of waiting.
 */
internal object Pause {
    /** After a whole command: "کولر رو روشن کن". */
    const val DONE = 0.8f

    /** Anything else: "زنگ بزن" (to whom?), "ساعت هفت". */
    const val USUAL = 1.6f

    /** Inside a message, where people stop to think. */
    const val MESSAGE = 2f

    /** After a word that expects another: "به", "که", "بگو". No silence is waited out longer than this. */
    const val OPEN = 2.4f
}

/** The silence to wait for after [text], which may still lack its last word. */
internal fun pauseAfter(text: String): Float {
    val words = text.replace('ي', 'ی').replace('ك', 'ک').split(' ')
        .map { w -> w.trim { !it.isLetterOrDigit() } }
        .filter { it.isNotEmpty() }
    return when {
        words.isEmpty() -> Pause.USUAL
        words.any { it in MESSAGE } -> if (words.last() in EXPECTS_MORE) Pause.OPEN else Pause.MESSAGE
        // "گالری رو" expects a verb, "باز کن گالری رو" has had it
        words.last() in OBJECT_MARKS && words.any { it in VERBS } -> Pause.USUAL
        words.last() in EXPECTS_MORE -> Pause.OPEN
        isWholeCommand(words) -> Pause.DONE
        else -> Pause.USUAL
    }
}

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
private val TIMED = listOf("تایمر", "بیدار", "زنگ", "آلارم")
private val NUMBERS = words(
    "صفر یک دو سه چهار پنج شش هفت هشت نه ده یازده دوازده سیزده چهارده پانزده پونزده شانزده شونزده هفده هجده نوزده " +
        "بیست سی چهل پنجاه شصت هفتاد هشتاد نود صد نیم ربع",
)
