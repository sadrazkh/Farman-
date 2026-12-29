package app.farman.actions

import android.Manifest.permission.READ_CONTACTS
import android.Manifest.permission.SEND_SMS
import android.content.Intent
import app.farman.core.Channel
import app.farman.core.Command
import app.farman.core.Preparation
import app.farman.core.Recipient
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MessageTest {
    private val people = listOf(
        person("مادر", "02188776655", "+989124444444"),
        person("علی رضایی", "09121111111"),
        person("علی محمدی", "09122222222"),
        person("جان", "+447911123456"),
    )
    private val sms = FakeSms()

    private fun message(name: String, body: String?, channel: Channel = Channel.SMS) =
        Command.SendMessage(Recipient.Name(name), body, channel)

    @Test fun smsShowsEverythingAndIsSentOnlyByRun() = runTest {
        grant(READ_CONTACTS, SEND_SMS)
        val action = handler(people, sms, confirmCalls = false).prepare(message("مادر", "شب دیر می‌آیم")).action()
        assertEquals("پیامک به مادر، 09124444444: «شب دیر می‌آیم»", action.summary)
        assertTrue(action.needsConfirmation)
        assertTrue(sms.sent.isEmpty())

        assertTrue(action.run().ok)
        assertFalse(action.run().ok)
        assertEquals(listOf("+989124444444" to "شب دیر می‌آیم"), sms.sent)
    }

    @Test fun everyFailureIsReported() = runTest {
        grant(READ_CONTACTS, SEND_SMS)
        val messages = (SmsOutcome.entries - SmsOutcome.SENT).map { outcome ->
            val result = handler(people, FakeSms(outcome)).prepare(message("مادر", "سلام")).action().run()
            assertFalse("$outcome", result.ok)
            result.message
        }
        assertEquals(messages.size, messages.distinct().size)
    }

    @Test fun missingTextIsAskedFor() = runTest {
        grant(READ_CONTACTS, SEND_SMS)
        val handler = handler(people, sms)
        val question = handler.prepare(message("مادر", null)) as Preparation.NeedsInput
        assertContains(question.prompt, "مادر")
        assertContains(handler.prepare(question.complete("سلام")).action().summary, "«سلام»")
        assertTrue(handler.prepare(message("مادر", "  ")) is Preparation.NeedsInput)
    }

    @Test fun choiceKeepsTheText() = runTest {
        grant(READ_CONTACTS, SEND_SMS)
        val handler = handler(people, sms)
        val choice = handler.prepare(message("علی", "سلام")) as Preparation.Choose
        assertEquals("پیامک به علی محمدی، 09122222222: «سلام»", handler.prepare(choice.options[1].command).action().summary)
        assertTrue(sms.sent.isEmpty())
    }

    @Test fun refusedSmsPermissionOpensTheSmsApp() = runTest {
        val handler = handler(people, sms)
        val ask = handler.prepare(message("مادر", "سلام")) as Preparation.NeedsPermission
        assertEquals(listOf(READ_CONTACTS, SEND_SMS), ask.permissions)
        grant(READ_CONTACTS)
        val result = handler.prepare(message("مادر", "سلام")).action().run()
        assertContains(result.message, "خودتان")
        val intent = nextIntent()!!
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals("smsto", intent.data!!.scheme)
        assertEquals("سلام", intent.getStringExtra("sms_body"))
        assertTrue(sms.sent.isEmpty())
    }

    @Test fun whatsAppOpensChatAndSaysTheUserMustSend() = runTest {
        grant(READ_CONTACTS)
        install("com.whatsapp", "WhatsApp")
        val action = handler(people).prepare(message("مادر", "سلام & درود", Channel.WHATSAPP)).action()
        assertNull(nextIntent())
        assertContains(action.run().message, "خودتان")
        val intent = nextIntent()!!
        assertEquals("com.whatsapp", intent.`package`)
        assertEquals("/989124444444", intent.data!!.path)
        assertEquals("سلام & درود", intent.data!!.getQueryParameter("text"))
    }

    @Test fun telegramKeepsForeignNumbers() = runTest {
        grant(READ_CONTACTS)
        install("org.telegram.messenger", "Telegram", actionFilter(Intent.ACTION_VIEW, "tg"))
        handler(people).prepare(message("جان", "hi", Channel.TELEGRAM)).action().run()
        assertEquals("tg://resolve?phone=447911123456&text=hi", nextIntent()!!.dataString)
    }

    @Test fun missingChatApps() = runTest {
        grant(READ_CONTACTS)
        assertContains(handler(people).prepare(message("مادر", "سلام", Channel.WHATSAPP)).failure(), "نصب نیست")
        assertContains(handler(people).prepare(message("مادر", "سلام", Channel.TELEGRAM)).failure(), "نصب نیست")
    }
}
