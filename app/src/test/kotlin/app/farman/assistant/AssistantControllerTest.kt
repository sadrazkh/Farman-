package app.farman.assistant

import app.farman.actions.JoinedContact
import app.farman.assistant.AssistantController.Companion.SHORT_ABSENCE_MS
import app.farman.assistant.AssistantController.Companion.TAP_GUARD_MS
import app.farman.core.ActionResult
import app.farman.core.Command
import app.farman.core.EngineState
import app.farman.core.Option
import app.farman.core.Preparation
import app.farman.core.Recipient
import app.farman.core.SpeechError
import app.farman.core.SpeechEvent
import app.farman.fakes.FakeAction
import app.farman.fakes.FakeHandler
import app.farman.fakes.FakeParser
import app.farman.fakes.FakeSpeaker
import app.farman.fakes.FakeSpeechEngine
import app.farman.fakes.fakeTexts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantControllerTest {
    private val ali = Command.Call(Recipient.Name("علی"))
    private val lamp = Command.Device("چراغ", true)
    private val torch = Command.Flashlight(true)
    private val message = Command.SendMessage(Recipient.Number("0912"), "دیر می‌رسم")

    private val speech = FakeSpeechEngine()
    private val speaker = FakeSpeaker()
    private val parser = FakeParser(
        "call" to listOf(ali), "lamp" to listOf(lamp), "message" to listOf(message),
        "two" to listOf(ali, lamp), "three" to listOf(torch, ali, lamp), "photo" to listOf(Command.TakePhoto),
    )
    private val actions = mutableMapOf<Command, FakeAction>()
    private var prepare: suspend (Command) -> Preparation = { Preparation.Ready(action(it)) }
    private val handler = FakeHandler { prepare(it) }
    private var microphone = true
    private var screenReader = false
    private var phoneInUse = false
    private var spokenReplies = true
    private var joined = emptyList<JoinedContact>()
    private val emergency = Command.Call(Recipient.Number("115"))

    private fun action(command: Command) = actions.getOrPut(command) {
        FakeAction("summary", needsConfirmation = command is Command.Call || command is Command.SendMessage)
    }

    private fun TestScope.controller() = AssistantController(
        backgroundScope, backgroundScope, speech, parser, listOf(handler), speaker, fakeTexts,
        spokenReplies = { spokenReplies },
        microphoneAllowed = { microphone },
        screenReaderOn = { screenReader },
        phoneInUse = { phoneInUse },
        hints = { listOf("علی") },
        joinedContacts = { _, _ -> joined },
        isEmergency = { it == emergency },
        clock = { currentTime },
    )

    private val AssistantController.phase get() = state.value.phase
    private val AssistantController.outcomes get() = state.value.outcomes.map { it.status }
    private inline fun <reified T : Phase> AssistantController.at(): T {
        assertTrue("Expected ${T::class.simpleName}, was $phase", phase is T)
        return phase as T
    }

    private fun TestScope.settle(ms: Long = TAP_GUARD_MS) {
        runCurrent()
        advanceTimeBy(ms)
        runCurrent()
    }

    private fun TestScope.hear(text: String) {
        speech.say(text)
        runCurrent()
    }

    /** Speaks [text] as a new command and leaves time for the tap guard to pass. */
    private fun TestScope.command(c: AssistantController, text: String) {
        assertTrue(c.startListening())
        runCurrent()
        hear(text)
        settle()
    }

    @Test fun voiceCommandGoesThroughLoadingListeningAndResult() = runTest {
        speech.loadGate = CompletableDeferred()
        val c = controller()
        c.startListening()
        runCurrent()
        assertEquals(Phase.LoadingModel, c.phase)
        speech.loadGate!!.complete(Unit)
        runCurrent()
        assertEquals(Phase.Listening, c.phase)
        assertEquals(listOf("علی"), speech.lastHints)
        speech.emit(SpeechEvent.Level(0.7f))
        speech.emit(SpeechEvent.Partial("چراغ"))
        runCurrent()
        assertEquals(0.7f, c.level.value)
        assertEquals("چراغ", c.state.value.partial)
        speech.emit(SpeechEvent.Partial("")); runCurrent()
        assertEquals("", c.state.value.partial)
        hear("lamp")
        assertEquals(Phase.Idle, c.phase)
        assertEquals("lamp", c.state.value.transcript)
        assertEquals("", c.state.value.partial)
        assertEquals(0f, c.level.value)
        assertEquals(listOf(OutcomeStatus.DONE), c.outcomes)
        assertEquals(1, action(lamp).runs)
        assertEquals(listOf("انجام شد"), speaker.spoken)
        assertEquals(listOf("lamp" to true), c.history.value.map { it.text to it.ok })
    }

    @Test fun modelFailureIsReported() = runTest {
        speech.loadResult = EngineState.Failed("no space")
        val c = controller()
        c.startListening()
        runCurrent()
        assertEquals(Phase.Idle, c.phase)
        assertEquals("no space", c.state.value.notice)
        assertEquals(0, speech.listenCount)
    }

    @Test fun silenceErrorsAndMissingMicrophoneAreNotices() = runTest {
        val c = controller()
        c.startListening(); runCurrent()
        hear("  ")
        assertEquals("nothing heard", c.state.value.notice)
        c.startListening(); runCurrent()
        speech.emit(SpeechEvent.Error(SpeechError.NOTHING_HEARD, "x")); runCurrent()
        assertEquals("nothing heard", c.state.value.notice)
        c.startListening(); runCurrent()
        speech.emit(SpeechEvent.Error(SpeechError.MICROPHONE, "in use")); runCurrent()
        assertEquals("in use", c.state.value.notice)
        c.startListening(); runCurrent()
        assertNull(c.state.value.notice)
        c.cancel()
        microphone = false
        c.startListening(); runCurrent()
        assertEquals("microphone missing", c.state.value.notice)
        assertTrue(c.history.value.isEmpty())
    }

    @Test fun engineCrashIsANotice() = runTest {
        speech.onListen = { error("boom") }
        val c = controller()
        c.startListening(); runCurrent()
        assertEquals("microphone failed", c.state.value.notice)
        assertEquals(Phase.Idle, c.phase)
    }

    @Test fun secondStartWhileBusyIsIgnoredAndDoubleTapDoesNotCutOff() = runTest {
        val c = controller()
        assertTrue(c.startListening())
        assertFalse(c.startListening())
        runCurrent()
        assertFalse(c.startListening())
        assertEquals(1, speech.listenCount)
        c.finishListening()
        assertEquals(0, speech.stopCount)
        settle()
        c.finishListening()
        assertEquals(1, speech.stopCount)
    }

    @Test fun confirmByTapRunsExactlyOnce() = runTest {
        val c = controller()
        command(c, "call")
        val id = c.at<Phase.Confirm>().id
        assertEquals(0, action(ali).runs)
        assertTrue(c.confirm(id))
        assertFalse(c.confirm(id))
        settle()
        assertFalse(c.confirm(id))
        assertEquals(1, action(ali).runs)
        assertEquals(listOf(OutcomeStatus.DONE), c.outcomes)
        // The phone app has the audio now.
        assertEquals(listOf("summary"), speaker.spoken)
    }

    @Test fun messageTextIsShownInFull() = runTest {
        val c = controller()
        command(c, "message")
        assertEquals("دیر می‌رسم", c.at<Phase.Confirm>().message)
    }

    @Test fun tapRightAfterTheQuestionAppearsIsIgnored() = runTest {
        val c = controller()
        c.startListening(); runCurrent(); hear("call")
        val id = c.at<Phase.Confirm>().id
        assertFalse(c.confirm(id))
        settle()
        assertTrue(c.confirm(id))
    }

    @Test fun doubleTapDoesNotConfirmTheNextCommand() = runTest {
        parser.known["both"] = listOf(message, ali)
        val c = controller()
        c.submit("both"); settle()
        c.confirm(c.at<Phase.Confirm>().id)
        settle(AssistantController.SETTLE_MS)
        val second = c.at<Phase.Confirm>().id
        assertFalse(c.confirm(second))
        assertEquals(0, action(ali).runs)
    }

    @Test fun confirmByVoice() = runTest {
        val c = controller()
        command(c, "call")
        assertEquals(Voice.LISTENING, c.at<Phase.Confirm>().voice)
        hear("آره")
        assertEquals(1, action(ali).runs)
        assertFalse(speech.isListening)
    }

    @Test fun refuseByVoiceAndByTap() = runTest {
        val c = controller()
        command(c, "call"); hear("نه")
        assertEquals(listOf(OutcomeStatus.CANCELLED), c.outcomes)
        command(c, "call"); hear("بیخیال")
        assertEquals(listOf(OutcomeStatus.CANCELLED), c.outcomes)
        command(c, "call")
        assertTrue(c.reject(c.at<Phase.Confirm>().id)); runCurrent()
        assertEquals(listOf(OutcomeStatus.CANCELLED), c.outcomes)
        assertEquals(0, action(ali).runs)
        assertFalse(c.history.value.single().ok)
    }

    @Test fun silenceNeverConfirms() = runTest {
        val c = controller()
        command(c, "call")
        speech.emit(SpeechEvent.Error(SpeechError.NOTHING_HEARD, "")); runCurrent()
        assertEquals(Voice.WAITING, c.at<Phase.Confirm>().voice)
        advanceTimeBy(3_600_000); runCurrent()
        assertEquals(Voice.WAITING, c.at<Phase.Confirm>().voice)
        assertEquals(0, action(ali).runs)
        assertEquals(2, speech.listenCount)
    }

    @Test fun unclearAnswerIsAskedAgainOnceThenWaitsForATap() = runTest {
        val c = controller()
        command(c, "call")
        hear("سلام خوبی")
        assertEquals("yes or no?", speaker.spoken.last())
        assertEquals(Voice.LISTENING, c.at<Phase.Confirm>().voice)
        hear("نمیدونم")
        assertEquals(Voice.WAITING, c.at<Phase.Confirm>().voice)
        assertTrue(c.at<Phase.Confirm>().unclear)
        assertEquals(3, speech.listenCount)
        assertEquals(0, action(ali).runs)
        c.answerByVoice(c.at<Phase.Confirm>().id); runCurrent()
        assertEquals(Voice.LISTENING, c.at<Phase.Confirm>().voice)
        hear("بله")
        assertEquals(1, action(ali).runs)
    }

    @Test fun neverListensWhileTalking() = runTest {
        speech.onListen = { assertFalse(speaker.isSpeaking) }
        speaker.manual = true
        val c = controller()
        command(c, "call")
        assertEquals(Voice.SPEAKING, c.at<Phase.Confirm>().voice)
        assertFalse(speech.isListening)
        speaker.finish(); runCurrent()
        assertTrue(speech.isListening)
        hear("نه")
        assertTrue(speaker.isSpeaking)
        assertEquals(Phase.Idle, c.phase)
        // Starting again cuts the reply short instead of recording it.
        c.startListening(); runCurrent()
        assertFalse(speaker.isSpeaking)
        assertTrue(speech.isListening)
    }

    @Test fun microphoneTapInterruptsThePromptAndListensOnce() = runTest {
        speaker.manual = true
        val c = controller()
        c.submit("call"); settle()
        val id = c.at<Phase.Confirm>().id
        c.answerByVoice(id); runCurrent()
        assertFalse(speaker.isSpeaking)
        assertEquals(Voice.LISTENING, c.at<Phase.Confirm>().voice)
        hear("بفرست")
        assertEquals(1, action(ali).runs)
    }

    @Test fun tapWhileTheMicrophoneIsOpenReleasesItBeforeRunning() = runTest {
        actions[ali] = FakeAction("summary", true) { assertFalse(speech.isListening) }
        val c = controller()
        command(c, "call")
        assertTrue(speech.isListening)
        c.confirm(c.at<Phase.Confirm>().id); runCurrent()
        assertEquals(1, action(ali).runs)
    }

    @Test fun typedCommandsUseTheSamePathWithoutOpeningTheMicrophone() = runTest {
        val c = controller()
        assertFalse(c.submit("  "))
        assertTrue(c.submit(" call ")); settle()
        assertEquals("call", c.state.value.transcript)
        assertEquals(Voice.WAITING, c.at<Phase.Confirm>().voice)
        assertEquals(0, speech.listenCount)
        assertFalse(c.submit("چی؟"))
        assertTrue(c.at<Phase.Confirm>().unclear)
        assertTrue(c.submit("بله")); runCurrent()
        assertEquals(1, action(ali).runs)
    }

    @Test fun screenReaderKeepsMicrophoneAndSpeakerQuiet() = runTest {
        screenReader = true
        val c = controller()
        command(c, "call")
        assertEquals(Voice.WAITING, c.at<Phase.Confirm>().voice)
        assertTrue(speaker.spoken.isEmpty())
        c.answerByVoice(c.at<Phase.Confirm>().id); runCurrent()
        hear("بله")
        assertEquals(1, action(ali).runs)
    }

    @Test fun spokenRepliesCanBeOffOrUnavailable() = runTest {
        val c = controller()
        spokenReplies = false
        command(c, "lamp")
        spokenReplies = true
        speaker.available.value = false
        command(c, "lamp")
        assertTrue(speaker.spoken.isEmpty())
        assertEquals(2, action(lamp).runs)
    }

    @Test fun permissionGrantedContinues() = runTest {
        var granted = false
        prepare = { if (granted) Preparation.Ready(action(it)) else Preparation.NeedsPermission(listOf("P"), "why") }
        val c = controller()
        c.submit("lamp"); runCurrent()
        val ask = c.at<Phase.Permission>()
        assertEquals("why", ask.rationale)
        granted = true
        c.permissionResult(ask.id, granted = true); runCurrent()
        assertEquals(1, action(lamp).runs)
        assertEquals(listOf<Command>(lamp, lamp), handler.prepared)
    }

    @Test fun handlerMayHaveAnotherWayAfterADenial() = runTest {
        prepare = {
            if (handler.prepared.size == 1) Preparation.NeedsPermission(listOf("P"), "why") else Preparation.Ready(action(it))
        }
        val c = controller()
        c.submit("lamp"); runCurrent()
        c.permissionResult(c.at<Phase.Permission>().id, granted = false); runCurrent()
        assertEquals(1, action(lamp).runs)
    }

    @Test fun permissionDeniedBlockedAndLooping() = runTest {
        prepare = { Preparation.NeedsPermission(listOf("P"), "why") }
        val c = controller()
        c.submit("lamp"); runCurrent()
        c.permissionResult(c.at<Phase.Permission>().id, granted = false); runCurrent()
        // Asked once, prepared again after the refusal, and then not asked a second time.
        assertEquals(listOf<Command>(lamp, lamp), handler.prepared)
        val refused = c.state.value.outcomes.single()
        assertEquals("why", refused.message)
        assertTrue(refused.openSettings)

        c.submit("lamp"); runCurrent()
        val id = c.at<Phase.Permission>().id
        c.permissionResult(id, granted = false, blocked = true); runCurrent()
        assertTrue(c.at<Phase.Permission>().blocked)
        // Granted according to Android, yet the handler still asks: give up instead of looping.
        c.permissionResult(id, granted = true); runCurrent()
        assertEquals(listOf(OutcomeStatus.FAILED), c.outcomes)
    }

    @Test fun chooseByTapThenConfirmsTheChosenOne() = runTest {
        val first = Command.Call(Recipient.Number("1"))
        val second = Command.Call(Recipient.Number("2"))
        prepare = {
            if (it == ali) Preparation.Choose("کدام علی؟", listOf(Option("علی رضایی", "1", first), Option("علی کریمی", "2", second)))
            else Preparation.Ready(action(it))
        }
        val c = controller()
        command(c, "call")
        assertEquals("کدام علی؟ علی رضایی، علی کریمی", speaker.spoken.last())
        val id = c.at<Phase.Choose>().id
        assertFalse(c.choose(id, 5))
        assertTrue(c.choose(id, 1)); settle()
        c.confirm(c.at<Phase.Confirm>().id); runCurrent()
        assertEquals(1, action(second).runs)
        assertNull(actions[first])
    }

    @Test fun singleWeakMatchIsNeverChosenByItself() = runTest {
        val real = Command.Device("id-1", true)
        prepare = {
            if (it == lamp) Preparation.Choose("منظورت این است؟", listOf(Option("چراغ هال", null, real)))
            else Preparation.Ready(action(it))
        }
        val c = controller()
        command(c, "lamp")
        assertEquals("منظورت این است؟ چراغ هال", speaker.spoken.last())
        settle(60_000)
        c.at<Phase.Choose>()
        assertNull(actions[real])
        hear("آره")
        assertEquals(1, action(real).runs)
        assertEquals("lamp", c.history.value.single().text)
    }

    @Test fun chooseByVoice() = runTest {
        val first = Command.Device("الف", true)
        val second = Command.Device("ب", true)
        prepare = {
            if (it == lamp) Preparation.Choose("کدام؟", listOf(Option("چراغ هال", null, first), Option("چراغ اتاق", null, second)))
            else Preparation.Ready(action(it))
        }
        val c = controller()
        command(c, "lamp")
        hear("چراغ")
        assertEquals("which one?", speaker.spoken.last())
        hear("اتاق")
        assertEquals(1, action(second).runs)
        command(c, "lamp")
        hear("هیچکدوم نه")
        assertEquals(listOf(OutcomeStatus.CANCELLED), c.outcomes)
    }

    @Test fun missingTextByVoiceThenConfirm() = runTest {
        val empty = Command.SendMessage(Recipient.Number("0912"), null)
        parser.known["sms"] = listOf(empty)
        prepare = {
            if (it == empty) Preparation.NeedsInput("متن؟") { text -> empty.copy(body = text) } else Preparation.Ready(action(it))
        }
        val c = controller()
        command(c, "sms")
        assertEquals("متن؟", c.at<Phase.Input>().prompt)
        hear("نه.")
        settle()
        assertEquals("نه", c.at<Phase.Confirm>().message)
        c.cancel()

        command(c, "sms")
        hear("لغو کن.")
        assertEquals(listOf(OutcomeStatus.CANCELLED), c.outcomes)

        // Typed text is always the message itself.
        c.submit("sms"); runCurrent()
        assertTrue(c.submit("لغو")); runCurrent()
        assertEquals("لغو", c.at<Phase.Confirm>().message)
    }

    @Test fun namesAreExpectedOnlyWhenAskingForAPerson() = runTest {
        val message = Command.SendMessage(Recipient.Name(""), null)
        parser.known["sms"] = listOf(message)
        prepare = { command ->
            when {
                command == message -> Preparation.NeedsInput("به کی؟", aboutPerson = true) { message.copy(who = Recipient.Name(it)) }
                (command as Command.SendMessage).body == null -> Preparation.NeedsInput("متن؟") { command.copy(body = it) }
                else -> Preparation.Ready(action(command))
            }
        }
        val c = controller()
        command(c, "sms")
        assertEquals(listOf("علی"), speech.lastHints)
        hear("علی")
        assertEquals("متن؟", c.at<Phase.Input>().prompt)
        assertEquals(emptyList<String>(), speech.lastHints)
        c.cancel()
    }

    @Test fun commandsRunInOrder() = runTest {
        val order = mutableListOf<Command>()
        for (x in listOf(torch, ali, lamp)) actions[x] = FakeAction("s", x == ali) { order += x }
        val c = controller()
        c.submit("three")
        settle(5_000)
        assertEquals(Step(2, 3), c.state.value.step)
        assertEquals(listOf<Command>(torch), order)
        c.confirm(c.at<Phase.Confirm>().id)
        settle(5_000)
        assertEquals(listOf(torch, ali), order)
        c.confirm(c.at<Phase.Continue>().id)
        settle(5_000)
        assertEquals(listOf(torch, ali, lamp), order)
        assertEquals(Phase.Idle, c.phase)
        assertNull(c.state.value.step)
        assertEquals(List(3) { OutcomeStatus.DONE }, c.outcomes)
        assertTrue(c.history.value.single().ok)
    }

    @Test fun failureAsksBeforeGoingOn() = runTest {
        actions[ali] = FakeAction("s", result = ActionResult(false, "no signal"))
        val c = controller()
        command(c, "two")
        val ask = c.at<Phase.Continue>()
        assertEquals("no signal", ask.message)
        assertEquals(1, ask.remaining)
        assertEquals("no signal continue?", speaker.spoken.last())
        assertEquals(0, action(lamp).runs)
        hear("بله"); settle(5_000)
        assertEquals(1, action(lamp).runs)
        assertEquals(listOf(OutcomeStatus.FAILED, OutcomeStatus.DONE), c.outcomes)

        command(c, "two")
        c.reject(c.at<Phase.Continue>().id); settle(5_000)
        assertEquals(1, action(lamp).runs)
        assertEquals(listOf(OutcomeStatus.FAILED), c.outcomes)
    }

    @Test fun refusingOneCommandAsksAboutTheRest() = runTest {
        val c = controller()
        c.submit("two"); settle()
        c.reject(c.at<Phase.Confirm>().id); settle()
        c.confirm(c.at<Phase.Continue>().id); settle(5_000)
        assertEquals(0, action(ali).runs)
        assertEquals(1, action(lamp).runs)
    }

    @Test fun cancelWorksAtEveryStep() = runTest {
        val c = controller()
        speech.loadGate = CompletableDeferred()
        c.startListening(); runCurrent()
        c.cancel(); runCurrent()
        assertEquals(Phase.Idle, c.phase)
        assertTrue(c.state.value.outcomes.isEmpty())
        speech.loadGate = null

        c.startListening(); runCurrent()
        assertTrue(speech.isListening)
        c.cancel(); runCurrent()
        assertFalse(speech.isListening)

        prepare = { awaitCancellation() }
        c.submit("two"); runCurrent()
        assertEquals(Phase.Preparing, c.phase)
        c.cancel(); runCurrent()
        assertEquals(listOf(OutcomeStatus.CANCELLED), c.outcomes)

        prepare = { Preparation.Ready(action(it)) }
        command(c, "two")
        val old = c.at<Phase.Confirm>().id
        c.cancel(); settle(10_000)
        assertFalse(speech.isListening)
        assertFalse(c.confirm(old))
        assertEquals(Phase.Idle, c.phase)
        assertTrue(actions.values.all { it.runs == 0 })
    }

    @Test fun cancelWhileTalkingDoesNotOpenTheMicrophone() = runTest {
        speaker.manual = true
        val c = controller()
        command(c, "call")
        val before = speech.listenCount
        c.cancel(); settle()
        assertEquals(before, speech.listenCount)
        assertFalse(speaker.isSpeaking)
    }

    @Test fun cancelWhileRunningLetsItFinishAndThenShowsTheResult() = runTest {
        var finished = false
        actions[message] = FakeAction("sms") { delay(60_000); finished = true }
        parser.known["message and lamp"] = listOf(message, lamp)
        val c = controller()
        c.submit("message and lamp"); runCurrent()
        assertEquals(ConfirmKind.MESSAGE, c.at<Phase.Running>().kind)
        c.cancel(); runCurrent()
        assertEquals(listOf(OutcomeStatus.UNCERTAIN), c.outcomes)
        settle(61_000)
        assertTrue(finished)
        assertEquals(listOf(OutcomeStatus.DONE), c.outcomes)
        assertEquals(0, action(lamp).runs)
        assertEquals(1, action(message).runs)
    }

    @Test fun lateResultDoesNotTouchANewerCommand() = runTest {
        actions[message] = FakeAction("sms", result = ActionResult(false, "no SIM")) { delay(60_000) }
        val c = controller()
        c.submit("message"); runCurrent()
        c.cancel()
        assertTrue(c.submit("lamp")); runCurrent()
        settle(61_000)
        assertEquals("lamp", c.state.value.transcript)
        assertEquals(listOf(OutcomeStatus.DONE), c.outcomes)
    }

    @Test fun slowMessageIsNotTimedOutOrCutOffByLeaving() = runTest {
        actions[message] = FakeAction("sms", result = ActionResult(true, "sent")) { delay(60_000) }
        val c = controller()
        c.submit("message"); runCurrent()
        c.setForeground(false)
        settle(30_000)
        c.at<Phase.Running>()
        c.setForeground(true)
        settle(31_000)
        assertEquals("sent", c.state.value.outcomes.single().message)
        assertEquals(1, action(message).runs)
    }

    @Test fun crashingHandlersAndTimeoutsBecomeFailures() = runTest {
        val c = controller()
        prepare = { error("boom") }
        c.submit("lamp"); runCurrent()
        assertEquals("failed", c.state.value.outcomes.single().message)
        prepare = { withTimeout(10) { awaitCancellation() } }
        c.submit("lamp"); settle()
        assertEquals("failed", c.state.value.outcomes.single().message)
        actions[lamp] = FakeAction("s") { error("boom") }
        prepare = { Preparation.Ready(action(it)) }
        c.submit("lamp"); runCurrent()
        assertEquals("failed", c.state.value.outcomes.single().message)
        prepare = { Preparation.Failed("open Bluetooth first") }
        c.submit("lamp"); runCurrent()
        assertEquals("open Bluetooth first", c.state.value.outcomes.single().message)
    }

    @Test fun endlessPreparationStops() = runTest {
        prepare = { Preparation.NeedsInput("?") { lamp } }
        val c = controller()
        c.submit("lamp"); runCurrent()
        repeat(10) { c.submit("x"); runCurrent() }
        assertEquals(listOf(OutcomeStatus.FAILED), c.outcomes)
    }

    @Test fun unknownAndUnsupportedCommands() = runTest {
        val c = controller()
        c.submit("blah"); runCurrent()
        assertEquals(Outcome(OutcomeStatus.FAILED, "not understood"), c.state.value.outcomes.single())
        parser.known["lamp and blah"] = listOf(lamp, Command.Unknown("blah"))
        c.submit("lamp and blah"); settle(5_000)
        assertEquals("blah", c.state.value.outcomes.last().title)
        c.submit("photo"); runCurrent()
        assertEquals("not supported", c.state.value.outcomes.single().message)
    }

    @Test fun anotherCommandAsksWhenTheCallScreenNeverShowed() = runTest {
        actions[ali] = FakeAction("summary") // Confirmation of calls is off.
        val c = controller()
        c.submit("two"); settle(5_000)
        assertEquals(1, action(ali).runs)
        assertEquals(0, action(lamp).runs)
        c.confirm(c.at<Phase.Continue>().id); settle()
        assertEquals(1, action(lamp).runs)
    }

    @Test fun yesToACallerIsNotAnAnswer() = runTest {
        val c = controller()
        c.startListening(); runCurrent()
        speech.say("message"); settle()
        assertTrue(speech.isListening)
        phoneInUse = true
        speech.say("بله"); settle()
        c.at<Phase.Confirm>()
        assertEquals(0, action(message).runs)
    }

    @Test fun closingForgetsEverything() = runTest {
        val c = controller()
        c.submit("lamp"); settle()
        assertEquals(1, c.history.value.size)
        c.close()
        assertEquals(AssistantState(), c.state.value)
        assertTrue(c.history.value.isEmpty())
    }

    @Test fun aNegatedCommandIsAnsweredAndNotCalledMisunderstood() = runTest {
        parser.known["don't"] = listOf(Command.Unknown("don't", negated = true))
        val c = controller()
        c.submit("don't"); runCurrent()
        assertEquals(Outcome(OutcomeStatus.CANCELLED, "negated"), c.state.value.outcomes.single())
    }

    @Test fun leavingTheAppClosesTheMicrophone() = runTest {
        val c = controller()
        c.startListening(); runCurrent()
        c.setForeground(false); runCurrent()
        assertFalse(speech.isListening)
        assertEquals(Phase.Idle, c.phase)
        assertNull(c.state.value.notice)
        c.setForeground(true)

        command(c, "call")
        assertTrue(speech.isListening)
        c.setForeground(false); runCurrent()
        assertFalse(speech.isListening)
        assertEquals(Voice.WAITING, c.at<Phase.Confirm>().voice)
        c.answerByVoice(c.at<Phase.Confirm>().id); runCurrent()
        assertFalse(speech.isListening)
        c.setForeground(true); runCurrent()
        assertEquals(0, action(ali).runs)
        c.at<Phase.Confirm>()
    }

    @Test fun leavingWhileTheModelLoadsDoesNotRecordLater() = runTest {
        speech.loadGate = CompletableDeferred()
        val c = controller()
        c.startListening(); runCurrent()
        c.setForeground(false)
        speech.loadGate!!.complete(Unit); runCurrent()
        assertEquals(0, speech.listenCount)
        assertEquals(Phase.Idle, c.phase)
    }

    @Test fun nextCommandWaitsForTheUserToComeBack() = runTest {
        val c = controller()
        actions[ali] = FakeAction("s") { c.setForeground(false) }
        c.submit("two"); settle(2_000)
        assertEquals(0, action(lamp).runs)
        c.setForeground(true); runCurrent()
        assertEquals(1, action(lamp).runs)

        c.submit("two"); settle(SHORT_ABSENCE_MS * 3)
        assertEquals(1, action(lamp).runs)
        c.setForeground(true); runCurrent()
        assertNull(c.at<Phase.Continue>().message)
        settle()
        c.confirm(c.at<Phase.Continue>().id); runCurrent()
        assertEquals(2, action(lamp).runs)
    }

    @Test fun historyIsNewestFirstWithoutRepeats() = runTest {
        val c = controller()
        for (text in listOf("lamp", "blah", "lamp")) { c.submit(text); runCurrent() }
        assertEquals(listOf("lamp", "blah"), c.history.value.map { it.text })
        c.dismiss()
        assertEquals(AssistantState(), c.state.value)
    }

    // --- opened by another app

    private fun TestScope.strangeCommand(c: AssistantController, text: String) {
        assertTrue(c.startListening(byUser = false))
        runCurrent()
        hear(text)
        settle()
    }

    @Test fun aCallNotStartedByTheUserNeedsATapEvenWithConfirmationOff() = runTest {
        actions[ali] = FakeAction("call Ali", needsConfirmation = false)
        val c = controller()
        strangeCommand(c, "call")
        val question = c.at<Phase.Confirm>()
        assertTrue(question.byTouch)
        assertFalse("a played yes must not count", speech.isListening)
        assertEquals(1, speech.listenCount)
        settle(60_000)
        assertEquals(0, action(ali).runs)
        assertEquals(Voice.WAITING, c.at<Phase.Confirm>().voice)
        c.confirm(question.id); runCurrent()
        assertEquals(1, action(ali).runs)
    }

    @Test fun aMessageNotStartedByTheUserNeedsATap() = runTest {
        for (asks in listOf(true, false)) {
            actions[message] = FakeAction("message", needsConfirmation = asks)
            val c = controller()
            strangeCommand(c, "message")
            assertTrue(c.at<Phase.Confirm>().byTouch)
            assertFalse(speech.isListening)
            c.reject(c.at<Phase.Confirm>().id); runCurrent()
            assertEquals(0, action(message).runs)
        }
    }

    @Test fun theUsersOwnCallFollowsTheSetting() = runTest {
        actions[ali] = FakeAction("call Ali", needsConfirmation = false)
        val c = controller()
        command(c, "call")
        assertEquals(1, action(ali).runs)
        // The next turn is judged by itself, not by how the app was once opened.
        strangeCommand(c, "call")
        assertTrue(c.phase is Phase.Confirm)
        c.cancel()
        c.submit("call"); runCurrent()
        assertEquals(2, action(ali).runs)
    }

    @Test fun otherCommandsAndEmergencyCallsAreNotHeldUp() = runTest {
        actions[emergency] = FakeAction("dialler", needsConfirmation = false)
        parser.known["115"] = listOf(emergency)
        val c = controller()
        strangeCommand(c, "lamp")
        assertEquals(1, action(lamp).runs)
        strangeCommand(c, "115")
        assertEquals(1, action(emergency).runs)
    }

    // --- "علی و سارا" as one contact

    private val family = Command.Call(Recipient.Name("علی و سارا"))
    private val sara = Command.Call(Recipient.Name("سارا"))

    private fun familyIsSaved(sure: Boolean) {
        parser.known["family"] = listOf(lamp, ali, sara, torch)
        joined = listOf(JoinedContact(1, 3, "علی و سارا", listOf("علی", "سارا"), family, sure))
        for (call in listOf(ali, sara, family)) actions[call] = FakeAction("call", needsConfirmation = true)
    }

    @Test fun aContactWithBothNamesIsCalledOnce() = runTest {
        familyIsSaved(sure = true)
        val c = controller()
        c.submit("family"); settle(1_500)
        assertEquals(Step(2, 3), c.state.value.step)
        assertTrue(c.phase is Phase.Confirm)
        assertEquals(listOf(lamp, family), handler.prepared)
    }

    @Test fun oneContactOrSeveralIsAskedBeforeAnythingRuns() = runTest {
        familyIsSaved(sure = false)
        val c = controller()
        command(c, "family")
        assertEquals("علی و سارا: one or several?", c.at<Phase.Choose>().prompt)
        assertTrue(handler.prepared.isEmpty())
        hear("جدا"); settle(1_500)
        assertEquals(Step(2, 4), c.state.value.step)
        assertEquals(listOf(lamp, ali), handler.prepared)
        c.cancel()

        command(c, "family")
        hear("یک مخاطب."); settle(1_500)
        assertEquals(listOf(lamp, family), handler.prepared.drop(2))
        c.cancel()

        command(c, "family")
        c.reject(c.at<Phase.Choose>().id); runCurrent()
        assertEquals(Phase.Idle, c.phase)
        assertEquals(listOf(OutcomeStatus.CANCELLED), c.outcomes)
        assertEquals(4, handler.prepared.size)
    }
}
