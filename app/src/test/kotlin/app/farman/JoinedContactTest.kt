package app.farman

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.test.core.app.ApplicationProvider
import app.farman.actions.PhoneCommandHandler
import app.farman.core.Command
import app.farman.core.Recipient
import app.farman.nlu.NameMatcher
import app.farman.nlu.PersianCommandParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The real parser and the real name matcher with a contact that has an "و" in its name. */
@RunWith(RobolectricTestRunner::class)
class JoinedContactTest {
    class Contacts : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, s: String?, a: Array<String>?, o: String?) =
            MatrixCursor(projection!!).apply {
                names.forEachIndexed { i, name ->
                    addRow(projection.map { if (it == Phone.DISPLAY_NAME) name else if (it == Phone.NUMBER) "0912000000$i" else i })
                }
            }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private fun joined(sentence: String, vararg contacts: String) = runBlocking {
        names = contacts.toList()
        Robolectric.buildContentProvider(Contacts::class.java).create(ContactsContract.AUTHORITY)
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS)
        val parsed = PersianCommandParser().parse(sentence)
        assertEquals("the parser splits: $parsed", 2, parsed.commands.size)
        PhoneCommandHandler(app, NameMatcher().asRanker()).joinedContacts(parsed.commands, parsed.normalizedText)
    }

    @Test fun messageAndCall() {
        for (sentence in listOf("به علی و سارا پیامک بده راه افتادم.", "به علی و سارا زنگ بزن", "با علی و سارا تماس بگیر")) {
            val found = joined(sentence, "حسن", "علی و سارا", "علی رضایی").single()
            assertEquals("علی و سارا", found.name)
            assertTrue(sentence, found.sure)
        }
    }

    @Test fun spellingOfTheContactDoesNotMatter() {
        assertTrue(joined("به علی و سارا زنگ بزن", "علي و سارا").single().sure)
        assertEquals(false, joined("به علی و سارا زنگ بزن", "علی و سارا رضایی").single().sure)
        assertTrue(joined("به علی و سارا زنگ بزن", "علی سارا").isEmpty())
    }

    @Test fun twoPeopleStayTwo() {
        assertTrue(joined("به علی و سارا زنگ بزن", "علی رضایی", "سارا").isEmpty())
        assertTrue(joined("به علی و به سارا زنگ بزن", "علی و سارا").isEmpty())
        assertEquals(false, joined("به علی و سارا زنگ بزن", "علی رضایی", "سارا", "علی و سارا").single().sure)
    }

    @Test fun emergencyNumbersAreRecognised() {
        val phone = PhoneCommandHandler(ApplicationProvider.getApplicationContext(), NameMatcher().asRanker())
        assertTrue(phone.isEmergency(Command.Call(Recipient.Number("115"))))
        assertEquals(false, phone.isEmergency(Command.Call(Recipient.Number("09121112233"))))
        assertEquals(false, phone.isEmergency(Command.SendMessage(Recipient.Number("115"), "سلام")))
    }

    private companion object {
        var names: List<String> = emptyList()
    }
}
