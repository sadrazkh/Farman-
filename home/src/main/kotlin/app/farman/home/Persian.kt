package app.farman.home

import app.farman.core.AcFan
import app.farman.core.AcMode

internal fun Number.fa(): String = toString().map {
    when (it) {
        in '0'..'9' -> '۰' + (it - '0')
        '.' -> '٫'
        else -> it
    }
}.joinToString("")

internal val AcMode.fa: String
    get() = when (this) {
        AcMode.AUTO -> "خودکار"
        AcMode.COOL -> "سرمایش"
        AcMode.HEAT -> "گرمایش"
        AcMode.DRY -> "رطوبت‌گیری"
        AcMode.FAN -> "فن"
    }

internal val AcFan.fa: String
    get() = when (this) {
        AcFan.AUTO -> "خودکار"
        AcFan.LOW -> "کم"
        AcFan.MEDIUM -> "متوسط"
        AcFan.HIGH -> "زیاد"
    }

/** Half-spaces and Arabic letter forms make equal words look different. */
internal fun words(text: String): List<String> =
    text.replace('ك', 'ک').replace('ي', 'ی').replace('ى', 'ی').split(' ', '\u200c', '\u00a0', '\t').filter { it.isNotEmpty() }
