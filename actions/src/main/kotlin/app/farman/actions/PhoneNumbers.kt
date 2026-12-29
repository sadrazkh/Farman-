package app.farman.actions

internal object PhoneNumbers {
    private val EMERGENCY = setOf("110", "112", "115", "125")
    private const val LRM = '\u200E'

    /** Something Android can dial: ASCII digits, a leading +, and the *, #, pause characters some contacts contain. */
    fun dialable(raw: String): String {
        val text = buildString {
            for (c in raw) {
                val digit = Character.digit(c, 10)
                when {
                    digit >= 0 -> append(digit)
                    c == '+' && isEmpty() -> append(c)
                    c in "*#,;" -> append(c)
                }
            }
        }
        return when {
            text.length == 10 && text.startsWith("9") && text.isDigits() -> "0$text"
            // "+98 (0) 912 …": the zero is only for calls inside the country.
            text.length == 14 && text.startsWith("+980") -> "+98" + text.drop(4)
            text.length == 15 && text.startsWith("00980") -> "+98" + text.drop(5)
            text.length == 12 && text.startsWith("98") && text.isDigits() -> "+$text"
            else -> text
        }
    }

    /** Equal for all ways of writing one number: +98912…, 0098912…, 98912… and 912… all become 0912…. */
    fun key(raw: String): String {
        val number = dialable(raw)
        val international = when {
            number.startsWith("+") -> number.drop(1)
            number.startsWith("00") -> number.drop(2)
            else -> return number
        }
        val national = international.removePrefix("98").removePrefix("0")
        return if (international.startsWith("98") && national.length == 10) "0$national" else "+$international"
    }

    /** Digits with country code and without +, as chat links want it; null when the country cannot be known. */
    fun international(raw: String): String? {
        val key = key(raw)
        return when {
            !key.removePrefix("+").isDigits() -> null
            key.startsWith("+") -> key.drop(1)
            key.startsWith("0") -> if (key.length == 11) "98" + key.drop(1) else null
            else -> key.takeIf { it.length >= 11 }
        }
    }

    /** The mark keeps a leading + on the left inside Persian text. */
    fun display(raw: String): String = key(raw).let { if (it.startsWith("+")) LRM + it else it }

    fun isMobile(raw: String): Boolean = key(raw).let { it.length == 11 && it.startsWith("09") }

    fun isEmergency(raw: String): Boolean = key(raw) in EMERGENCY

    /** Codes such as *140# can change settings or cost money, so they are never dialled directly. */
    fun isServiceCode(raw: String): Boolean = raw.any { it == '*' || it == '#' }

    fun isPlausible(raw: String): Boolean = dialable(raw).count(Char::isDigit) >= 3

    private fun String.isDigits() = isNotEmpty() && all { it in '0'..'9' }
}
