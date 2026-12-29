package app.farman.actions

import app.farman.core.Channel
import app.farman.core.Command
import app.farman.core.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JoinedNamesTest {
    private fun message(name: String, body: String = "سلام", channel: Channel = Channel.SMS) =
        Command.SendMessage(Recipient.Name(name), body, channel)

    private fun find(commands: List<Command>, spoken: String, vararg contacts: String) =
        joinedContacts(commands, spoken, contacts.map { person(it, "09121111111") }, testRank)

    private val both = listOf(message("علی"), message("سارا"))
    private val sentence = "به علی و سارا پیامک بده سلام"

    @Test fun oneContactWithBothNamesIsPreferred() {
        val found = find(both, sentence, "حسن", "علی و سارا").single()
        assertEquals(message("علی و سارا"), found.command)
        assertEquals(0 to 2, found.from to found.until)
        assertTrue(found.sure)
        assertTrue("only one of them is there", find(both, sentence, "علی", "علی و سارا").single().sure)
    }

    @Test fun askedWhenTheTwoAreThereAsWell() {
        assertFalse(find(both, sentence, "علی رضایی", "سارا", "علی و سارا").single().sure)
    }

    @Test fun nothingToJoin() {
        assertTrue(find(both, sentence, "علی", "سارا").isEmpty())
        assertTrue("said separately", find(both, "به علی و به سارا پیامک بده سلام", "علی و سارا").isEmpty())
        val different = listOf(message("علی"), message("سارا", "خداحافظ"))
        assertTrue(find(different, sentence, "علی و سارا").isEmpty())
        assertTrue(find(listOf(message("علی"), Command.TakePhoto), sentence, "علی و سارا").isEmpty())
        val numbers = both.map { it.copy(who = Recipient.Number("0912")) }
        assertTrue(find(numbers, sentence, "علی و سارا").isEmpty())
    }

    @Test fun theLongestNameWinsAndOthersStay() {
        val calls = listOf("رضا", "علی", "سارا", "حسن").map { Command.Call(Recipient.Name(it)) }
        val spoken = "به رضا و علی و سارا و حسن زنگ بزن"
        val found = find(listOf(Command.TakePhoto) + calls, spoken, "علی و سارا", "علی و سارا و حسن").single()
        assertEquals(Command.Call(Recipient.Name("علی و سارا و حسن")), found.command)
        assertEquals(listOf("علی", "سارا", "حسن"), found.people)
        assertEquals(2 to 5, found.from to found.until)
    }
}
