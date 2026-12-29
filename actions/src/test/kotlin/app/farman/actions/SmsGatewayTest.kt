package app.farman.actions

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.os.Looper
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SmsGatewayTest {
    // The manager for the default SIM asks the phone service for its number, which does not exist here.
    private val manager = SmsManager.getSmsManagerForSubscriptionId(1)
    private val gateway = AndroidSmsGateway(app, timeoutMillis = 1_000) { manager }
    private val telephony get() = shadowOf(app.getSystemService(TelephonyManager::class.java))
    private val radio get() = shadowOf(manager)

    @Before fun simIn() = telephony.setSimState(TelephonyManager.SIM_STATE_READY)

    private fun receivers() = shadowOf(app as Application).registeredReceivers.count {
        it.intentFilter.actionsIterator().asSequence().any { action -> "SMS_SENT" in action }
    }

    private fun TestScope.sending(text: String) =
        async(start = CoroutineStart.UNDISPATCHED) { gateway.send("09121234567", text) }

    private fun answers(): List<PendingIntent> = radio.lastSentMultipartTextMessageParams.sentIntents

    private fun answer(intent: PendingIntent, code: Int) {
        intent.send(code)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun sentOnlyWhenEveryPartIs() = runTest {
        val result = sending("سلام ".repeat(40))
        val params = radio.lastSentMultipartTextMessageParams
        assertEquals("09121234567", params.destinationAddress)
        assertEquals("سلام ".repeat(40), params.parts.joinToString(""))
        answers().forEach {
            assertFalse(result.isCompleted)
            answer(it, Activity.RESULT_OK)
        }
        assertEquals(SmsOutcome.SENT, result.await())
        assertEquals(0, receivers())
    }

    @Test fun radioErrors() = runTest {
        mapOf(
            SmsManager.RESULT_ERROR_NO_SERVICE to SmsOutcome.NO_SERVICE,
            SmsManager.RESULT_ERROR_RADIO_OFF to SmsOutcome.RADIO_OFF,
            SmsManager.RESULT_ERROR_LIMIT_EXCEEDED to SmsOutcome.BLOCKED,
            SmsManager.RESULT_ERROR_GENERIC_FAILURE to SmsOutcome.FAILED,
        ).forEach { (code, outcome) ->
            val result = sending("سلام")
            answer(answers().first(), code)
            assertEquals(outcome, result.await())
        }
    }

    @Test fun partlySentIsNotCalledUnsent() = runTest {
        val result = sending("سلام ".repeat(40))
        answer(answers()[0], Activity.RESULT_OK)
        answers().drop(1).forEach { answer(it, SmsManager.RESULT_ERROR_NO_SERVICE) }
        assertEquals(SmsOutcome.PARTLY_SENT, result.await())
    }

    @Test fun silenceIsNotSuccess() = runTest {
        val result = sending("سلام")
        assertEquals(1, receivers())
        advanceTimeBy(1_001)
        assertEquals(SmsOutcome.NO_ANSWER, result.await())
        assertEquals(0, receivers())
    }

    @Test fun noSim() = runTest {
        telephony.setSimState(TelephonyManager.SIM_STATE_ABSENT)
        assertEquals(SmsOutcome.NO_SIM, gateway.send("09121234567", "سلام"))
        assertTrue(radio.lastSentMultipartTextMessageParams == null)
    }
}
