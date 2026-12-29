package app.farman.ui

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

private const val LEFT_TO_RIGHT = '\u2066'
private const val END = '\u2069'

private val numberRun = Regex("""\+?[0-9۰-۹٠-٩](?:[ \-()]?[0-9۰-۹٠-٩…*•]){4,}""")

/** Persian digits; anything that looks like a phone number stays left to right inside the Persian sentence. */
fun String.forDisplay(): String =
    numberRun.replace(this) { "$LEFT_TO_RIGHT${it.value}$END" }.persianDigits()

fun String.persianDigits(): String = buildString(length) {
    for (c in this@persianDigits) append(
        when (c) {
            in '0'..'9' -> '۰' + (c - '0')
            in '٠'..'٩' -> '۰' + (c - '٠')
            else -> c
        },
    )
}

fun Int.persian(): String = toString().persianDigits()

/** Persian resources and right-to-left layout even on a phone set to another language. */
fun Context.inPersian(): Context {
    // Keep only what differs, so that later changes such as rotation or font size still come from the system.
    val config = Configuration().apply {
        fontScale = 0f
        setLocale(Locale("fa", "IR"))
    }
    return createConfigurationContext(config)
}

