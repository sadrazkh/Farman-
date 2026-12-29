package app.farman.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.farman.AssistantViewModel
import app.farman.assistant.Phase
import app.farman.assistant.Speaker
import app.farman.ui.info.AboutScreen
import app.farman.ui.info.HelpScreen
import app.farman.ui.info.LicenseScreen
import app.farman.ui.info.WelcomeScreen
import app.farman.ui.main.MainActions
import app.farman.ui.main.MainScreen
import app.farman.ui.settings.DeviceScreen
import app.farman.ui.settings.HomeScreen
import app.farman.ui.settings.HomeViewModel
import app.farman.ui.settings.SettingsScreen
import kotlinx.coroutines.delay

private enum class Screen(val parent: Screen?) {
    MAIN(null), MICROPHONE(MAIN), HELP(MAIN), SETTINGS(MAIN), HOME(SETTINGS), DEVICE(HOME), ABOUT(SETTINGS), LICENSE(ABOUT)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

/** Navigation and everything that needs Android: permission dialogs and system screens. */
@Composable
fun FarmanRoot(viewModel: AssistantViewModel, home: HomeViewModel, speaker: Speaker) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val assistant = viewModel.assistant
    val state by assistant.state.collectAsStateWithLifecycle()
    val level = assistant.level.collectAsStateWithLifecycle()
    val history by assistant.history.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val voiceAvailable by speaker.available.collectAsStateWithLifecycle()

    var screen by rememberSaveable { mutableStateOf(Screen.MAIN) }
    var license by rememberSaveable { mutableStateOf("") }
    var microphoneBlocked by rememberSaveable { mutableStateOf(false) }
    var helpFromSettings by rememberSaveable { mutableStateOf(false) }
    /** The question the Android dialog was opened for; [MICROPHONE_REQUEST] for the microphone. */
    var asking by rememberSaveable { mutableLongStateOf(0L) }

    fun showSystemSettings() {
        try {
            context.startActivity(
                Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        } catch (_: ActivityNotFoundException) {
            // A device without this screen has no way to change permissions; the app keeps working by typing.
        }
    }

    fun microphoneGranted() {
        microphoneBlocked = false
        // On the very first screen permission is only being prepared; later it was asked for in order to speak.
        val wantsToSpeak = settings?.welcomed == true
        viewModel.update { it.copy(welcomed = true) }
        screen = Screen.MAIN
        if (wantsToSpeak) assistant.startListening()
    }

    val dialog = rememberLauncherForActivityResult(RequestMultiplePermissions()) { answers ->
        // An empty answer means the dialog was interrupted, not refused.
        if (answers.isEmpty()) return@rememberLauncherForActivityResult
        val refused = answers.filterValues { !it }.keys
        val blocked = refused.any { activity?.shouldShowRequestPermissionRationale(it) == false }
        when (asking) {
            MICROPHONE_REQUEST -> if (refused.isEmpty()) microphoneGranted() else microphoneBlocked = blocked
            MICROPHONE_FOR_ANSWER -> if (refused.isEmpty()) {
                (assistant.state.value.phase as? Phase.Question)?.let { assistant.answerByVoice(it.id) }
            }
            else -> assistant.permissionResult(asking, refused.isEmpty(), blocked)
        }
    }

    fun askMicrophone() {
        asking = MICROPHONE_REQUEST
        dialog.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
    }

    fun listen(byUser: Boolean = true) {
        if (context.granted(Manifest.permission.RECORD_AUDIO)) {
            screen = Screen.MAIN
            assistant.startListening(byUser)
        } else if (assistant.state.value.phase == Phase.Idle) {
            screen = Screen.MICROPHONE
        }
    }

    val currentListen by rememberUpdatedState<(Boolean) -> Unit> { listen(it) }
    LaunchedEffect(viewModel) { viewModel.listenRequests.collect { currentListen(it) } }

    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (context.granted(Manifest.permission.RECORD_AUDIO)) viewModel.warmUp()
    }

    // Back from system settings, perhaps with the permission.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val question = assistant.state.value.phase as? Phase.Permission
        if (question?.blocked == true && question.permissions.all(context::granted)) {
            assistant.permissionResult(question.id, granted = true)
        }
        if (microphoneBlocked && context.granted(Manifest.permission.RECORD_AUDIO)) {
            microphoneBlocked = false
            viewModel.update { it.copy(welcomed = true) }
            screen = Screen.MAIN
        }
    }

    // Thinking about an answer takes longer than the usual screen timeout.
    val view = LocalView.current
    val busy = state.phase != Phase.Idle
    val question = (state.phase as? Phase.Question)?.id
    LaunchedEffect(view, busy, question) {
        view.keepScreenOn = busy
        if (question != null) {
            delay(ANSWER_SCREEN_ON_MS)
            view.keepScreenOn = false
        }
    }

    val actions = remember(assistant, dialog) {
        object : MainActions {
            override fun startListening() = currentListen(true)
            override fun finishListening() = assistant.finishListening()
            override fun answerByVoice(id: Long) {
                if (context.granted(Manifest.permission.RECORD_AUDIO)) return assistant.answerByVoice(id)
                asking = MICROPHONE_FOR_ANSWER
                dialog.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            }
            override fun cancel() = assistant.cancel()
            override fun dismiss() = assistant.dismiss()
            override fun submit(text: String) = assistant.submit(text)
            override fun confirm(id: Long) { assistant.confirm(id) }
            override fun reject(id: Long) { assistant.reject(id) }
            override fun choose(id: Long, index: Int) { assistant.choose(id, index) }
            override fun askPermission(question: Phase.Permission) {
                asking = question.id
                dialog.launch(question.permissions.toTypedArray())
            }
            override fun openSystemSettings() = showSystemSettings()
            override fun openSettings() { screen = Screen.SETTINGS }
            override fun openHelp() {
                helpFromSettings = false
                screen = Screen.HELP
            }
        }
    }

    val back = {
        screen = if (screen == Screen.HELP && helpFromSettings) Screen.SETTINGS else screen.parent ?: Screen.MAIN
    }
    BackHandler(screen != Screen.MAIN, back)
    BackHandler(screen == Screen.MAIN && busy) { assistant.cancel() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val current = settings ?: return@Box // A few milliseconds, until settings are read.
        if (screen == Screen.MICROPHONE || (screen == Screen.MAIN && !current.welcomed)) {
            WelcomeScreen(
                blocked = microphoneBlocked,
                onAllow = ::askMicrophone,
                onSystemSettings = ::showSystemSettings,
                onType = {
                    viewModel.update { it.copy(welcomed = true) }
                    screen = Screen.MAIN
                },
            )
            return@Box
        }
        when (screen) {
            Screen.MAIN, Screen.MICROPHONE -> MainScreen(
                state, { level.value }, history, viewModel.draft, { viewModel.draft = it }, actions,
            )
            Screen.HELP -> HelpScreen(back) { example ->
                viewModel.draft = example
                screen = Screen.MAIN
            }
            Screen.SETTINGS -> SettingsScreen(
                current, voiceAvailable, viewModel::update,
                onHome = { screen = Screen.HOME },
                onHelp = {
                    helpFromSettings = true
                    screen = Screen.HELP
                },
                onAbout = { screen = Screen.ABOUT },
                onBack = back,
            )
            Screen.HOME -> HomeScreen(home, onDevice = { screen = Screen.DEVICE }, onBack = back)
            Screen.DEVICE -> DeviceScreen(home, back)
            Screen.ABOUT -> AboutScreen(back) {
                license = it
                screen = Screen.LICENSE
            }
            Screen.LICENSE -> LicenseScreen(license, back)
        }
    }
}

/** After this an unanswered question no longer keeps the phone awake and unlocked. */
private const val ANSWER_SCREEN_ON_MS = 120_000L
private const val MICROPHONE_REQUEST = -1L
private const val MICROPHONE_FOR_ANSWER = -2L
