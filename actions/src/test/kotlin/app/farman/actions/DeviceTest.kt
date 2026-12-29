package app.farman.actions

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Process
import android.provider.AlarmClock
import android.provider.Settings
import android.view.KeyEvent
import app.farman.core.Command
import app.farman.core.LevelChange
import app.farman.core.MediaAction
import app.farman.core.Preparation
import app.farman.core.Question
import app.farman.core.SettingsPage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowCameraCharacteristics
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
class DeviceTest {
    private val audio get() = app.getSystemService(AudioManager::class.java)

    @Test fun alarm() = runTest {
        install("com.clock", "Clock", actionFilter(AlarmClock.ACTION_SET_ALARM))
        val action = handler().prepare(Command.SetAlarm(6, 45, "ورزش", setOf(Calendar.SATURDAY))).action()
        assertEquals("زنگ ساعت شش و چهل و پنج دقیقهٔ صبح، هر شنبه، برای «ورزش»", action.summary)
        assertNull(nextIntent())
        assertTrue(action.run().ok)
        val intent = nextIntent()!!
        assertEquals(6, intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1))
        assertEquals(45, intent.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))
        assertEquals(arrayListOf(Calendar.SATURDAY), intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS))
        assertTrue(intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false))
    }

    /** The fake clock says 19:30. */
    @Test fun alarmDayIsSaidAndNeverSilentlyWrong() = runTest {
        install("com.clock", "Clock", actionFilter(AlarmClock.ACTION_SET_ALARM))
        suspend fun ask(hour: Int, offset: Int?) = handler().prepare(Command.SetAlarm(hour, 0, dayOffset = offset))
        assertEquals("زنگ ساعت هفت صبح، فردا", ask(7, null).action().summary)
        assertEquals("زنگ ساعت هفت صبح، فردا", ask(7, 1).action().summary)
        assertTrue(ask(22, null).action().summary.endsWith("، امروز"))
        assertTrue(ask(22, 0).action().summary.endsWith("، امروز"))
        assertEquals(
            "برنامهٔ ساعت این زنگ را برای امروز می‌گذارد، نه فردا. امروز بعد از این ساعت دوباره بگویید.",
            ask(22, 1).failure(),
        )
        assertEquals("این ساعت امروز گذشته است؛ برای فردا بگویید «فردا».", ask(7, 0).failure())
        listOf(7, 22).forEach {
            assertEquals(
                "برنامهٔ ساعت زنگ را برای پس‌فردا نمی‌گذارد. یک روز قبل، بعد از همین ساعت، بگویید «فردا».",
                ask(it, 2).failure(),
            )
        }
        assertNull(nextIntent())
    }

    @Test fun timer() = runTest {
        handler().prepare(Command.SetTimer(600)).failure()
        install("com.clock", "Clock", actionFilter(AlarmClock.ACTION_SET_TIMER))
        val action = handler().prepare(Command.SetTimer(600)).action()
        assertEquals("زمان‌سنج ده دقیقه", action.summary)
        action.run()
        assertEquals(600, nextIntent()!!.getIntExtra(AlarmClock.EXTRA_LENGTH, -1))
        handler().prepare(Command.SetTimer(0)).failure()
        handler().prepare(Command.SetAlarm(25, 0)).failure()
    }

    @Test fun flashlight() = runTest {
        handler().prepare(Command.Flashlight(true)).failure()
        val cameras = app.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val characteristics = ShadowCameraCharacteristics.newCameraCharacteristics()
        Shadow.extract<ShadowCameraCharacteristics>(characteristics)
            .set(CameraCharacteristics.FLASH_INFO_AVAILABLE, true)
        shadowOf(cameras).addCamera("0", characteristics)
        cameras.setTorchMode("0", false)
        val action = handler().prepare(Command.Flashlight(true)).action()
        assertFalse(shadowOf(cameras).getTorchMode("0"))
        assertTrue(action.run().ok)
        assertTrue(shadowOf(cameras).getTorchMode("0"))
    }

    @Test fun volume() = runTest {
        shadowOf(audio).setStreamMaxVolume(10)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 2, 0)
        suspend fun change(change: LevelChange): Int {
            assertTrue(handler().prepare(Command.Volume(change)).action().run().ok)
            return audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        }
        assertEquals(6, change(LevelChange.Percent(60)))
        assertTrue(change(LevelChange.Up) > 6)
        assertEquals(10, change(LevelChange.Max))
        assertTrue(change(LevelChange.Down) < 10)
        assertEquals(1, change(LevelChange.Percent(1)))
        assertEquals(0, change(LevelChange.Min))
    }

    @Test fun brightnessAsksForAccessFirst() = runTest {
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(
            AppOpsManager.OPSTR_WRITE_SETTINGS, Process.myUid(), app.packageName, AppOpsManager.MODE_ERRORED,
        )
        val result = handler().prepare(Command.Brightness(LevelChange.Max)).action().run()
        assertFalse(result.ok)
        val intent = nextIntent()!!
        assertEquals(Settings.ACTION_MANAGE_WRITE_SETTINGS, intent.action)
        assertEquals(app.packageName, intent.data!!.schemeSpecificPart)
    }

    @Test fun brightnessWithAccess() = runTest {
        val result = handler().prepare(Command.Brightness(LevelChange.Percent(50))).action().run()
        assertEquals("روشنایی روی پنجاه درصد است.", result.message)
        assertEquals(
            Brightness.toSetting(0.5),
            Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS),
        )
    }

    @Test fun brightnessCurve() {
        assertEquals(255, Brightness.toSetting(1.0))
        assertEquals(1, Brightness.toSetting(0.0))
        assertTrue(Brightness.toSetting(0.5) in 15..30)
        for (percent in 10..100 step 10) {
            assertEquals(percent / 100.0, Brightness.toSlider(Brightness.toSetting(percent / 100.0)), 0.04)
        }
    }

    @Test fun media() = runTest {
        handler().prepare(Command.Media(MediaAction.NEXT)).action().run()
        assertEquals(
            listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP),
            shadowOf(audio).dispatchedMediaKeyEvents.map { it.action },
        )
        assertTrue(shadowOf(audio).dispatchedMediaKeyEvents.all { it.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT })
    }

    @Test fun navigationFallsBackToAnyMap() = runTest {
        shadowOf(app).checkActivities(true)
        assertFalse(handler().prepare(Command.Navigate("میدان آزادی")).action().run().ok)
        install("ir.balad", "Balad", actionFilter(Intent.ACTION_VIEW, "geo"))
        assertTrue(handler().prepare(Command.Navigate("میدان آزادی")).action().run().ok)
        assertEquals("geo:0,0?q=میدان آزادی", android.net.Uri.decode(nextIntent()!!.dataString))
        install("maps", "Maps", actionFilter(Intent.ACTION_VIEW, "google.navigation"))
        handler().prepare(Command.Navigate("میدان آزادی")).action().run()
        assertEquals("google.navigation", nextIntent()!!.data!!.scheme)
    }

    @Test fun webSearchEncodesTheQuery() = runTest {
        handler().prepare(Command.WebSearch("قیمت دلار & طلا")).action().run()
        assertEquals("قیمت دلار & طلا", nextIntent()!!.data!!.getQueryParameter("q"))
    }

    @Test fun wifiPanelTellsTheUserToSwitch() = runTest {
        val result = handler().prepare(Command.OpenSettings(SettingsPage.WIFI)).action().run()
        assertContains(result.message, "خودتان")
        assertEquals(Settings.Panel.ACTION_WIFI, nextIntent()!!.action)
    }

    @Test @Config(sdk = [28]) fun noPanelsBeforeAndroid10() = runTest {
        handler().prepare(Command.OpenSettings(SettingsPage.WIFI)).action().run()
        assertEquals(Settings.ACTION_WIFI_SETTINGS, nextIntent()!!.action)
    }

    @Test fun everySettingsPageOpensSomething() = runTest {
        SettingsPage.entries.forEach {
            assertTrue(handler().prepare(Command.OpenSettings(it)).action().run().ok)
            nextIntent()!!
        }
    }

    @Test fun questions() = runTest {
        suspend fun ask(question: Question) = handler().prepare(Command.Ask(question)).action().run().message
        assertEquals("ساعت هفت و سی دقیقهٔ شب است.", ask(Question.TIME))
        assertEquals("امروز سه‌شنبه، هشتم دی هزار و چهارصد و پنج است.", ask(Question.DATE))
        @Suppress("DEPRECATION")
        app.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_LEVEL, 41)
                .putExtra(BatteryManager.EXTRA_SCALE, 50)
                .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING),
        )
        assertEquals("باتری هشتاد و دو درصد دارد و در حال شارژ است.", ask(Question.BATTERY))
    }

    @Test fun homeCommandsAreLeftToOthers() = runTest {
        val handler = PhoneCommandHandler(app, testRank)
        listOf(Command.AirConditioner(), Command.Device("لامپ", true), Command.Unknown("؟")).forEach {
            assertFalse(handler.canHandle(it))
            assertTrue(handler.prepare(it) is Preparation.Failed)
        }
        assertTrue(handler.canHandle(Command.TakePhoto))
    }
}
