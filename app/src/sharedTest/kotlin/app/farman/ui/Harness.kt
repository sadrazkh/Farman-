package app.farman.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.farman.assistant.AssistantController
import app.farman.assistant.Phase
import app.farman.core.Command
import app.farman.core.Option
import app.farman.core.Preparation
import app.farman.core.Recipient
import app.farman.fakes.FakeAction
import app.farman.fakes.FakeHandler
import app.farman.fakes.FakeParser
import app.farman.fakes.FakeSpeaker
import app.farman.fakes.FakeSpeechEngine
import app.farman.fakes.fakeTexts
import app.farman.ui.main.MainActions
import app.farman.ui.main.MainScreen
import app.farman.ui.theme.FarmanTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** The real main screen and the real controller on top of fakes. */
class Harness(private val dark: Boolean = false) {
    private val call = Command.Call(Recipient.Name("علی"))
    private val chosen = Command.Call(Recipient.Number("09121112233"))
    private val message = Command.SendMessage(Recipient.Name("مریم"), "ساعت 7 دیر می‌رسم، شام بخورید")
    private val lamp = Command.Device("چراغ", true)
    private var now = 0L

    val callAction = FakeAction("تماس با علی کریمی، 09121112233", needsConfirmation = true)
    val messageAction = FakeAction("پیامک به مریم احمدی، 09351234567: «${message.body}»", needsConfirmation = true)
    val lampAction = FakeAction("روشن کردن چراغ")
    val speech = FakeSpeechEngine()
    val speaker = FakeSpeaker()
    val permissionQuestions = mutableListOf<Phase.Permission>()
    var draft by mutableStateOf("")

    val controller = AssistantController(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        work = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        speech = speech,
        parser = FakeParser(
            CALL to listOf(call), MESSAGE to listOf(message), LAMP to listOf(lamp),
            CAMERA to listOf(Command.OpenApp("camera")),
        ),
        handlers = listOf(FakeHandler(::prepare)),
        speaker = speaker,
        texts = fakeTexts,
        clock = { now += 1_000; now }, // Every tap comes well after the question appeared.
    )

    private fun prepare(command: Command): Preparation = when (command) {
        call -> Preparation.Choose(
            "منظورتان کدام مخاطب است؟",
            listOf(
                Option("علی رضایی", "موبایل، 09120000001", Command.Call(Recipient.Number("09120000001"))),
                Option("علی کریمی", "موبایل، 09121112233", chosen),
            ),
        )
        chosen -> Preparation.Ready(callAction)
        message -> Preparation.Ready(messageAction)
        lamp -> Preparation.Ready(lampAction)
        else -> Preparation.NeedsPermission(listOf("android.permission.CAMERA"), "برای این کار دوربین لازم است.")
    }

    private val actions = object : MainActions {
        override fun startListening() { controller.startListening() }
        override fun finishListening() = controller.finishListening()
        override fun answerByVoice(id: Long) = controller.answerByVoice(id)
        override fun cancel() = controller.cancel()
        override fun dismiss() = controller.dismiss()
        override fun submit(text: String) = controller.submit(text)
        override fun confirm(id: Long) { controller.confirm(id) }
        override fun reject(id: Long) { controller.reject(id) }
        override fun choose(id: Long, index: Int) { controller.choose(id, index) }
        override fun askPermission(question: Phase.Permission) { permissionQuestions += question }
        override fun openSystemSettings() = Unit
        override fun openSettings() = Unit
        override fun openHelp() = Unit
    }

    @Composable
    fun Content() {
        val state = controller.state.collectAsState()
        val history = controller.history.collectAsState()
        val level = controller.level.collectAsState()
        FarmanTheme(dark) {
            MainScreen(state.value, { level.value }, history.value, draft, { draft = it }, actions)
        }
    }

    companion object {
        const val CALL = "با علی تماس بگیر"
        const val MESSAGE = "به مریم پیامک بده"
        const val LAMP = "چراغ رو روشن کن"
        const val CAMERA = "دوربین"
    }
}
