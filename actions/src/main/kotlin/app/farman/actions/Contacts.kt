package app.farman.actions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.provider.ContactsContract.CommonDataKinds.Phone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Contact names, for telling the speech recogniser which names are likely. */
class ContactSource internal constructor(private val book: PhoneBook) {
    constructor(context: Context) : this(AndroidPhoneBook(context))

    /** Starred and frequently contacted people first. Empty without permission to read contacts. */
    suspend fun names(limit: Int): List<String> =
        book.people().asSequence().map { it.name }.distinct().take(limit.coerceAtLeast(0)).toList()
}

/** [number] is dialable; [kind] is e.g. "خانه". */
internal data class PhoneEntry(val number: String, val mobile: Boolean, val kind: String?)

/** Has at least one number, mobiles first, none twice. */
internal data class Person(val name: String, val phones: List<PhoneEntry>)

internal fun interface PhoneBook {
    /** Starred and frequently contacted people first; empty when contacts cannot be read. */
    suspend fun people(): List<Person>
}

/** Writing one number in two ways is common; the +98 form is kept because it also works abroad. */
internal fun mergePhones(phones: List<PhoneEntry>): List<PhoneEntry> =
    phones.groupBy { PhoneNumbers.key(it.number) }.values.map { same ->
        PhoneEntry(
            number = (same.firstOrNull { it.number.startsWith("+") } ?: same.first()).number,
            mobile = same.any { it.mobile },
            kind = same.firstNotNullOfOrNull { it.kind },
        )
    }.sortedByDescending { it.mobile }

internal class AndroidPhoneBook(private val context: Context) : PhoneBook {
    override suspend fun people(): List<Person> = withContext(Dispatchers.IO) {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return@withContext emptyList()
        }
        // The provider is another app: it may be missing, disabled or broken by the manufacturer.
        try {
            context.contentResolver.query(Phone.CONTENT_URI, COLUMNS, null, null, null)?.use(::read).orEmpty()
        } catch (_: RuntimeException) {
            emptyList()
        }
    }

    private class Row(val id: Long, val name: String, val rank: Int, val phone: PhoneEntry)

    private fun read(cursor: Cursor): List<Person> {
        val id = cursor.getColumnIndexOrThrow(Phone.CONTACT_ID)
        val name = cursor.getColumnIndexOrThrow(Phone.DISPLAY_NAME)
        val number = cursor.getColumnIndexOrThrow(Phone.NUMBER)
        val type = cursor.getColumnIndex(Phone.TYPE)
        val label = cursor.getColumnIndex(Phone.LABEL)
        val starred = cursor.getColumnIndex(Phone.STARRED)
        val contacted = cursor.getColumnIndex(Phone.TIMES_CONTACTED)

        val rows = mutableListOf<Row>()
        while (cursor.moveToNext()) {
            val displayName = cursor.getString(name)?.trim().orEmpty()
            val raw = cursor.getString(number).orEmpty()
            if (displayName.none(Char::isLetter) || !PhoneNumbers.isPlausible(raw)) continue
            val phoneType = if (type >= 0) cursor.getInt(type) else 0
            // Android 10 and later always report 0 here, which leaves only the stars.
            val timesContacted = if (contacted >= 0) cursor.getInt(contacted) else 0
            rows += Row(
                id = cursor.getLong(id),
                name = displayName,
                rank = if (starred >= 0 && cursor.getInt(starred) != 0) Int.MAX_VALUE else timesContacted,
                phone = PhoneEntry(
                    number = PhoneNumbers.dialable(raw),
                    mobile = phoneType == Phone.TYPE_MOBILE || PhoneNumbers.isMobile(raw),
                    kind = when (phoneType) {
                        Phone.TYPE_MOBILE -> "موبایل"
                        Phone.TYPE_HOME -> "خانه"
                        Phone.TYPE_WORK -> "محل کار"
                        Phone.TYPE_WORK_MOBILE -> "موبایل کار"
                        Phone.TYPE_CUSTOM -> if (label >= 0) cursor.getString(label)?.ifBlank { null } else null
                        else -> null
                    },
                ),
            )
        }
        return rows.groupBy { it.id }.values
            .sortedWith(compareByDescending<List<Row>> { it.first().rank }.thenBy { it.first().name })
            .map { person -> Person(person.first().name, mergePhones(person.map { it.phone })) }
    }

    private companion object {
        val COLUMNS = arrayOf(
            Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE, Phone.LABEL,
            Phone.STARRED, Phone.TIMES_CONTACTED,
        )
    }
}
