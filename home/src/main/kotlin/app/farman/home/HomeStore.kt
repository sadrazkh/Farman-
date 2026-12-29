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
import org.json.JSONObject

/** The configuration, and the last state sent to the air conditioner, in a file that Android never backs up. */
internal class HomeStore(context: Context, private val cipher: TokenCipher) : HomeConfigStore {
    private val store = dataStore(File(context.applicationContext.noBackupFilesDir, "home.preferences_pb"))

    override val config: Flow<HomeConfig> = preferences().map(::read).distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun update(transform: (HomeConfig) -> HomeConfig) {
        store.edit { stored ->
            val old = read(stored)
            val new = transform(old)
            stored[CONFIG] = HomeJson.write(new).toString()
            // Unchanged also covers "could not be decrypted right now": saving something else must not erase it.
            if (new.haToken != old.haToken) {
                val encrypted = new.haToken?.takeIf { it.isNotBlank() }?.let(cipher::encrypt)
                if (encrypted == null) stored.remove(TOKEN) else stored[TOKEN] = encrypted
            }
        }
    }

    /** Null until something was sent. */
    suspend fun lastAcState(): AcState? = preferences().first()[AC_STATE]?.let { text ->
        HomeJson.parse(text) { json ->
            AcState(
                power = json.getBoolean("power"),
                temperature = json.getInt("temperature"),
                mode = HomeJson.enumOr(json.optString("mode"), AcMode.COOL),
                fan = HomeJson.enumOr(json.optString("fan"), AcFan.AUTO),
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
        val config = stored[CONFIG]?.let { text -> HomeJson.parse(text, HomeJson::read) } ?: HomeConfig()
        return config.copy(haToken = stored[TOKEN]?.let(cipher::decrypt))
    }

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
