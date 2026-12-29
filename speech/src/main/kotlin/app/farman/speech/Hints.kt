package app.farman.speech

/** TinyASR takes no more; the first ones win. */
private const val MAX_PHRASES = 64

/** What commands are made of and TinyASR gets wrong without help, above all in noise ("شماره صف", "تایم‌بار"). */
private val COMMAND_PHRASES = listOf(
    "تماس بگیر", "زنگ بزن", "پیامک بده", "شماره صفر", "واتساپ", "تلگرام", "اینستاگرام", "و ربع", "و نیم", "بیدارم کن", "زنگ بذار",
    "تایمر", "دقیقه‌ای", "ثانیه‌ای", "یادم بنداز", "روشن کن", "خاموش کن", "باز کن", "کم کن", "خنک‌تر", "گرم‌تر", "رو بذار روی", "درجه",
    "درصد", "چراغ قوه", "وای‌فای", "بلوتوث", "نشون بده",
)

/**
 * The phrases made likelier, one a line: those of commands, the hints, and the last word of each longer hint, since
 * people are also called by their last name. Without hints nothing: the answer may be about anything.
 */
internal fun phrases(hints: List<String>): String {
    val names = hints.map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
    if (names.isEmpty()) return ""
    return (COMMAND_PHRASES + names + names.filter { ' ' in it }.map { it.substringAfterLast(' ') })
        .distinct().take(MAX_PHRASES).joinToString("\n")
}
