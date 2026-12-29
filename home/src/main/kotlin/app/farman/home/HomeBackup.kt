package app.farman.home

import app.farman.core.HomeConfig

/** The home setup as a file that the user keeps, for a new phone or after installing the app again. */
object HomeBackup {
    private const val KIND = "farman-home"
    private const val VERSION = 1
    private const val MAX_DEVICES = 500

    /** Without the Home Assistant token; webhook addresses are written as they are, secrets included. */
    fun write(config: HomeConfig): String =
        HomeJson.write(config.copy(haToken = null)).put("kind", KIND).put("version", VERSION).toString(2)

    /** Null if [text] was not written by [write], or by a later version whose meaning is not known here. */
    fun read(text: String): HomeConfig? = HomeJson.parse(text) { json ->
        if (json.optString("kind") != KIND || json.optInt("version") != VERSION) null else HomeJson.read(json)
    }?.takeIf { it.devices.size <= MAX_DEVICES }

    /**
     * What to store when [saved] replaces [current]. The token stays only if it goes to the same address as before: a
     * file from somebody else must not lead it to another server.
     */
    fun restore(current: HomeConfig, saved: HomeConfig): HomeConfig =
        saved.copy(haToken = current.haToken.takeIf { !saved.haUrl.isNullOrBlank() && saved.haUrl == current.haUrl })
}
