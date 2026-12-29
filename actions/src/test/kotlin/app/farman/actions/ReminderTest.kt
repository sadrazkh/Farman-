package app.farman.actions

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import app.farman.core.Command
import app.farman.core.Preparation
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.TimeZone

/** The fake clock says Tuesday 2026-12-29, 19:30, unless a test says otherwise. */
@RunWith(RobolectricTestRunner::class)
class ReminderTest {
    private val oldZone = TimeZone.getDefault()
    private val tehran = ZoneId.of("Asia/Tehran")

    @After fun restoreZone() = TimeZone.setDefault(oldZone)

    private fun at(text: String, zone: ZoneId = tehran): ZonedDateTime = LocalDateTime.parse(text).atZone(zone)
    private suspend fun remind(offset: Int?, hour: Int?, minute: Int? = hour?.let { 0 }, now: String = "2026-12-29T19:30") =
        handlerAt { at(now) }.prepare(Command.Remind("خرید نان", offset, hour, minute))
    private suspend fun alarm(offset: Int?, hour: Int, now: ZonedDateTime = at("2026-12-29T19:30")) =
        handlerAt { now }.prepare(Command.SetAlarm(hour, 0, dayOffset = offset))

    private fun Intent.start(zone: ZoneId = tehran) =
        Instant.ofEpochMilli(getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, -1)).atZone(zone).toLocalDateTime().toString()
    private fun Intent.end(zone: ZoneId = tehran) =
        Instant.ofEpochMilli(getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, -1)).atZone(zone).toLocalDateTime().toString()
    private fun Intent.allDay() = getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)

    @Test fun showAlarms() = runTest {
        handler().prepare(Command.ShowAlarms).failure()
        installClock()
        val action = handler().prepare(Command.ShowAlarms).action()
        assertNull(nextIntent())
        assertEquals("فهرست زنگ‌ها باز شد.", action.run().message)
        assertEquals(AlarmClock.ACTION_SHOW_ALARMS, nextIntent()!!.action)
    }

    @Test fun theClockTakesWhatItCanRingOnTheRightDay() = runTest {
        installClock()
        installCalendar()
        listOf(
            Triple(null, 22, "امروز"), Triple(0, 22, "امروز"), Triple(null, 7, "فردا"), Triple(1, 7, "فردا"),
        ).forEach { (offset, hour, day) ->
            val action = remind(offset, hour).action()
            assertTrue(action.summary, action.summary.endsWith("، $day، برای «خرید نان»"))
            assertFalse(action.needsConfirmation)
            assertNull(nextIntent())
            val result = action.run()
            assertTrue(result.ok)
            assertTrue(result.message, result.message.endsWith(" $day به برنامهٔ ساعت سپرده شد."))
            val intent = nextIntent()!!
            assertEquals(AlarmClock.ACTION_SET_ALARM, intent.action)
            assertEquals(hour, intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1))
            assertEquals("خرید نان", intent.getStringExtra(AlarmClock.EXTRA_MESSAGE))
            assertFalse(intent.hasExtra(AlarmClock.EXTRA_DAYS))
        }
    }

    @Test fun otherDaysGoToTheCalendar() = runTest {
        installClock()
        installCalendar()
        listOf(
            Triple(1, 22, "2026-12-30T22:00"), Triple(2, 7, "2026-12-31T07:00"), Triple(2, 22, "2026-12-31T22:00"),
        ).forEach { (offset, hour, start) ->
            val action = remind(offset, hour).action()
            assertNull(nextIntent())
            assertEquals(
                "تقویم باز شد؛ خودتان دکمهٔ ذخیره را بزنید. تقویم مثل ساعت زنگ نمی‌زند.", action.run().message,
            )
            val intent = nextIntent()!!
            assertEquals(Intent.ACTION_INSERT, intent.action)
            assertEquals(CalendarContract.Events.CONTENT_URI, intent.data)
            assertEquals("خرید نان", intent.getStringExtra(CalendarContract.Events.TITLE))
            assertEquals(start, intent.start())
            assertEquals(LocalDateTime.parse(start).plusMinutes(30).toString(), intent.end())
            assertFalse(intent.allDay())
        }
        assertEquals("رویداد تقویم «خرید نان»، پس‌فردا، پنجشنبه، ساعت هفت صبح", remind(2, 7).action().summary)
        assertContains(remind(3, 7).action().summary, "سه روز دیگر، جمعه")
    }

    @Test fun withoutATimeItIsAnAllDayEvent() = runTest {
        installClock()
        installCalendar()
        listOf("2026-12-29", "2026-12-30", "2026-12-31").forEachIndexed { offset, day ->
            remind(offset, null).action().run()
            val intent = nextIntent()!!
            assertTrue(intent.allDay())
            assertEquals("${day}T00:00", intent.start(ZoneOffset.UTC))
            assertEquals(LocalDateTime.parse("${day}T00:00").plusDays(1).toString(), intent.end(ZoneOffset.UTC))
        }
        assertEquals("رویداد تقویم «خرید نان»، فردا، چهارشنبه، تمام روز", remind(1, null).action().summary)
    }

    @Test fun withoutDayAndTimeNothingIsInvented() = runTest {
        installClock()
        installCalendar()
        val action = remind(null, null).action()
        assertEquals("رویداد تقویم «خرید نان»", action.summary)
        assertEquals(
            "تقویم باز شد؛ روز و ساعت را انتخاب کنید و دکمهٔ ذخیره را بزنید. تقویم مثل ساعت زنگ نمی‌زند.",
            action.run().message,
        )
        val intent = nextIntent()!!
        assertEquals("خرید نان", intent.getStringExtra(CalendarContract.Events.TITLE))
        assertFalse(intent.hasExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME))
        assertFalse(intent.hasExtra(CalendarContract.EXTRA_EVENT_ALL_DAY))
    }

    @Test fun aTimePastTodayDoesNotBecomeTomorrow() = runTest {
        installClock()
        installCalendar()
        val past = "این ساعت امروز گذشته است؛ برای فردا بگویید «فردا»."
        assertEquals(past, remind(0, 7).failure())
        assertEquals(past, remind(0, 19, 30).failure())
        assertEquals(past, alarm(0, 7).failure())
        assertNull(nextIntent())
    }

    @Test fun oddReminders() = runTest {
        installClock()
        remind(null, 24).failure()
        remind(null, 7, 60).failure()
        val question = handler().prepare(Command.Remind(" ", 1, 7, 0)) as Preparation.NeedsInput
        assertEquals(Command.Remind("خرید", 1, 7, 0), question.complete("خرید"))
    }

    @Test fun missingApps() = runTest {
        assertContains(remind(null, 7).failure(), "برنامهٔ ساعتی")
        assertContains(remind(2, 7).failure(), "برنامهٔ تقویم")
        assertContains(remind(null, null).failure(), "برنامهٔ تقویم")
        installCalendar()
        remind(1, 7).action().run()
        assertEquals("2026-12-30T07:00", nextIntent()!!.start())
        alarm(1, 7).failure()
    }

    @Test fun anAlarmForAnotherDayIsOfferedToTheCalendar() = runTest {
        installClock()
        installCalendar()
        val action = alarm(2, 6).action()
        assertTrue(action.needsConfirmation)
        assertEquals(
            "برنامهٔ ساعت زنگ را برای پس‌فردا نمی‌گذارد. به‌جایش رویداد تقویم «یادآوری» برای پس‌فردا، پنجشنبه، " +
                "ساعت شش صبح باز شود؟ تقویم مثل ساعت زنگ نمی‌زند.",
            action.summary,
        )
        assertNull(nextIntent())
        assertTrue(action.run().ok)
        assertEquals("2026-12-31T06:00", nextIntent()!!.start())

        val tomorrow = alarm(1, 22).action()
        assertTrue(tomorrow.needsConfirmation)
        assertContains(tomorrow.summary, "برای امروز می‌گذارد، نه فردا")
        assertFalse("«نه»" in tomorrow.summary)
        tomorrow.run()
        assertEquals("2026-12-30T22:00", nextIntent()!!.start())
    }

    @Test fun aroundMidnight() = runTest {
        installClock()
        installCalendar()
        assertContains(alarm(null, 0, at("2026-12-29T23:59:59")).action().summary, "فردا")
        assertContains(alarm(1, 0, at("2026-12-29T23:59:59")).action().summary, "فردا")
        assertContains(alarm(null, 7, at("2026-12-30T00:30")).action().summary, "امروز")
        assertContains(alarm(1, 0, at("2026-12-30T00:00")).action().summary, "فردا")
        // "Tomorrow at seven", said at half past midnight.
        val late = alarm(1, 7, at("2026-12-30T00:30")).action()
        assertTrue(late.needsConfirmation)
        assertContains(late.summary, "دستور را با «امروز» بگویید")
    }

    /** The time passes between preparing and running. */
    @Test fun anAlarmThatIsTooLateIsNotSet() = runTest {
        installClock()
        var now = at("2026-12-29T19:29:59")
        val action = handlerAt { now }.prepare(Command.SetAlarm(19, 30, dayOffset = 0)).action()
        now = at("2026-12-29T19:30")
        assertFalse(action.run().ok)
        assertNull(nextIntent())
    }

    @Test fun midnightBeforeTheYesKeepsTheDate() = runTest {
        installCalendar()
        var now = at("2026-12-29T23:59")
        val action = handlerAt { now }.prepare(Command.SetAlarm(6, 0, dayOffset = 2)).action()
        now = at("2026-12-30T00:01")
        action.run()
        assertEquals("2026-12-31T06:00", nextIntent()!!.start())
    }

    @Test fun daylightSaving() = runTest {
        installClock()
        installCalendar()
        val berlin = ZoneId.of("Europe/Berlin")
        // 02:00 to 03:00 is skipped, so 02:30 rings at 03:30.
        val afterGap = at("2026-03-29T03:10", berlin)
        assertContains(alarmAt(afterGap, 2, 30).action().summary, "امروز")
        // 02:30 comes twice; the second one is still ahead.
        val firstPass = at("2026-10-25T02:45", berlin).withEarlierOffsetAtOverlap()
        assertContains(alarmAt(firstPass, 2, 30).action().summary, "امروز")
        assertContains(alarmAt(firstPass.withLaterOffsetAtOverlap(), 2, 30).action().summary, "فردا")
        // The offset changes between now and the event.
        handlerAt { at("2026-03-28T12:00", berlin) }.prepare(Command.Remind("خرید", 2, 7, 0)).action().run()
        assertEquals("2026-03-30T07:00", nextIntent()!!.start(berlin))
    }

    private suspend fun alarmAt(now: ZonedDateTime, hour: Int, minute: Int) =
        handlerAt { now }.prepare(Command.SetAlarm(hour, minute))

    @Test fun allDayDateIsTheSameInEveryZone() = runTest {
        installCalendar()
        listOf("Asia/Tehran", "Pacific/Auckland", "America/Los_Angeles").forEach { id ->
            handlerAt { at("2026-12-29T23:30", ZoneId.of(id)) }.prepare(Command.Remind("خرید", 1)).action().run()
            assertEquals(id, "2026-12-30T00:00", nextIntent()!!.start(ZoneOffset.UTC))
        }
    }

    /** The real clock follows the phone's time zone. */
    @Test fun theRealClockUsesThePhonesZone() = runTest {
        installCalendar()
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"))
        val zone = ZoneId.of("Pacific/Kiritimati")
        val before = ZonedDateTime.now(zone).toLocalDate()
        PhoneCommandHandler(app, testRank).prepare(Command.Remind("خرید", 2, 7, 0)).action().run()
        val start = nextIntent()!!.start(zone)
        val after = ZonedDateTime.now(zone).toLocalDate()
        assertTrue(start, start in listOf(before, after).map { "${it.plusDays(2)}T07:00" })
    }

    @Test fun reminderNeedsNoCalendarPermission() {
        val packages = app.packageManager
        val wanted = packages.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty()
        assertFalse(wanted.any { "CALENDAR" in it })
    }
}
