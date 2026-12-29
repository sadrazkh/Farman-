package app.farman.home

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.HomeConfig
import app.farman.core.HomeConfigStore
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The configuration, and the last state sent to the air conditioner, in a file that Android never backs up. */
internal class HomeStore(context: Context, private val cipher: TokenCipher) : HomeConfigStore {
    private val store = dataStore(File(context.applicationContext.noBackupFilesDir, "home.preferences_pb"))

    override val config: Flow<HomeConfig> = preferences().map(::read).distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun update(transform: (HomeConfig) -> HomeConfig) {
        store.edit { stored ->
            val old = read(stored)
            val new = transform(old)
            stored[CONFIG] = toJson(new).toString()
            // Unchanged also covers "could not be decrypted right now": saving something else must not erase it.
            if (new.haToken != old.haToken) {
                val encrypted = new.haToken?.takeIf { it.isNotBlank() }?.let(cipher::encrypt)
                if (encrypted == null) stored.remove(TOKEN) else stored[TOKEN] = encrypted
            }
        }
    }

    /** Null until something was sent. */
    suspend fun lastAcState(): AcState? = preferences().first()[AC_STATE]?.let { text ->
        readJson(text) { json ->
            AcState(
                power = json.getBoolean("power"),
                temperature = json.getInt("temperature"),
                mode = enumOr(json.optString("mode"), AcMode.COOL),
                fan = enumOr(json.optString("fan"), AcFan.AUTO),
                swing = json.getBoolean("swing"),
            )
        }
    }

    /** Called after sending; a full disk must not turn that into a failure. */
    suspend fun saveAcState(state: AcState) {
        val json = JSONObject().put("power", state.power).put("temperature", state.temperature)
            .put("mode", state.mode.name).put("fan", state.fan.name).put("swing", state.swing)
        try {
            store.edit { it[AC_STATE] = json.toString() }
        } catch (_: IOException) {
            // The next relative change then starts from an older state.
        }
    }

    private fun preferences() = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }

    private fun read(stored: Preferences): HomeConfig {
        val config = stored[CONFIG]?.let { text -> readJson(text, ::fromJson) } ?: HomeConfig()
        return config.copy(haToken = stored[TOKEN]?.let(cipher::decrypt))
    }

    private fun toJson(config: HomeConfig) = JSONObject()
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

    private fun fromJson(json: JSONObject) = HomeConfig(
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

    private fun <T> readJson(text: String, read: (JSONObject) -> T): T? = try {
        read(JSONObject(text))
    } catch (_: JSONException) {
        null
    }

    private fun JSONObject.text(name: String) = if (isNull(name)) null else getString(name)

    private fun JSONArray.objects() = List(length(), ::getJSONObject)

    private inline fun <reified T : Enum<T>> enumOr(name: String, default: T) =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        val CONFIG = stringPreferencesKey("config")
        val TOKEN = stringPreferencesKey("ha_token_encrypted")
        val AC_STATE = stringPreferencesKey("ac_state")

        /** DataStore allows only one instance per file in a process. */
        val stores = ConcurrentHashMap<File, DataStore<Preferences>>()

        fun dataStore(file: File): DataStore<Preferences> = stores.computeIfAbsent(file) {
            PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) { file }
        }
    }
}
