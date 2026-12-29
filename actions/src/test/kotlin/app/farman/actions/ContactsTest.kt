package app.farman.actions

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ContactsTest {
    class FakeContacts : ContentProvider() {
        override fun onCreate() = true
        override fun query(
            uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?,
        ): Cursor = MatrixCursor(projection!!).apply {
            rows.forEach { row -> addRow(projection.map { row[it] }) }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    private fun setUp(vararg contacts: Map<String, Any?>) {
        rows = contacts.toList()
        Robolectric.buildContentProvider(FakeContacts::class.java).create(ContactsContract.AUTHORITY)
    }

    private fun row(id: Long, name: String, number: String, type: Int, starred: Int = 0, times: Int = 0) = mapOf(
        Phone.CONTACT_ID to id, Phone.DISPLAY_NAME to name, Phone.NUMBER to number, Phone.TYPE to type,
        Phone.STARRED to starred, Phone.TIMES_CONTACTED to times,
    )

    @Test fun readsMergesAndOrders() = runTest {
        setUp(
            row(1, "بهرام", "0211111111", Phone.TYPE_HOME),
            row(1, "بهرام", "0912 111 1111", Phone.TYPE_MOBILE),
            row(1, "بهرام", "+989121111111", Phone.TYPE_OTHER),
            row(2, "سارا", "09122222222", Phone.TYPE_MOBILE, times = 9),
            row(3, "مادر", "09123333333", Phone.TYPE_MOBILE, starred = 1),
            row(4, "0912444", "0912444", Phone.TYPE_MOBILE),
            row(5, "بی‌شماره", "", Phone.TYPE_MOBILE),
        )
        grant(Manifest.permission.READ_CONTACTS)

        val people = AndroidPhoneBook(app).people()
        assertEquals(listOf("مادر", "سارا", "بهرام"), people.map { it.name })
        assertEquals(
            listOf(PhoneEntry("+989121111111", true, "موبایل"), PhoneEntry("0211111111", false, "خانه")),
            people.last().phones,
        )
        assertEquals(listOf("مادر", "سارا"), ContactSource(app).names(2))
    }

    @Test fun emptyWithoutPermission() = runTest {
        setUp(row(1, "سارا", "09122222222", Phone.TYPE_MOBILE))
        assertEquals(emptyList<String>(), ContactSource(app).names(10))
    }

    @Test fun emptyWithoutContactsApp() = runTest {
        grant(Manifest.permission.READ_CONTACTS)
        assertEquals(emptyList<String>(), ContactSource(app).names(10))
    }

    private companion object {
        var rows: List<Map<String, Any?>> = emptyList()
    }
}
