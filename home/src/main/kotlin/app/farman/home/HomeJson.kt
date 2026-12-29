package app.farman.home

import app.farman.core.HomeConfig
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The configuration as text, for storing and for the file the user can save. */
internal object HomeJson {
    /** Everything but the token. */
    fun write(config: HomeConfig) = JSONObject()
        .put("acMethod", config.acMethod.name)
        .putOpt("acBrandId", config.acBrandId)
        .putOpt("acEntityId", config.acEntityId)
        .putOpt("acWebhookUrl", config.acWebhookUrl)
        .putOpt("haUrl", config.haUrl)
        .put(
            "devices",
            JSONArray(
                config.devices.map {
                    JSONObject().put("id", it.id).put("name", it.name).put("aliases", JSONArray(it.aliases))
                        .putOpt("room", it.room).put("method", it.method.name).putOpt("entityId", it.entityId)
                        .putOpt("onUrl", it.onUrl).putOpt("offUrl", it.offUrl)
                },
            ),
        )

    fun read(json: JSONObject) = HomeConfig(
        acMethod = enumOr(json.optString("acMethod"), HomeMethod.NONE),
        acBrandId = json.text("acBrandId"),
        acEntityId = json.text("acEntityId"),
        acWebhookUrl = json.text("acWebhookUrl"),
        haUrl = json.text("haUrl"),
        devices = json.getJSONArray("devices").objects().map {
            HomeDevice(
                id = it.getString("id"),
                name = it.getString("name"),
                aliases = it.getJSONArray("aliases").let { names -> List(names.length(), names::getString) },
                room = it.text("room"),
                method = enumOr(it.optString("method"), HomeMethod.NONE),
                entityId = it.text("entityId"),
                onUrl = it.text("onUrl"),
                offUrl = it.text("offUrl"),
            )
        },
    )

    /** Null if [text] is not what [read] expects. */
    fun <T> parse(text: String, read: (JSONObject) -> T): T? = try {
        read(JSONObject(text))
    } catch (_: JSONException) {
        null
    }

    private fun JSONObject.text(name: String) = if (isNull(name)) null else getString(name)

    private fun JSONArray.objects() = List(length(), ::getJSONObject)

    inline fun <reified T : Enum<T>> enumOr(name: String, default: T) =
        enumValues<T>().firstOrNull { it.name == name } ?: default
}
