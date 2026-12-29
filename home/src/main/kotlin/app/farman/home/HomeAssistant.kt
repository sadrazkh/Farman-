package app.farman.home

import app.farman.core.HaEntity
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The part of Home Assistant's REST API that is needed here. All functions throw [HomeException]. */
internal class HomeAssistant(private val http: HttpClient, url: String, token: String) {
    private val base = HomeUrl.homeAssistantBase(url)
    private val token = token.trim().also {
        // Anything else cannot be in a header, and the platform's own error would quote the token.
        if (it.isEmpty() || it.any { c -> c !in '!'..'~' }) throw HomeException(BAD_TOKEN)
    }

    /** [state] is e.g. "off", "cool" or "unavailable". */
    class Entity(val id: String, val state: String, val attributes: JSONObject) {
        /** Home Assistant refuses a service that the entity does not list; very old versions list nothing. */
        fun supports(feature: Int) =
            attributes.isNull("supported_features") || attributes.optInt("supported_features") and feature != 0
    }

    suspend fun check() {
        val answer = parse { JSONObject(request("GET", "/api/")) }
        if (!answer.optString("message").startsWith("API running")) throw HomeException(NOT_HOME_ASSISTANT)
    }

    suspend fun entity(id: String): Entity {
        if (!ENTITY_ID.matches(id)) throw HomeException("شناسهٔ «$id» درست نیست. وسیله را در تنظیمات > خانه دوباره انتخاب کنید.")
        val json = parse { JSONObject(request("GET", "/api/states/$id", missing = "وسیلهٔ «$id» در هوم اسیستنت پیدا نشد.")) }
        val entity = entity(json)
        if (entity.id != id || entity.state.isEmpty()) throw HomeException(NOT_HOME_ASSISTANT)
        if (entity.state == "unavailable") throw HomeException("این وسیله الان به هوم اسیستنت وصل نیست.")
        return entity
    }

    suspend fun switchable(): List<HaEntity> {
        val states = parse { JSONArray(request("GET", "/api/states")) }
        return (0 until states.length()).mapNotNull { states.optJSONObject(it) }.map(::entity)
            .filter { it.id.substringBefore('.') in DOMAINS }
            .map { HaEntity(it.id, it.attributes.optString("friendly_name").ifBlank { it.id }) }
            .sortedBy { it.name }
    }

    /** @throws HomeException unless Home Assistant says that it carried out the service. */
    suspend fun call(domain: String, service: String, entityId: String, vararg data: Pair<String, Any>) {
        val body = JSONObject().put("entity_id", entityId)
        for ((key, value) in data) body.put(key, value)
        val answer = request("POST", "/api/services/$domain/$service", body.toString())
        try {
            JSONArray(answer) // the states that changed, possibly none
        } catch (_: JSONException) {
            throw HomeException("جواب هوم اسیستنت خوانده نشد؛ معلوم نیست دستور انجام شده باشد.")
        }
    }

    /**
     * Through the entity's own domain: "homeassistant.turn_on" also answers with success when it had to skip the
     * entity because its kind cannot be switched.
     */
    suspend fun switch(entityId: String, on: Boolean) {
        val domain = entityId.substringBefore('.')
        call(if (domain == "group") "homeassistant" else domain, if (on) "turn_on" else "turn_off", entityId)
    }

    private suspend fun request(method: String, path: String, json: String? = null, missing: String? = null): String {
        val response = http.send(HomeUrl.parse(base + path), method, token, json)
        return when (response.status) {
            in 200..299 -> response.body
            401 -> throw HomeException(BAD_TOKEN)
            403 -> throw HomeException("هوم اسیستنت این گوشی را راه نداد. شاید به‌خاطر توکن اشتباه مسدود شده باشد.")
            404 -> throw HomeException(missing ?: NOT_HOME_ASSISTANT)
            400 -> throw HomeException(if (method == "GET") REFUSED_READING else "هوم اسیستنت این دستور را برای این وسیله نپذیرفت (خطای ۴۰۰).")
            // Not Home Assistant itself but a proxy in front of it.
            in 502..504, in 520..527 -> throw HomeException(
                "هوم اسیستنت الان در دسترس نیست (خطای ${response.status.fa()})" +
                    if (method == "GET") "؛ شاید تازه دارد روشن می‌شود. کمی بعد دوباره امتحان کنید."
                    else "؛ معلوم نیست دستور به آن رسیده باشد.",
            )
            in 500..599 -> throw HomeException("هوم اسیستنت نتوانست این کار را انجام دهد (خطای ${response.status.fa()}).")
            else -> throw HomeException("هوم اسیستنت این دستور را نپذیرفت (خطای ${response.status.fa()}).")
        }
    }

    private fun entity(json: JSONObject) =
        Entity(json.optString("entity_id"), json.optString("state"), json.optJSONObject("attributes") ?: JSONObject())

    private inline fun <T> parse(read: () -> T): T = try {
        read()
    } catch (_: JSONException) {
        throw HomeException(NOT_HOME_ASSISTANT)
    }

    private companion object {
        val DOMAINS = setOf("climate", "switch", "light", "fan", "input_boolean")
        val ENTITY_ID = Regex("[a-z0-9_]+\\.[a-z0-9_]+")
        const val BAD_TOKEN = "توکن هوم اسیستنت درست نیست. در تنظیمات > خانه یک توکن تازه وارد کنید."
        const val REFUSED_READING = "هوم اسیستنت درخواست را نپذیرفت (خطای ۴۰۰). اگر از راه پراکسی وصل می‌شوید، " +
            "نشانی پراکسی باید در trusted_proxies هوم اسیستنت باشد."
        const val NOT_HOME_ASSISTANT = "در این آدرس هوم اسیستنت پیدا نشد. آدرس را در تنظیمات > خانه بررسی کنید."
    }
}
