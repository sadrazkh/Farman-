package app.farman.actions

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

internal enum class SmsOutcome { SENT, NO_SIM, NO_SERVICE, RADIO_OFF, BLOCKED, FAILED, PARTLY_SENT, NO_ANSWER }

internal fun interface SmsGateway {
    suspend fun send(number: String, text: String): SmsOutcome
}

internal class AndroidSmsGateway(
    private val context: Context,
    /** Long, because with two SIMs and no default Android first asks the user which one to use. */
    private val timeoutMillis: Long = 60_000,
    private val smsManager: () -> SmsManager? = { defaultSmsManager(context) },
) : SmsGateway {

    override suspend fun send(number: String, text: String): SmsOutcome {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        if (telephony == null || telephony.simState == TelephonyManager.SIM_STATE_ABSENT) return SmsOutcome.NO_SIM
        val manager = smsManager() ?: return SmsOutcome.FAILED

        val parts = manager.divideMessage(text)
        val answers = Channel<SmsOutcome>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                answers.trySend(outcomeOf(resultCode))
            }
        }
        // A new action per message, so a late answer for an earlier one is not mistaken for this one.
        val action = "${context.packageName}.SMS_SENT.${UUID.randomUUID()}"
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        try {
            val sent = parts.indices.map { index ->
                PendingIntent.getBroadcast(
                    context, index, Intent(action).setPackage(context.packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
                )
            }
            manager.sendMultipartTextMessage(number, null, parts, ArrayList(sent), null)
            return withTimeoutOrNull(timeoutMillis) {
                val results = List(parts.size) { answers.receive() }
                when {
                    results.all { it == SmsOutcome.SENT } -> SmsOutcome.SENT
                    SmsOutcome.SENT in results -> SmsOutcome.PARTLY_SENT
                    else -> results.first()
                }
            } ?: SmsOutcome.NO_ANSWER
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private fun outcomeOf(code: Int) = when (code) {
        Activity.RESULT_OK -> SmsOutcome.SENT
        SmsManager.RESULT_ERROR_NO_SERVICE -> SmsOutcome.NO_SERVICE
        SmsManager.RESULT_ERROR_RADIO_OFF -> SmsOutcome.RADIO_OFF
        SmsManager.RESULT_ERROR_LIMIT_EXCEEDED,
        SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED,
        SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED -> SmsOutcome.BLOCKED
        else -> SmsOutcome.FAILED
    }
}

/** Uses the SIM the user chose for messages in the phone settings. */
@Suppress("DEPRECATION")
private fun defaultSmsManager(context: Context): SmsManager? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(SmsManager::class.java)
    else SmsManager.getDefault()
