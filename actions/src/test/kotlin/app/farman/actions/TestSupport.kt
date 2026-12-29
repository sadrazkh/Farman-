package app.farman.actions

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.ComponentName
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import app.farman.core.Preparation
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Exact names score 1.0, names containing the query as a word 0.9, one wrong letter 0.7. */
val testRank: (String, List<String>) -> List<Pair<Int, Double>> = { query, names ->
    names.mapIndexedNotNull { index, name ->
        val score = when {
            name == query -> 1.0
            query in name.split(' ') -> 0.9
            name.length == query.length && name.indices.count { name[it] != query[it] } == 1 -> 0.7
            else -> null
        }
        score?.let { index to it }
    }.sortedByDescending { it.second }
}

val app: Application get() = ApplicationProvider.getApplicationContext()

fun grant(vararg permissions: String) = shadowOf(app).grantPermissions(*permissions)

fun nextIntent(): Intent? = shadowOf(app).nextStartedActivity

internal fun person(name: String, vararg numbers: String) =
    Person(name, mergePhones(numbers.map { PhoneEntry(PhoneNumbers.dialable(it), PhoneNumbers.isMobile(it), null) }))

internal class FakeSms(var outcome: SmsOutcome = SmsOutcome.SENT) : SmsGateway {
    val sent = mutableListOf<Pair<String, String>>()
    override suspend fun send(number: String, text: String): SmsOutcome {
        sent += number to text
        return outcome
    }
}

internal fun handler(
    people: List<Person> = emptyList(),
    sms: SmsGateway = FakeSms(),
    confirmCalls: Boolean = true,
    now: LocalDateTime = LocalDateTime.of(2026, 12, 29, 19, 30),
) = PhoneCommandHandler(app, testRank, { PhoneOptions(confirmCalls) }, { people }, sms, { now.atZone(ZoneId.systemDefault()) })

internal fun handlerAt(clock: () -> ZonedDateTime) =
    PhoneCommandHandler(app, testRank, { PhoneOptions() }, { emptyList() }, FakeSms(), clock)

fun Preparation.action() = (this as? Preparation.Ready ?: error("not ready: $this")).action
fun Preparation.failure() = (this as? Preparation.Failed ?: error("not failed: $this")).message

/** Installs an app with one activity answering to [filters]. */
@Suppress("DEPRECATION")
fun install(id: String, title: String, vararg filters: IntentFilter = arrayOf(launcherFilter())) {
    val packages = shadowOf(app.packageManager)
    val application = ApplicationInfo().apply {
        packageName = id
        nonLocalizedLabel = title
        flags = ApplicationInfo.FLAG_INSTALLED
    }
    packages.installPackage(PackageInfo().apply {
        packageName = id
        applicationInfo = application
    })
    packages.addOrUpdateActivity(ActivityInfo().apply {
        packageName = id
        name = "$id.Main"
        exported = true
        nonLocalizedLabel = title
        applicationInfo = application
    })
    filters.forEach { packages.addIntentFilterForActivity(ComponentName(id, "$id.Main"), it) }
}

fun launcherFilter() = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }

fun actionFilter(action: String, scheme: String? = null) = IntentFilter(action).apply {
    addCategory(Intent.CATEGORY_DEFAULT)
    scheme?.let(::addDataScheme)
}

fun installClock() =
    install("com.clock", "Clock", actionFilter(AlarmClock.ACTION_SET_ALARM), actionFilter(AlarmClock.ACTION_SHOW_ALARMS))

/** Like the real ones, which name only the MIME type. */
fun installCalendar() = install(
    "com.calendar", "Calendar",
    actionFilter(Intent.ACTION_INSERT).apply { addDataType("vnd.android.cursor.dir/event") },
)

fun assertContains(text: String, part: String) = assertTrue("«$part» missing in: $text", part in text)
