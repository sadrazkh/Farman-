package app.farman.nlu

/** Text helpers for Persian as speech recognisers and keyboards produce it. */
object PersianText {
    const val ZWNJ = '\u200C'

    /**
     * One canonical form for comparing and storing: Persian letters instead of Arabic ones, no diacritics, ASCII digits,
     * and single spaces instead of ZWNJ, punctuation and repeated white space. Latin letters keep their case.
     */
    fun normalize(text: String): String {
        val out = StringBuilder(text.length)
        for (c in text) {
            val n = normalizeChar(c)
            when {
                n == DROP -> Unit
                n.isLetterOrDigit() || n == '+' -> out.append(n)
                out.isNotEmpty() && out.last() != ' ' -> out.append(' ')
            }
        }
        return out.trim().toString()
    }

    /** Arabic letter variants to Persian and diacritics removed; spacing, punctuation and digits are left alone. */
    fun normalizeLetters(text: String): String = buildString(text.length) {
        for (c in text) {
            val n = if (c.isDigit()) c else normalizeChar(c)
            if (n != DROP) append(n)
        }
    }

    /** Persian and Arabic digits to ASCII; everything else is left alone. */
    fun toAsciiDigits(text: String): String = buildString(text.length) { for (c in text) append(asciiDigit(c)) }

    fun toPersianDigits(text: String): String =
        buildString(text.length) { for (c in text) append(if (c in '0'..'9') '۰' + (c - '0') else c) }

    /** The whole of [text] as a number ("بیست و دو", "هزار و سیصد", "۲۲"); null if anything else is in it. */
    fun parseNumber(text: String): Int? {
        val keys = normalize(text).split(' ').filter { it.isNotEmpty() }.map(::fold)
        val number = Numbers.read(keys, 0) ?: return null
        return number.value.takeIf { number.next == keys.size }
    }

    /**
     * Number words to digits inside running text: "بیست و دو درجه" becomes "22 درجه". A lone "یه" (also "a") and a lone
     * "نه" (also "no") are kept.
     */
    fun numberWordsToDigits(text: String): String {
        val words = normalize(text).split(' ').filter { it.isNotEmpty() }
        val keys = words.map(::fold)
        val out = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            val number = Numbers.read(keys, i)
            if (number == null || number.next == i + 1 && (words[i] == "یه" || words[i] == "نه" || words[i][0].isDigit())) {
                out += words[i++]
            } else {
                out += number.value.toString()
                i = number.next
            }
        }
        return out.joinToString(" ")
    }

    /** 0..999,999 in words: 1234 is "هزار و دویست و سی و چهار". */
    fun numberToWords(value: Int): String {
        require(value in 0..999_999) { "out of range: $value" }
        if (value == 0) return "صفر"
        val parts = ArrayList<String>()
        val thousands = value / 1000
        if (thousands > 0) parts += if (thousands == 1) "هزار" else numberToWords(thousands) + " هزار"
        val rest = value % 1000
        if (rest >= 100) parts += HUNDREDS[rest / 100]
        val small = rest % 100
        if (small in 1..19) {
            parts += SMALL[small]
        } else if (small >= 20) {
            parts += TENS[small / 10]
            if (small % 10 > 0) parts += SMALL[small % 10]
        }
        return parts.joinToString(" و ")
    }

    /**
     * Spelling-insensitive key: letters that sound the same become one letter (ص/ث/س, ذ/ض/ظ/ز, ط/ت, غ/ق, ح/ه, آ/ا).
     * For comparison only, never for display.
     */
    fun fold(text: String): String = buildString(text.length) {
        for (raw in text) {
            when (val c = normalizeChar(raw)) {
                DROP -> Unit
                'آ' -> append('ا')
                'ث', 'ص' -> append('س')
                'ذ', 'ض', 'ظ' -> append('ز')
                'ط' -> append('ت')
                'غ' -> append('ق')
                'ح' -> append('ه')
                'ؤ' -> append('و')
                'ئ' -> append('ی')
                else -> append(c.lowercaseChar())
            }
        }
    }

    private const val DROP = '\u0000'

    private fun asciiDigit(c: Char): Char = when (c) {
        in '۰'..'۹' -> '0' + (c - '۰')
        in '٠'..'٩' -> '0' + (c - '٠')
        else -> c
    }

    internal fun normalizeChar(c: Char): Char = when (c) {
        'ي', 'ى', 'ې' -> 'ی'
        'ك', 'ڪ' -> 'ک'
        'ة', 'ۀ', 'ە' -> 'ه'
        'أ', 'إ', 'ٱ' -> 'ا'
        'ـ', 'ء', '\u200E', '\u200F', '\uFEFF' -> DROP
        in '\u064B'..'\u065F', '\u0670' -> DROP
        else -> asciiDigit(c)
    }

    private val SMALL = listOf(
        "", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه", "ده", "یازده", "دوازده", "سیزده", "چهارده",
        "پانزده", "شانزده", "هفده", "هجده", "نوزده",
    )
    private val TENS = listOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
    private val HUNDREDS =
        listOf("", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")
}

/** Reads numbers from folded words. */
internal object Numbers {
    class Number(val value: Int, val next: Int)

    private val words: Map<String, Int> = buildMap {
        fun add(value: Int, forms: String) = forms.split(' ').forEach { put(PersianText.fold(it), value) }
        add(0, "صفر"); add(1, "یک یه"); add(2, "دو"); add(3, "سه"); add(4, "چهار چار"); add(5, "پنج پنچ")
        add(6, "شش شیش"); add(7, "هفت"); add(8, "هشت"); add(9, "نه"); add(10, "ده"); add(11, "یازده"); add(12, "دوازده")
        add(13, "سیزده"); add(14, "چهارده چارده"); add(15, "پانزده پونزده"); add(16, "شانزده شونزده")
        add(17, "هفده هیفده"); add(18, "هجده هیجده هژده هیژده"); add(19, "نوزده"); add(20, "بیست"); add(30, "سی")
        add(40, "چهل چل"); add(50, "پنجاه"); add(60, "شصت"); add(70, "هفتاد"); add(80, "هشتاد"); add(90, "نود")
        add(100, "صد یکصد"); add(200, "دویست"); add(300, "سیصد"); add(400, "چهارصد چارصد"); add(500, "پانصد پونصد")
        add(600, "ششصد شیشصد"); add(700, "هفتصد"); add(800, "هشتصد"); add(900, "نهصد")
    }
    private const val THOUSAND = "هزار"

    fun isDigits(key: String) = key.isNotEmpty() && key.all { it in '0'..'9' }
    fun isNumberWord(key: String) = key in words || key == THOUSAND
    fun isNumeric(key: String) = isDigits(key) || isNumberWord(key)

    /**
     * The longest number starting at [from]. With [loose], "بیست دو" counts as 22 even though the "و" is missing;
     * telephone numbers must not be read that way because "بیست" and "دو" may be separate groups.
     */
    fun read(keys: List<String>, from: Int, loose: Boolean = true): Number? {
        val first = keys.getOrNull(from) ?: return null
        if (isDigits(first)) {
            val value = first.toIntOrNull() ?: return null
            if (keys.getOrNull(from + 1) == THOUSAND && value in 1..999) return Number(value * 1000, from + 2)
            return Number(value, from + 1)
        }
        if (words[first] == 0) return Number(0, from + 1)
        var i = from
        var total = 0
        var group = 0
        var room = 1000 // the next word must stand for less than this
        var any = false
        while (i < keys.size) {
            if (keys[i] == THOUSAND && total == 0) {
                total = maxOf(group, 1) * 1000
                group = 0
                room = 1000
                any = true
                i++
                continue
            }
            val joined = any && keys[i] == "و"
            if (any && !joined && !loose) break
            val at = if (joined) i + 1 else i
            val value = keys.getOrNull(at)?.let(words::get) ?: break
            val (needs, leaves) = when {
                value == 0 -> break
                value >= 100 -> 1000 to 100
                value >= 20 -> 100 to 10
                value >= 10 -> 100 to 1
                else -> 10 to 1
            }
            if (room < needs) break
            group += value
            room = leaves
            any = true
            i = at + 1
        }
        return if (any) Number(total + group, i) else null
    }
}

/** Telephone numbers, dictated digit by digit, in groups, or already written as digits. */
internal object Phone {
    /** "صفر" at the start of a number is often heard as "صف". */
    private val HEARD_ZERO = PersianText.fold("صف")

    /** Index after the last word that can belong to a number starting at [from]; [from] itself if there is none. */
    fun runEnd(keys: List<String>, from: Int): Int {
        var i = from
        var end = from
        while (i < keys.size) {
            val k = keys[i]
            val digits = Numbers.isNumeric(k) && k != "یه" || i == from && k == HEARD_ZERO || k.startsWith("+") && Numbers.isDigits(k.drop(1))
            if (digits) end = i + 1 else if (i == from || k != "و" && k != "تا") break
            i++
        }
        return end
    }

    /** ASCII digits, or null when the words do not make a plausible, complete number. */
    fun parse(keys: List<String>): String? {
        val strict = digits(keys, loose = false)
        val loose = digits(keys, loose = true)
        return strict?.let(::complete) ?: loose?.let(::complete)
    }

    private fun digits(keys: List<String>, loose: Boolean): String? {
        val out = StringBuilder()
        var i = 0
        while (i < keys.size) {
            val k = keys[i]
            if (k == "و" && i > 0) {
                i++
                continue
            }
            if (k == HEARD_ZERO) {
                out.append('0')
                i++
                continue
            }
            if (Numbers.isDigits(k) || k.startsWith("+") && i == 0) {
                // "۸۰ و نه": the recogniser wrote only half of eighty-nine as digits
                val unit = if (k.length == 2 && k[1] == '0' && k[0] > '1' && keys.getOrNull(i + 1) == "و") {
                    keys.getOrNull(i + 2)?.takeIf(Numbers::isNumberWord)?.let { Numbers.read(keys, i + 2, loose = false)?.value }
                } else {
                    null
                }
                if (unit != null && unit in 1..9) {
                    out.append(k[0]).append(unit)
                    i += 3
                } else {
                    out.append(k)
                    i++
                }
                continue
            }
            val number = Numbers.read(keys, i, loose) ?: return null
            i = number.next
            if (keys.getOrNull(i) == "تا") { // "سه تا یک" is 111
                val digit = Numbers.read(keys, i + 1, loose = false) ?: return null
                if (number.value !in 2..5 || digit.value > 9) return null
                repeat(number.value) { out.append(digit.value) }
                i = digit.next
            } else {
                out.append(number.value)
            }
        }
        return out.toString()
    }

    private fun complete(d: String): String? = when {
        d.startsWith("+") -> d.takeIf { it.length in 9..16 && (!it.startsWith("+98") || it.length == 13) }
        d.startsWith("00") -> d.takeIf { it.length in 11..17 }
        d.startsWith("0") -> d.takeIf { it.length == 11 }
        d.length == 10 && d[0] == '9' -> "0$d"
        d.length in 3..5 || d.length == 8 || d.length == 12 && d.startsWith("989") -> d
        else -> null
    }
}
