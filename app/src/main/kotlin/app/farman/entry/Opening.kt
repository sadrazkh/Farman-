package app.farman.entry

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle

/**
 * How the main screen was opened. Any app may open it and then play speech at the microphone, so only what Android
 * itself vouches for counts as the user's own hand; for everything else calls and messages wait for a tap.
 */
internal object Opening {
    /**
     * The alias used by the tile, the widget and the shortcut. It is not exported, so an intent that names it was made
     * by this app.
     */
    private const val OWN_ENTRY = "app.farman.entry.ListenHere"

    const val ACTION_LISTEN = "app.farman.action.LISTEN"

    fun listenIntent(context: Context): Intent = Intent(ACTION_LISTEN)
        .setClassName(context, OWN_ENTRY)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** [caller] and [homeApp] are package names; null if not known. */
    fun byUser(intent: Intent, caller: String?, homeApp: String?): Boolean = when {
        intent.component?.className == OWN_ENTRY -> true
        // Long press on the home button and the like. Assist apps are started by the system's own user interface.
        intent.action == Intent.ACTION_ASSIST -> caller in SYSTEM
        // A tap on the icon. Without a chosen home app Android names itself, which proves nothing.
        intent.action == Intent.ACTION_MAIN -> caller != null && caller == homeApp && caller !in SYSTEM
        // VOICE_COMMAND comes from headsets, by way of a system app that differs between phones.
        else -> false
    }

    /**
     * The package that started [activity] with its current intent, or null. Call it only in onCreate and onNewIntent,
     * while Android's note belongs to that intent.
     */
    fun caller(activity: Activity, android: Int = Build.VERSION.SDK_INT): String? {
        // Before this version it was not checked that the caller had given its own name.
        if (android < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val given = activity.intent
        return try {
            // Extras come before Android's own note and are written by the caller.
            activity.intent = Intent(given).replaceExtras(null as Bundle?)
            activity.referrer?.takeIf { it.scheme == "android-app" }?.host
        } finally {
            activity.intent = given
        }
    }

    fun homeApp(context: Context): String? = context.packageManager
        .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName

    private val SYSTEM = setOf("android", "com.android.systemui")
}
