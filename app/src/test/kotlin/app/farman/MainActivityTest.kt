package app.farman

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.farman.assistant.OutcomeStatus
import app.farman.assistant.Phase
import app.farman.entry.Opening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The real activity with the real modules behind it; only Android itself is simulated. */
@RunWith(RobolectricTestRunner::class)
@Config(application = FarmanApplication::class, qualifiers = "w393dp-h852dp-xhdpi")
class MainActivityTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<FarmanApplication>()
    private val state get() = app.graph.assistant.state.value

    private fun text(id: Int) = app.getString(id)

    private fun open(action: String = Intent.ACTION_MAIN): ActivityScenario<MainActivity> =
        ActivityScenario.launch(Intent(app as Context, MainActivity::class.java).setAction(action))

    private fun type(command: String) {
        rule.onNode(hasSetTextAction()).performTextInput(command)
        rule.onNodeWithContentDescription(text(R.string.send_text)).performClick()
    }

    private fun shows(id: Int) = rule.onAllNodes(hasText(text(id))).fetchSemanticsNodes().isNotEmpty()

    private fun waitForText(id: Int) = rule.waitUntil(10_000) { shows(id) }

    /** Also lets results from background threads through to the main thread. */
    private fun until(condition: () -> Boolean) = rule.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun skipWelcome() {
        // The stored settings live as long as the test process, so only the first test sees the welcome screen.
        rule.waitUntil(10_000) { shows(R.string.welcome_type) || shows(R.string.hero_title) }
        if (shows(R.string.welcome_type)) rule.onNodeWithText(text(R.string.welcome_type)).performClick()
        waitForText(R.string.hero_title)
    }

    @Test fun typedQuestionIsAnsweredByTheRealModules() {
        open().use {
            skipWelcome()
            type("ساعت چنده؟")
            until { state.phase == Phase.Idle && state.outcomes.isNotEmpty() }
            assertEquals(OutcomeStatus.DONE, state.outcomes.single().status)
            rule.onNodeWithTag("result").assertIsDisplayed()
        }
    }

    @Test fun openQuestionSurvivesRotationAndNothingRunsTwice() {
        open().use { scenario ->
            skipWelcome()
            type("شماره 09121234567 رو بگیر")
            until { state.phase is Phase.Permission }
            rule.onNodeWithText(text(R.string.permission_not_now)).performScrollTo().performClick()
            until { state.phase is Phase.Confirm }
            val question = state.phase
            scenario.recreate()
            assertEquals(question::class, state.phase::class)
            assertEquals((question as Phase.Confirm).id, (state.phase as Phase.Confirm).id)
            assertNull(shadowOf(app).peekNextStartedActivity())
            Thread.sleep(700) // the guard against double taps uses real time here
            rule.onNodeWithText(text(R.string.confirm_call)).performScrollTo().performClick()
            until { state.phase == Phase.Idle }
            assertEquals(Intent.ACTION_DIAL, shadowOf(app).nextStartedActivity.action)
            scenario.recreate()
            assertEquals(Phase.Idle, state.phase)
            assertNull(shadowOf(app).nextStartedActivity)
        }
    }

    @Test fun listenShortcutAsksForTheMicrophoneFirst() {
        ActivityScenario.launch<MainActivity>(Opening.listenIntent(app)).use {
            waitForText(R.string.welcome_allow)
            assertEquals(Phase.Idle, state.phase)
        }
    }

    @Test fun closingTheAppDropsTheQuestion() {
        open().use {
            skipWelcome()
            type("شماره 09121234567 رو بگیر")
            until { state.phase is Phase.Question }
        }
        assertTrue(state.phase == Phase.Idle)
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
