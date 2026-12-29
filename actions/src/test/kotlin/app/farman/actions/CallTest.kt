package app.farman.actions

import android.Manifest.permission.CALL_PHONE
import android.Manifest.permission.READ_CONTACTS
import android.content.Intent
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
class CallTest {
    private val people = listOf(
        person("علی رضایی", "09121111111"),
        person("علی محمدی", "+989122222222"),
        person("سارا", "02188776655", "09123333333", "+98 912 333 3333"),
        person("مادر", "+989124444444", "0912 444 4444"),
        person("رضا", "09125555555"),
        person("رضا کریمی", "09126666666"),
        person("پلیس", "110"),
    )

    private fun call(name: String) = Command.Call(Recipient.Name(name))
    private fun callNumber(number: String) = Command.Call(Recipient.Number(number))

    @Test fun callsTheOnlyMatchAfterConfirmation() = runTest {
        grant(READ_CONTACTS, CALL_PHONE)
        val action = handler(people).prepare(call("مادر")).action()
        assertEquals("تماس با مادر، 09124444444", action.summary)
        assertTrue(action.needsConfirmation)
        assertNull("nothing dialled in prepare", nextIntent())

        assertTrue(action.run().ok)
        val intent = nextIntent()!!
        assertEquals(Intent.ACTION_CALL, intent.action)
        assertEquals("tel:+989124444444", intent.data!!.let { it.scheme + ":" + it.schemeSpecificPart })
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)

        assertFalse("runs only once", action.run().ok)
        assertNull(nextIntent())
    }

    @Test fun confirmationCanBeTurnedOffExceptForWeakMatches() = runTest {
        grant(READ_CONTACTS, CALL_PHONE)
        val handler = handler(people, confirmCalls = false)
        assertFalse(handler.prepare(call("مادر")).action().needsConfirmation)
        assertTrue(handler.prepare(call("مادو")).action().needsConfirmation)
    }

    @Test fun asksWhichPerson() = runTest {
        grant(READ_CONTACTS, CALL_PHONE)
        val handler = handler(people)
        val choice = handler.prepare(call("علی")) as Preparation.Choose
        assertEquals(listOf("علی رضایی", "علی محمدی"), choice.options.map { it.label })
        assertEquals(listOf("09121111111", "09122222222"), choice.options.map { it.detail })
        assertEquals("تماس با علی محمدی، 09122222222", handler.prepare(choice.options[1].command).action().summary)
        assertNull(nextIntent())
    }

    @Test fun closeScoresCompeteAndDistantOnesDoNot() {
        assertEquals(listOf(0, 1), listOf(0 to 0.9, 1 to 0.8, 2 to 0.7).contenders().map { it.first })
        assertEquals(listOf(0), listOf(0 to 1.0, 1 to 0.97).contenders().map { it.first })
    }

    @Test fun exactNameWins() = runTest {
        grant(READ_CONTACTS, CALL_PHONE)
        assertContains(handler(people).prepare(call("رضا")).action().summary, "09125555555")
    }

    @Test fun asksWhichNumberMobileFirst() = runTest {
        grant(READ_CONTACTS, CALL_PHONE)
        val choice = handler(people).prepare(call("سارا")) as Preparation.Choose
        assertContains(choice.prompt, "سارا")
        assertEquals(listOf("09123333333", "02188776655"), choice.options.map { it.detail })
    }

    @Test fun samePersonStoredTwiceIsOnePerson() = runTest {
        grant(READ_CONTACTS, CALL_PHONE)
        val twice = listOf(person("نگار", "09127777777"), person("نگار", "+989127777777"))
        assertContains(handler(twice).prepare(call("نگار")).action().summary, "نگار")
    }

    @Test fun noMatch() = runTest {
        grant(READ_CONTACTS, CALL_PHONE)
        assertContains(handler(people).prepare(call("فرهاد")).failure(), "فرهاد")
    }

    @Test fun permissionsAskedThenRefused() = runTest {
        val handler = handler(people)
        val ask = handler.prepare(call("مادر")) as Preparation.NeedsPermission
        assertEquals(listOf(READ_CONTACTS, CALL_PHONE), ask.permissions)
        handler.prepare(call("مادر")).failure()
        // Said again later: contacts are asked for again, since nothing works without them.
        assertEquals(listOf(READ_CONTACTS), (handler.prepare(call("مادر")) as Preparation.NeedsPermission).permissions)
    }

    @Test fun cancellingThePermissionQuestionIsNoRefusal() = runTest {
        val handler = handler(people)
        handler.prepare(call("مادر")) as Preparation.NeedsPermission
        handler.permissionNotAnswered()
        handler.prepare(call("مادر")) as Preparation.NeedsPermission
    }

    @Test fun refusedCallPermissionOpensDialer() = runTest {
        val handler = handler(people)
        handler.prepare(call("مادر")) as Preparation.NeedsPermission
        grant(READ_CONTACTS)
        val action = handler.prepare(call("مادر")).action()
        assertContains(action.summary, "شماره‌گیر")
        action.run()
        assertEquals(Intent.ACTION_DIAL, nextIntent()!!.action)
    }

    @Test fun numberNeedsNoContacts() = runTest {
        val ask = handler(people).prepare(callNumber("09129999999")) as Preparation.NeedsPermission
        assertEquals(listOf(CALL_PHONE), ask.permissions)
    }

    @Test fun emergencyOnlyOpensDialerAndNeverAsksForPermission() = runTest {
        listOf("110", "112", "115", "125").forEach { number ->
            val action = handler(people).prepare(callNumber(number)).action()
            assertFalse(action.needsConfirmation)
            action.run()
            val intent = nextIntent()!!
            assertEquals(Intent.ACTION_DIAL, intent.action)
            assertEquals(number, intent.data!!.schemeSpecificPart)
        }
        grant(READ_CONTACTS, CALL_PHONE)
        handler(people).prepare(call("پلیس")).action().run()
        assertEquals(Intent.ACTION_DIAL, nextIntent()!!.action)
    }

    @Test fun serviceCodesOnlyOpenDialer() = runTest {
        grant(READ_CONTACTS, CALL_PHONE)
        handler(listOf(person("شارژ", "*140#"))).prepare(call("شارژ")).action().run()
        val intent = nextIntent()!!
        assertEquals(Intent.ACTION_DIAL, intent.action)
        assertEquals("*140#", intent.data!!.schemeSpecificPart)
    }

    @Test fun sharedNumberNamesBothPeople() = runTest {
        grant(READ_CONTACTS, CALL_PHONE)
        val family = listOf(person("پدر", "02188776655"), person("خاله", "02188776655"))
        assertContains(handler(family).prepare(callNumber("02188776655")).action().summary, "پدر یا خاله")
    }

    @Test fun emptyNameIsAskedFor() = runTest {
        val question = handler(people).prepare(call(" ")) as Preparation.NeedsInput
        assertEquals(call("مادر"), question.complete("مادر"))
        assertEquals(callNumber("09121234567"), question.complete("۰۹۱۲ ۱۲۳ ۴۵۶۷"))
    }
}
