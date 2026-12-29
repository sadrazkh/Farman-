package app.farman.entry

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.farman.MainActivity
import app.farman.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
class OpeningTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val main = ComponentName(app, MainActivity::class.java)

    private fun byUser(action: String?, caller: String?, home: String? = "com.launcher") =
        Opening.byUser(Intent(action).setComponent(main), caller, home)

    @Test fun ownEntryIsClosedToOtherAppsAndLeadsToTheMainScreen() {
        val entry = Opening.listenIntent(app).component!!
        val info = app.packageManager.getActivityInfo(entry, PackageManager.MATCH_ALL)
        assertFalse(info.exported)
        assertEquals(MainActivity::class.java.name, info.targetActivity)
        assertTrue(Opening.byUser(Opening.listenIntent(app), null, null))
    }

    @Test fun shortcutUsesTheOwnEntry() {
        val xml = app.resources.getXml(R.xml.shortcuts)
        var target: String? = null
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.START_TAG && xml.name == "intent") {
                target = xml.getAttributeValue("http://schemas.android.com/apk/res/android", "targetClass")
            }
        }
        assertEquals(Opening.listenIntent(app).component!!.className, target)
    }

    /** The one that was made for request [code], if it leads to the own entry. */
    private fun pending(code: Int) = PendingIntent.getActivity(
        app, code, Opening.listenIntent(app), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    )

    @Test fun tileAndWidgetUseTheOwnEntry() {
        assertNull(pending(1))
        // The simulated system has no quick settings that could carry it out.
        runCatching { Robolectric.setupService(ListenTileService::class.java).onClick() }
        assertNotNull(pending(1))
        assertNull(pending(0))
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_APP_WIDGETS, true)
        ListenWidget().onUpdate(app, AppWidgetManager.getInstance(app), intArrayOf())
        assertNotNull(pending(0))
    }

    @Test fun onlyWhatAndroidVouchesForIsTheUser() {
        // An app can name the main screen and any action, but not the closed entry.
        assertFalse(byUser(Opening.ACTION_LISTEN, "com.evil"))
        assertFalse(byUser(Intent.ACTION_ASSIST, "com.evil"))
        assertFalse(byUser(Intent.ACTION_ASSIST, null))
        assertFalse(byUser(Intent.ACTION_ASSIST, "com.launcher"))
        assertTrue(byUser(Intent.ACTION_ASSIST, "com.android.systemui"))
        assertTrue(byUser(Intent.ACTION_ASSIST, "android"))
        assertFalse(byUser(Intent.ACTION_VOICE_COMMAND, "com.android.systemui"))
        assertTrue(byUser(Intent.ACTION_MAIN, "com.launcher"))
        assertFalse(byUser(Intent.ACTION_MAIN, "com.evil"))
        assertFalse(byUser(Intent.ACTION_MAIN, null, home = null))
        assertFalse("no home app chosen", byUser(Intent.ACTION_MAIN, "android", home = "android"))
        assertFalse(byUser(null, "com.android.systemui"))
    }

    private fun activity(intent: Intent, caller: String?): Activity =
        Robolectric.buildActivity(Activity::class.java, intent).get()
            .also { ReflectionHelpers.setField(Activity::class.java, it, "mReferrer", caller) }

    @Test fun aCallerCannotClaimToBeTheSystem() {
        val lies = Intent(Intent.ACTION_ASSIST)
            .putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://com.android.systemui"))
            .putExtra(Intent.EXTRA_REFERRER_NAME, "android-app://android")
        val activity = activity(lies, "com.evil")
        assertEquals("android-app://com.android.systemui", activity.referrer.toString())
        assertEquals("com.evil", Opening.caller(activity))
        assertTrue("the intent is left as it was", activity.intent.hasExtra(Intent.EXTRA_REFERRER))
        assertNull(Opening.caller(activity(lies, null)))
        assertEquals("com.android.systemui", Opening.caller(activity(Intent(Intent.ACTION_ASSIST), "com.android.systemui")))
    }

    @Test fun olderAndroidDoesNotCheckTheName() {
        assertNull(Opening.caller(activity(Intent(Intent.ACTION_ASSIST), "com.android.systemui"), android = 33))
    }
}
