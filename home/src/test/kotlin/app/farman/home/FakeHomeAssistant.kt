package app.farman.home

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Answers like the REST API of Home Assistant, including what it refuses and what it silently skips. Written from
 * knowledge of its source code, not compared with a running one.
 */
internal class FakeHomeAssistant(private val token: String, private val path: String = "") {
    class Entity(var state: String, val attributes: MutableMap<String, Any?>)

    val entities = LinkedHashMap<String, Entity>()

    /** Services that really ran, e.g. "climate.turn_on climate.ac". */
    val ran = mutableListOf<String>()

    fun climate(
        id: String = "climate.ac",
        state: String = "cool",
        features: Int? = TARGET_TEMPERATURE or FAN_MODE or SWING_MODE or TURN_OFF or TURN_ON,
        vararg more: Pair<String, Any?>,
    ) = Entity(
        state,
        linkedMapOf<String, Any?>(
            "hvac_modes" to listOf("off", "cool", "heat", "dry", "fan_only", "heat_cool"),
            "min_temp" to 16, "max_temp" to 30, "target_temp_step" to 1,
            "fan_modes" to listOf("auto", "low", "medium", "high"), "swing_modes" to listOf("off", "vertical"),
            "current_temperature" to 28.5, "temperature" to 24, "fan_mode" to "auto", "swing_mode" to "off",
            "friendly_name" to "کولر",
        ).apply {
            if (features != null) put("supported_features", features)
            putAll(more)
        },
    ).also { entities[id] = it }

    fun add(id: String, state: String = "off") = Entity(state, linkedMapOf("friendly_name" to id)).also { entities[id] = it }

    private class Refused(val status: Int) : Exception()

    fun answer(request: Request): Reply {
        if (!request.path.startsWith(path)) return Reply(404, "proxy: no such site", type = "text/plain")
        val route = request.path.removePrefix(path)
        // The web page itself needs no token.
        if (route == "/") return Reply(body = "<!DOCTYPE html><title>Home Assistant</title>", type = "text/html")
        if (!route.startsWith("/api/")) return text(404)
        if (request.token != "Bearer $token") return text(401)
        val parts = route.removePrefix("/api/").split('/')
        return when {
            route == "/api/" -> get(request) { """{"message":"API running."}""" }
            route == "/api/states" -> get(request) { JSONArray(entities.map { json(it.key) }).toString() }
            parts.size == 2 && parts[0] == "states" ->
                if (parts[1] in entities) get(request) { json(parts[1]).toString() }
                else Reply(404, """{"message":"Entity not found."}""")
            parts.size == 3 && parts[0] == "services" -> when {
                request.method != "POST" -> text(405)
                else -> service(parts[1], parts[2], request.body)
            }
            else -> text(404)
        }
    }

    private fun get(request: Request, body: () -> String) = if (request.method == "GET") Reply(body = body()) else text(405)

    private fun text(status: Int) = Reply(status, "$status: refused", type = "text/plain")

    private fun json(id: String): JSONObject {
        val entity = entities.getValue(id)
        val attributes = JSONObject()
        for ((name, value) in entity.attributes) {
            // An entity that is not connected shows only what it is, not what it is set to.
            if (entity.state == "unavailable" && name in SETTINGS) continue
            attributes.put(name, if (value is List<*>) JSONArray(value) else value ?: JSONObject.NULL)
        }
        return JSONObject().put("entity_id", id).put("state", entity.state).put("attributes", attributes)
            .put("last_changed", "2026-12-29T10:00:00+00:00").put("context", JSONObject().put("id", "01J"))
    }

    private fun service(domain: String, service: String, body: String): Reply {
        val data = try {
            JSONObject(body)
        } catch (_: JSONException) {
            return Reply(400, """{"message":"Data should be valid JSON."}""")
        }
        return try {
            Reply(body = JSONArray(run(domain, service, data).map(::json)).toString())
        } catch (e: Refused) {
            text(e.status)
        }
    }

    private fun run(domain: String, service: String, data: JSONObject): List<String> {
        val extra = data.keys().asSequence().toSet() - "entity_id"
        val id = data.optString("entity_id").ifEmpty { throw Refused(400) }
        if (domain == "homeassistant" && service in SWITCHES) {
            // Entities whose own domain has no such service are skipped with a line in the log.
            if (id.substringBefore('.') !in SWITCHABLE) return emptyList()
            return run(id.substringBefore('.'), service, data)
        }
        val known = if (domain == "climate") service in CLIMATE_DATA else domain in SWITCHABLE && service in SWITCHES
        if (!known) throw Refused(400)
        val needed = CLIMATE_DATA[service].takeIf { domain == "climate" }
        if (extra != setOfNotNull(needed)) throw Refused(400)
        val value = needed?.let(data::get)
        if (needed == "temperature" && value !is Number) throw Refused(400)
        if (needed == "hvac_mode" && value !in HVAC_MODES) throw Refused(400)

        val entity = entities[id]
        // Missing, of another domain, or not connected: nothing happens and the answer is still 200.
        if (entity == null || id.substringBefore('.') != domain || entity.state == "unavailable") return emptyList()
        if (domain == "climate") climate(entity, service, value) else entity.state = service.removePrefix("turn_")
        ran += "$domain.$service $id" + (value?.let { " $it" } ?: "")
        return listOf(id)
    }

    private fun climate(entity: Entity, service: String, value: Any?) {
        val features = entity.attributes["supported_features"] as Int?
        val needed = when (service) {
            "turn_on" -> TURN_ON
            "turn_off" -> TURN_OFF
            "set_temperature" -> TARGET_TEMPERATURE or TARGET_RANGE
            "set_fan_mode" -> FAN_MODE
            "set_swing_mode" -> SWING_MODE
            else -> 0
        }
        if (features != null && needed != 0 && features and needed == 0) throw Refused(500)
        fun offered(list: String) {
            if (value !in entity.attributes[list] as List<*>) throw Refused(500)
        }
        when (service) {
            "turn_on" -> entity.state = "cool"
            "turn_off" -> entity.state = "off"
            "set_hvac_mode" -> {
                offered("hvac_modes")
                entity.state = value as String
            }
            "set_fan_mode" -> {
                offered("fan_modes")
                entity.attributes["fan_mode"] = value
            }
            "set_swing_mode" -> {
                offered("swing_modes")
                entity.attributes["swing_mode"] = value
            }
            "set_temperature" -> {
                val temperature = (value as Number).toDouble()
                val limits = listOf("min_temp", "max_temp").map { (entity.attributes[it] as Number).toDouble() }
                if (temperature < limits[0] || temperature > limits[1]) throw Refused(500)
                entity.attributes["temperature"] = value
            }
        }
    }

    companion object {
        const val TARGET_TEMPERATURE = 1
        const val TARGET_RANGE = 2
        const val FAN_MODE = 8
        const val SWING_MODE = 32
        const val TURN_OFF = 128
        const val TURN_ON = 256
        private val HVAC_MODES = setOf("off", "heat", "cool", "heat_cool", "auto", "dry", "fan_only")
        private val SETTINGS = setOf("temperature", "current_temperature", "fan_mode", "swing_mode")
        private val SWITCHES = setOf("turn_on", "turn_off")
        private val SWITCHABLE = setOf("climate", "light", "switch", "fan", "input_boolean")

        /** The one piece of data each service takes besides the entity. */
        private val CLIMATE_DATA = mapOf(
            "turn_on" to null, "turn_off" to null, "set_hvac_mode" to "hvac_mode", "set_temperature" to "temperature",
            "set_fan_mode" to "fan_mode", "set_swing_mode" to "swing_mode",
        )
    }
}
