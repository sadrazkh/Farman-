package app.farman.home

import app.farman.core.AcState
import java.net.URLEncoder

/**
 * Addresses that relays such as Tasmota or ESP boards react to. They are called with GET; an address written as
 * "POST http://…" is called with POST and an empty body.
 */
internal class Webhook(private val http: HttpClient) {
    /** @throws HomeException unless the device answered with success. */
    suspend fun call(address: String) {
        val (method, url) = split(address)
        val response = http.send(HomeUrl.parse(url), method)
        when (response.status) {
            in 200..299 -> Unit
            401, 403 -> throw HomeException("دستگاه اجازه نداد (خطای ${response.status.fa()}). رمزش را بررسی کنید.")
            404 -> throw HomeException("دستگاه جواب داد ولی این آدرس را نمی‌شناسد. آدرس را در تنظیمات > خانه بررسی کنید.")
            else -> throw HomeException("دستگاه خطا داد (${response.status.fa()}).")
        }
    }

    private fun split(address: String): Pair<String, String> {
        val text = address.trim()
        val method = text.substringBefore(' ').uppercase()
        return if (method == "GET" || method == "POST") method to text.substringAfter(' ') else "GET" to text
    }

    companion object {
        const val POWER = "{power}"
        const val TEMPERATURE = "{temp}"
        const val MODE = "{mode}"
        const val FAN = "{fan}"
        const val SWING = "{swing}"

        fun fill(template: String, state: AcState): String = listOf(
            POWER to if (state.power) "on" else "off",
            TEMPERATURE to state.temperature.toString(),
            MODE to state.mode.name.lowercase(),
            FAN to state.fan.name.lowercase(),
            SWING to if (state.swing) "on" else "off",
        ).fold(template) { text, (name, value) -> text.replace(name, URLEncoder.encode(value, "UTF-8")) }
    }
}
