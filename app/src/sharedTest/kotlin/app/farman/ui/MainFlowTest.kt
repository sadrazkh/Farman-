package app.farman.ui

import android.content.Context
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.farman.R
import app.farman.assistant.Phase
import app.farman.core.SpeechEvent
import app.farman.ui.Harness.Companion.CALL
import app.farman.ui.Harness.Companion.CAMERA
import app.farman.ui.Harness.Companion.LAMP
import app.farman.ui.Harness.Companion.MESSAGE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var app: Harness

    private fun text(id: Int, vararg args: Any) =
        ApplicationProvider.getApplicationContext<Context>().getString(id, *args)

    @Before fun show() {
        rule.runOnUiThread {
            // The same window as MainActivity: the keyboard makes it shorter instead of pushing it off the screen.
            rule.activity.enableEdgeToEdge()
            @Suppress("DEPRECATION")
            rule.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            app = Harness()
        }
        rule.setContent { app.Content() }
    }

    private fun mic() = rule.onNodeWithContentDescription(text(R.string.mic_speak))

    private fun type(command: String) {
        rule.onNode(hasSetTextAction()).performTextInput(command)
        rule.onNodeWithContentDescription(text(R.string.send_text)).performClick()
        rule.waitForIdle()
    }

    private fun tap(id: Int) {
        rule.onNodeWithText(text(id)).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun say(words: String) {
        rule.runOnIdle { app.speech.say(words) }
        rule.waitForIdle()
    }

    @Test fun speakAndSeeTheResult() {
        rule.onNodeWithText(text(R.string.hero_title)).assertIsDisplayed()
        mic().performClick()
        rule.onNode(hasStateDescription(text(R.string.mic_state_listening))).assertIsDisplayed()
        rule.runOnIdle {
            app.speech.emit(SpeechEvent.Level(0.8f))
            app.speech.emit(SpeechEvent.Partial("چراغ رو"))
        }
        rule.onNodeWithText("چراغ رو").assertIsDisplayed()
        say(LAMP)
        rule.onNodeWithTag("result").assertIsDisplayed()
        rule.onNodeWithText("انجام شد").assertIsDisplayed()
        assertEquals(1, app.lampAction.runs)
        rule.onNodeWithContentDescription(text(R.string.clear_result)).performClick()
        rule.onNodeWithText(text(R.string.hero_title)).assertIsDisplayed()
        // Still in the recent list, from where it can be sent again.
        rule.onNodeWithText(LAMP).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(2, app.lampAction.runs)
    }

    @Test fun messageIsConfirmedWithItsFullText() {
        type(MESSAGE)
        rule.onNodeWithTag("confirm-summary").assertTextEquals("پیامک به مریم احمدی، \u2066۰۹۳۵۱۲۳۴۵۶۷\u2069")
        // Exactly what will be sent, digits included.
        rule.onNodeWithTag("confirm-message").assertTextEquals("ساعت 7 دیر می‌رسم، شام بخورید")
        assertEquals(0, app.messageAction.runs)
        tap(R.string.confirm_send)
        assertEquals(1, app.messageAction.runs)
        rule.onNodeWithTag("result").assertIsDisplayed()
    }

    @Test fun refusingAMessageSendsNothing() {
        type(MESSAGE)
        tap(R.string.no)
        rule.onNodeWithText("cancelled").assertIsDisplayed()
        assertEquals(0, app.messageAction.runs)
    }

    @Test fun chooseAContactThenCall() {
        mic().performClick()
        rule.waitForIdle()
        say(CALL)
        rule.onNodeWithText("علی رضایی").assertIsDisplayed()
        rule.onNodeWithText("علی کریمی").performScrollTo().performClick()
        rule.onNodeWithTag("confirm-summary").assertTextEquals("تماس با علی کریمی، \u2066۰۹۱۲۱۱۱۲۲۳۳\u2069")
        tap(R.string.confirm_call)
        assertEquals(1, app.callAction.runs)
    }

    @Test fun answerWithTheVoice() {
        mic().performClick()
        rule.waitForIdle()
        say(MESSAGE)
        say("چی")
        rule.onNodeWithText(text(R.string.unclear_answer)).assertDoesNotExist() // asked again, listening again
        say("چی")
        rule.onNodeWithText(text(R.string.unclear_answer)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(text(R.string.mic_answer)).assertIsEnabled().performClick()
        rule.waitForIdle()
        assertTrue(app.speech.isListening)
        say("بله")
        assertEquals(1, app.messageAction.runs)
    }

    @Test fun cancelFromTheMicrophoneBar() {
        mic().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.cancel)).performClick()
        rule.waitForIdle()
        assertFalse(app.speech.isListening)
        rule.onNodeWithText(text(R.string.hero_title)).assertIsDisplayed()
    }

    @Test fun permissionIsExplainedFirstAndLeadsToSettingsWhenBlocked() {
        type(CAMERA)
        rule.onNodeWithText("برای این کار دوربین لازم است.").assertIsDisplayed()
        tap(R.string.permission_allow)
        val question = app.permissionQuestions.single()
        rule.runOnIdle { app.controller.permissionResult(question.id, granted = false, blocked = true) }
        rule.onNodeWithText(text(R.string.permission_open_settings)).performScrollTo().assertIsDisplayed()
        tap(R.string.permission_not_now)
        assertEquals(Phase.Idle, app.controller.state.value.phase)
        rule.onNodeWithText(text(R.string.permission_open_settings)).performScrollTo().assertIsDisplayed()
    }

    @Test fun exampleFillsTheFieldWithoutRunning() {
        rule.onNodeWithText(CALL).performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(CALL, app.draft)
            assertEquals(Phase.Idle, app.controller.state.value.phase)
        }
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.waitForIdle()
        assertTrue(app.controller.state.value.phase is Phase.Choose)
        assertEquals("", app.draft)
    }
}
