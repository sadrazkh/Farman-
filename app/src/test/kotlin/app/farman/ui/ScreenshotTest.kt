package app.farman.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.farman.R
import app.farman.core.HomeConfig
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import app.farman.core.SpeechEvent
import app.farman.data.Settings
import app.farman.fakes.FakeHomeController
import app.farman.fakes.FakeHomeStore
import app.farman.ui.info.AboutScreen
import app.farman.ui.info.HelpScreen
import app.farman.ui.info.WelcomeScreen
import app.farman.ui.settings.DeviceScreen
import app.farman.ui.settings.HomeScreen
import app.farman.ui.settings.HomeViewModel
import app.farman.ui.settings.SettingsScreen
import app.farman.ui.theme.FarmanTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Draws the main screens to build/screenshots, for looking at the design without a phone. Fails only on a crash. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun save(name: String) {
        rule.waitForIdle()
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        val view = rule.activity.window.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(image)) } // captureToImage() never gets its frame under Robolectric
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun main(name: String, dark: Boolean = false, act: Harness.() -> Unit = {}) {
        val app = Harness(dark)
        rule.setContent { app.Content() }
        rule.waitForIdle()
        rule.runOnUiThread { app.act() }
        save(name)
    }

    private fun page(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent { FarmanTheme(dark, content) }
        save(name)
    }

    @Test fun idle() = main("idle")
    @Test fun idleDark() = main("idle-dark", dark = true)
    @Test fun confirm() = main("confirm") { controller.submit(Harness.MESSAGE) }
    @Test fun choose() = main("choose-dark", dark = true) { controller.submit(Harness.CALL) }
    @Test fun result() = main("result") { controller.submit(Harness.LAMP) }

    @Test fun listening() = main("listening") {
        controller.startListening()
        speech.emit(SpeechEvent.Level(0.8f))
        speech.emit(SpeechEvent.Partial("به مریم پیامک بده که امشب"))
    }

    @Test @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun landscape() = main("landscape") { controller.submit(Harness.MESSAGE) }

    @Test @Config(qualifiers = "w320dp-h533dp-hdpi", fontScale = 1.6f)
    fun smallWithLargeText() = main("small-large-text")

    @Test @Config(qualifiers = "w320dp-h533dp-hdpi", fontScale = 1.6f)
    fun smallConfirm() = main("small-confirm") { controller.submit(Harness.MESSAGE) }

    @Test fun welcome() = page("welcome") { WelcomeScreen(false, {}, {}, {}) }
    @Test fun settings() = page("settings") { SettingsScreen(Settings(), false, {}, {}, {}, {}, {}) }
    @Test fun help() = page("help-dark", dark = true) { HelpScreen({}, {}) }
    @Test fun about() = page("about") { AboutScreen({}, {}) }

    @Test fun icons() {
        val image = Bitmap.createBitmap(900, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image).apply { drawColor(0xFF8899A0.toInt()) }
        for ((i, id) in listOf(R.mipmap.ic_launcher, R.drawable.widget_rosette, R.drawable.ic_tile).withIndex()) {
            rule.activity.getDrawable(id)!!.apply { setBounds(i * 300 + 20, 20, i * 300 + 280, 280) }.draw(canvas)
        }
        File("build/screenshots/icons.png").apply { parentFile!!.mkdirs() }
            .outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun home() {
        val store = FakeHomeStore(
            HomeConfig(
                HomeMethod.INFRARED, "midea", haUrl = "http://192.168.1.10:8123", haToken = "x",
                devices = listOf(HomeDevice("1", "چراغ هال", listOf("لوستر"), "هال", entityId = "light.hall")),
            ),
        )
        val viewModel = HomeViewModel(store, FakeHomeController())
        page("home") { HomeScreen(viewModel, {}, {}) }
    }

    @Test @Config(qualifiers = "w400dp-h2400dp-xhdpi")
    fun homeWhole() {
        val viewModel = HomeViewModel(FakeHomeStore(), FakeHomeController())
        page("home-whole") { HomeScreen(viewModel, {}, {}) }
    }

    @Test fun device() {
        val viewModel = HomeViewModel(FakeHomeStore(), FakeHomeController())
        page("device") { DeviceScreen(viewModel, {}) }
    }
}
