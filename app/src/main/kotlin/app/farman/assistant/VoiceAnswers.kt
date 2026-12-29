package app.farman.assistant

import app.farman.core.Option

/**
 * Reads short spoken answers. Strict on purpose: "yes" only counts when the whole utterance is agreement, while any
 * word of refusal means "no", because a wrong yes sends a message or places a call.
 */
object VoiceAnswers {
    const val NONE = -1

    private val yes = words(
        "آره اره آری بله بلی اوهوم اوکی اکی ok okay yes باشه حتما درسته تایید تاییده بفرست بفرستش بفرستید ارسال " +
            "بزن بزنش بزنید بگیر بگیرش بگیرید زنگ تماس انجام بده بدش انجامش ادامه",
    )
    private val no = words(
        "نه نخیر نه‌خیر خیر لغو لغوش کنسل کنسلش بیخیال بیخیالش ولش ول نفرست نفرستش نزن نزنش نگیر نگیرش نکن نکنش نده " +
            "نمیخوام نمیخواهم نمیخواد نباید منصرف صبر وایسا صبرکن اشتباه غلطه no cancel",
    )
    private val filler = words("کن کنید لطفا همین حالا الان الآن رو را دیگه میکنم خب و براش بهش پیام پیامو پیامک پیامش")
    private val cancel = words("لغو لغوش کنسل کنسلش بیخیال بیخیالش ولش منصرف")
    private val cancelFiller = words("کن کنید شو شدم لطفا نه")
    private val ordinals = listOf(
        words("اول اولی اولین یک 1"), words("دوم دومی دومین دو 2"), words("سوم سومی سومین سه 3"),
        words("چهارم چهارمی چهارمین چهار 4"), words("پنجم پنجمی پنجمین پنج 5"), words("ششم ششمی ششمین شش 6"),
    )
    private val choiceFiller = words("شماره گزینه نفر همون همان اون آن به با رو را همین لطفا باشه خب مورد")

    /** Said before the choice itself: "بله هر هفته", "فقط یک بار". */
    private val lead = words("آره اره آری بله بلی اوهوم اوکی اکی باشه حتما درسته فقط")

    /** True for agreement, false for refusal, null when unclear. */
    fun yesNo(text: String): Boolean? {
        val said = tokens(text)
        return when {
            said.isEmpty() -> null
            said.any { it in no } -> false
            said.any { it in yes } && said.all { it in yes || it in filler } -> true
            else -> null
        }
    }

    /** True only when the whole utterance is a cancellation; "بیخیال شو علی" is a message, not a command to stop. */
    fun isCancel(text: String): Boolean {
        val said = tokens(text)
        return said.any { it in cancel } && said.all { it in cancel || it in cancelFiller }
    }

    /** The recogniser ends every sentence with a full stop, which the speaker did not dictate. */
    fun withoutFullStop(text: String): String {
        val clean = text.trim()
        return if (clean.endsWith('.') && !clean.endsWith("..")) clean.dropLast(1).trimEnd() else clean
    }

    /** Index of the option meant, [NONE] for refusal, null when unclear or when several options fit. */
    fun pick(text: String, options: List<Option>): Int? {
        val said = tokens(text)
        if (said.isEmpty()) return null
        // "Did you mean this one?"
        if (options.size == 1) yesNo(text)?.let { return if (it) 0 else NONE }
        val wanted = said.filterNot { it in choiceFiller }.dropWhile { it in lead }.ifEmpty { return null }
        val matches = options.indices.filter { i ->
            val known = tokens(options[i].label + " " + options[i].detail.orEmpty())
            wanted.all { it in known }
        }
        matches.singleOrNull()?.let { return it }
        if (matches.isEmpty() && said.any { it in no }) return NONE
        val number = wanted.singleOrNull() ?: return null
        val index = if (number in words("آخر آخری آخرین")) options.lastIndex else ordinals.indexOfFirst { number in it }
        return index.takeIf { it in options.indices }
    }

    private fun words(list: String): Set<String> = tokens(list).toSet()

    private fun tokens(text: String): List<String> = normalize(text).split(' ').filter { it.isNotEmpty() }

    private fun normalize(text: String): String {
        val out = StringBuilder(text.length)
        for (c in text.lowercase()) when (c) {
            'ي', 'ى', 'ئ' -> out.append('ی')
            'ك' -> out.append('ک')
            'آ', 'أ', 'إ' -> out.append('ا')
            'ة' -> out.append('ه')
            '\u200c', '\u200d', 'ـ' -> Unit
            in '\u064b'..'\u0655', '\u0670' -> Unit
            in '۰'..'۹' -> out.append('0' + (c - '۰'))
            in '٠'..'٩' -> out.append('0' + (c - '٠'))
            else -> out.append(if (c.isLetterOrDigit()) c else ' ')
        }
        return " $out ".replace(Regex("\\s+"), " ")
            .replace(" بی خیال", " بیخیال").replace(" نمی خوا", " نمیخوا").replace(" پس فردا", " پسفردا")
            .replace(" هرروز ", " هر روز ").replace(" هرهفته ", " هر هفته ")
            .replace(Regex(" (یه بار|یهبار|یکبار) "), " یک بار ")
            .trim()
    }
}
