package app.farman.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

data class Settings(
    val confirmCalls: Boolean = true,
    val spokenReplies: Boolean = true,
    val listenOnOpen: Boolean = false,
    /** The welcome screen has been answered, with or without giving the microphone permission. */
    val welcomed: Boolean = false,
)

interface SettingsStore {
    val settings: Flow<Settings>
    suspend fun update(transform: (Settings) -> Settings)
}

private val Context.dataStore by preferencesDataStore(
    name = "app_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class DataStoreSettings(private val store: DataStore<Preferences>) : SettingsStore {
    constructor(context: Context) : this(context.applicationContext.dataStore)

    override val settings: Flow<Settings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map(::read)

    override suspend fun update(transform: (Settings) -> Settings) {
        store.edit { prefs ->
            val new = transform(read(prefs))
            prefs[CONFIRM_CALLS] = new.confirmCalls
            prefs[SPOKEN_REPLIES] = new.spokenReplies
            prefs[LISTEN_ON_OPEN] = new.listenOnOpen
            prefs[WELCOMED] = new.welcomed
        }
    }

    private fun read(prefs: Preferences): Settings {
        val default = Settings()
        return Settings(
            confirmCalls = prefs[CONFIRM_CALLS] ?: default.confirmCalls,
            spokenReplies = prefs[SPOKEN_REPLIES] ?: default.spokenReplies,
            listenOnOpen = prefs[LISTEN_ON_OPEN] ?: default.listenOnOpen,
            welcomed = prefs[WELCOMED] ?: default.welcomed,
        )
    }

    private companion object {
        val CONFIRM_CALLS = booleanPreferencesKey("confirm_calls")
        val SPOKEN_REPLIES = booleanPreferencesKey("spoken_replies")
        val LISTEN_ON_OPEN = booleanPreferencesKey("listen_on_open")
        val WELCOMED = booleanPreferencesKey("welcomed")
    }
}
