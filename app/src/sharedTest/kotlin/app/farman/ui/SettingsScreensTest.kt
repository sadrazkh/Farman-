package app.farman.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.farman.R
import app.farman.core.HomeConfig
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import app.farman.data.Settings
import app.farman.fakes.FakeHomeController
import app.farman.fakes.FakeHomeStore
import app.farman.ui.settings.DeviceScreen
import app.farman.ui.settings.HomeScreen
import app.farman.ui.settings.HomeViewModel
import app.farman.ui.settings.SettingsScreen
import app.farman.ui.theme.FarmanTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsScreensTest {
    @get:Rule val rule = createComposeRule()
    private var settings by mutableStateOf(Settings())
    private val controller = FakeHomeController()

    /** What the system's file picker answers. */
    private var pickedFile: Uri? = null

    private fun text(id: Int, vararg args: Any) =
        ApplicationProvider.getApplicationContext<Context>().getString(id, *args)

    private fun tap(label: String) {
        rule.onNodeWithText(label).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun tapInDialog(label: String) {
        rule.onNodeWithText(label).performClick()
        rule.waitForIdle()
    }

    private fun field(label: Int) = rule.onNode(hasSetTextAction() and hasText(text(label)))

    private fun showSettings(voice: Boolean) = rule.setContent {
        FarmanTheme { SettingsScreen(settings, voice, { settings = it(settings) }, {}, {}, {}, {}) }
    }

    /** The home page and the device page, with the navigation the app has. */
    private fun showHome(store: FakeHomeStore, home: FakeHomeController = controller) {
        lateinit var viewModel: HomeViewModel
        val picker = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(code: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    dispatchResult(code, pickedFile)
                }
            }
        }
        rule.runOnUiThread { viewModel = HomeViewModel(store, home) }
        var editing by mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                FarmanTheme {
                    if (editing) DeviceScreen(viewModel) { editing = false }
                    else HomeScreen(viewModel, { editing = true }, {})
                }
            }
        }
    }

    @Test fun switchesChangeTheSettings() {
        showSettings(voice = true)
        rule.onNodeWithText(text(R.string.confirm_calls)).assertIsOn()
        tap(text(R.string.confirm_calls))
        assertFalse(settings.confirmCalls)
        rule.onNodeWithText(text(R.string.confirm_calls)).assertIsOff()
        tap(text(R.string.listen_on_open))
        assertTrue(settings.listenOnOpen)
        tap(text(R.string.spoken_replies))
        assertFalse(settings.spokenReplies)
    }

    @Test fun missingPersianVoiceIsExplained() {
        showSettings(voice = false)
        rule.onNodeWithText(text(R.string.spoken_replies_missing)).assertIsDisplayed().assertIsNotEnabled()
        assertTrue(settings.spokenReplies)
    }

    @Test fun infraredBrandIsSavedOnlyAfterYes() {
        val store = FakeHomeStore(HomeConfig(acMethod = HomeMethod.INFRARED))
        showHome(store)
        rule.onNodeWithContentDescription(text(R.string.brand_test_named, "گری")).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.brand_question)).assertIsDisplayed()
        assertNull(store.config.value.acBrandId)
        tapInDialog(text(R.string.brand_next, "میدیا، بیشتر کولرهای ایرانی"))
        tapInDialog(text(R.string.brand_yes))
        assertEquals(listOf("gree", "midea"), controller.tested)
        assertEquals("midea", store.config.value.acBrandId)
        rule.onNodeWithText(text(R.string.brand_question)).assertDoesNotExist()
    }

    @Test fun phoneWithoutInfrared() {
        showHome(FakeHomeStore(), FakeHomeController(hasInfrared = false))
        rule.onNodeWithText(text(R.string.ac_method_infrared_missing)).performScrollTo().assertIsNotEnabled()
    }

    @Test fun evaporativeCoolerIsAnOrdinaryDeviceWithBothNames() {
        val store = FakeHomeStore(HomeConfig(acMethod = HomeMethod.WEBHOOK))
        showHome(store)
        tap(text(R.string.ac_cooler))
        assertEquals(HomeMethod.NONE, store.config.value.acMethod)
        field(R.string.device_name).assertTextContains("کولر آبی")
        field(R.string.device_entity).performScrollTo().performTextInput("switch.cooler")
        tap(text(R.string.save))
        val device = store.config.value.devices.single()
        assertEquals("کولر آبی", device.name)
        assertEquals(listOf("کولر"), device.aliases)
        assertTrue(device.id.length > 30)
    }

    @Test fun webhookAddressIsSavedFromTheKeyboard() {
        val store = FakeHomeStore(HomeConfig(acMethod = HomeMethod.WEBHOOK))
        showHome(store)
        val address = rule.onAllNodes(hasSetTextAction() and hasText(text(R.string.ha_url)))[0]
        address.performScrollTo().performTextInput("http://10.0.0.5/ac/{power}/{temp}")
        assertNull(store.config.value.acWebhookUrl)
        address.performImeAction()
        rule.waitForIdle()
        assertEquals("http://10.0.0.5/ac/{power}/{temp}", store.config.value.acWebhookUrl)
        rule.onNodeWithText(text(R.string.save)).assertIsNotEnabled()
    }

    @Test fun connectThenPickTheAirConditioner() {
        val store = FakeHomeStore(HomeConfig(acMethod = HomeMethod.HOME_ASSISTANT))
        showHome(store)
        rule.onNodeWithText(text(R.string.entity_pick)).performScrollTo().assertIsNotEnabled()
        field(R.string.ha_url).performScrollTo().performTextInput("http://10.0.0.5:8123")
        field(R.string.ha_token).performScrollTo().performTextInput("good")
        tap(text(R.string.ha_save_test))
        rule.onNodeWithText("وصل شد").performScrollTo().assertIsDisplayed()
        assertEquals("good", store.config.value.haToken)
        rule.onNodeWithText("good").assertDoesNotExist()
        tap(text(R.string.entity_pick))
        rule.onNodeWithText("چراغ اتاق").assertDoesNotExist()
        tapInDialog("کولر هال")
        assertEquals("climate.hall", store.config.value.acEntityId)
    }

    @Test fun addEditAndDeleteADevice() {
        val store = FakeHomeStore(HomeConfig(haUrl = "http://10.0.0.5:8123", haToken = "good"))
        showHome(store)
        tap(text(R.string.device_add))
        tap(text(R.string.save))
        rule.onNodeWithText(text(R.string.device_name_missing)).performScrollTo().assertIsDisplayed()
        field(R.string.device_name).performScrollTo().performTextInput("چراغ هال")
        field(R.string.device_aliases).performScrollTo().performTextInput("لامپ هال، لوستر,")
        tap(text(R.string.entity_pick))
        tapInDialog("چراغ اتاق")
        tap(text(R.string.save))
        val saved = store.config.value.devices.single()
        assertEquals(listOf("لامپ هال", "لوستر"), saved.aliases)
        assertEquals("light.room", saved.entityId)

        tap("چراغ هال")
        field(R.string.device_room).performScrollTo().performTextInput("هال")
        tap(text(R.string.save))
        assertEquals(saved.copy(room = "هال"), store.config.value.devices.single())

        tap("چراغ هال")
        tap(text(R.string.device_delete))
        tapInDialog(text(R.string.delete))
        assertEquals(emptyList<HomeDevice>(), store.config.value.devices)
    }

    private fun waitFor(id: Int) = rule.waitUntil(10_000) {
        rule.onAllNodes(hasText(text(id))).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun homeSetupGoesToAFileAndComesBack() {
        val file = File.createTempFile("home", ".json", ApplicationProvider.getApplicationContext<Context>().cacheDir)
        val device = HomeDevice("1", "چراغ هال", method = HomeMethod.WEBHOOK, onUrl = "http://10.0.0.6/on?key=1")
        val config = HomeConfig(HomeMethod.WEBHOOK, acWebhookUrl = "http://10.0.0.5/{power}", haUrl = "http://10.0.0.7:8123", haToken = "good", devices = listOf(device))
        val store = FakeHomeStore(config)
        showHome(store)

        tap(text(R.string.backup_save))
        rule.onNodeWithText(text(R.string.backup_warning)).assertIsDisplayed()
        tapInDialog(text(R.string.backup_choose_place)) // nothing chosen in the picker
        assertEquals(0, file.length())
        pickedFile = Uri.fromFile(file)
        tap(text(R.string.backup_save))
        tapInDialog(text(R.string.backup_choose_place))
        waitFor(R.string.backup_saved)
        assertFalse("good" in file.readText())
        assertTrue("key=1" in file.readText())

        rule.runOnUiThread { store.config.value = HomeConfig() }
        tap(text(R.string.backup_open))
        waitFor(R.string.backup_replace_yes)
        assertEquals(HomeConfig(), store.config.value)
        tapInDialog(text(R.string.backup_replace_yes))
        waitFor(R.string.backup_restored_token)
        assertEquals(config.copy(haToken = null), store.config.value)
        rule.onNodeWithText("http://10.0.0.7:8123").performScrollTo().assertIsDisplayed()

        file.writeText("{}")
        tap(text(R.string.backup_open))
        waitFor(R.string.backup_not_ours)
        file.delete()
        tap(text(R.string.backup_open))
        waitFor(R.string.backup_not_read)
        assertEquals(config.copy(haToken = null), store.config.value)
    }
}
