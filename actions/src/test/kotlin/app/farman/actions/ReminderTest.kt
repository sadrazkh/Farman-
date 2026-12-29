package app.farman.actions

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import app.farman.core.Command
import app.farman.core.Day
import app.farman.core.Option
import app.farman.core.Preparation
import app.farman.core.Week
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

    private suspend fun prepare(command: Command, now: String = "2026-12-29T19:30") = handlerAt { at(now) }.prepare(command)
    private suspend fun Preparation.starts() = action().run().let { nextIntent()!!.start() }

    @Test fun reminderOnADate() = runTest {
        installClock()
        installCalendar()
        val dey = prepare(Command.Remind("خرید", null, 17, 0, Day.Jalali(15, 10)))
        assertEquals("رویداد تقویم «خرید»، هفت روز دیگر، سه‌شنبه، پانزدهم دی، ساعت پنج عصر", dey.action().summary)
        assertEquals("2027-01-05T17:00", dey.starts())
        val passed = prepare(Command.Remind("خرید", null, 17, 0, Day.Jalali(20, 7)))
        assertContains(passed.action().summary, "سه‌شنبه، بیستم مهر هزار و چهارصد و شش")
        assertEquals("2027-10-12T17:00", passed.starts())
        prepare(Command.Remind("خرید", day = Day.Jalali(1, 1))).action().run()
        assertEquals("2027-03-21T00:00", nextIntent()!!.also { assertTrue(it.allDay()) }.start(ZoneOffset.UTC))
        // Today and tomorrow are within the clock's reach.
        val today = prepare(Command.Remind("خرید", null, 22, 0, Day.Jalali(8, 10))).action()
        assertEquals("زنگ ساعت ده شب، امروز، سه‌شنبه، برای «خرید»", today.summary)
        assertContains(prepare(Command.Remind("خرید", null, 7, 0, Day.Jalali(8, 10))).failure(), "گذشته است")
    }

    @Test fun datesThatCannotBe() = runTest {
        installCalendar()
        assertContains(prepare(Command.Remind("خرید", day = Day.Jalali(30, 12))).failure(), "بیست و نه روز است")
        assertContains(prepare(Command.Remind("خرید", day = Day.Jalali(1, 1, 1405))).failure(), "گذشته است")
        // 16 Dey 1405 is a Wednesday.
        assertContains(prepare(Command.Remind("خرید", day = Day.Jalali(16, 10, weekday = 7))).failure(), "چهارشنبه، شانزدهم دی")
        prepare(Command.Remind("خرید", day = Day.Jalali(16, 10, weekday = 4))).action()
        assertNull(nextIntent())
    }

    @Test fun anAlarmForOneWeekdayDoesNotRepeat() = runTest {
        installClock()
        installCalendar()
        val saturday = Command.SetAlarm(7, 0, day = Day.Weekday(7))
        val far = prepare(saturday).action()
        assertTrue(far.needsConfirmation)
        assertEquals(
            "برنامهٔ ساعت زنگ را برای چهار روز دیگر نمی‌گذارد. به‌جایش رویداد تقویم «یادآوری» برای چهار روز دیگر، شنبه، " +
                "دوازدهم دی، ساعت هفت صبح باز شود؟ تقویم مثل ساعت زنگ نمی‌زند.",
            far.summary,
        )
        far.run()
        assertEquals("2027-01-02T07:00", nextIntent()!!.start())
        // Said on Friday evening the clock can do it.
        val near = prepare(saturday, "2027-01-01T20:00").action()
        assertEquals("زنگ ساعت هفت صبح، فردا، شنبه", near.summary)
        near.run()
        assertFalse(nextIntent()!!.hasExtra(AlarmClock.EXTRA_DAYS))
    }

    @Test fun todaysWeekdayIsTodayOrNextWeek() = runTest {
        installClock()
        installCalendar()
        val alarm = Command.SetAlarm(22, 0, day = Day.Weekday(3))
        val asked = prepare(alarm) as Preparation.Choose
        assertEquals("کدام سه‌شنبه؟", asked.prompt)
        assertEquals(listOf("امروز، سه‌شنبه", "سه‌شنبه، پانزدهم دی"), asked.options.map { it.label })
        assertEquals(listOf("همین هفته", "هفتهٔ بعد"), asked.options.map { it.detail })
        assertFalse(prepare(asked.options[0].command).action().needsConfirmation)
        // The date stays the same when the answer comes after midnight.
        assertEquals("2027-01-05T22:00", prepare(asked.options[1].command, "2026-12-30T00:05").starts())
        // Seven in the morning has passed, so only next week is left.
        assertEquals("2027-01-05T07:00", prepare(alarm.copy(hour = 7)).starts())
        assertNull(nextIntent())
    }

    @Test fun nextThursdayMayBeThisWeekOrNext() = runTest {
        installCalendar()
        val asked = prepare(Command.Remind("خرید", null, 9, 0, Day.Weekday(5, Week.NEXT))) as Preparation.Choose
        assertEquals(listOf("پس‌فردا، پنجشنبه", "پنجشنبه، هفدهم دی"), asked.options.map { it.label })
        assertEquals("2027-01-07T09:00", prepare(asked.options[1].command).starts())
        assertEquals("2027-01-02T09:00", prepare(Command.Remind("خرید", null, 9, 0, Day.Weekday(7, Week.NEXT))).starts())
    }

    @Test fun unclearAndIncompleteCommandsAreAsked() = runTest {
        installClock()
        installCalendar()
        val once = Command.SetAlarm(7, 0, dayOffset = 2)
        val daily = Command.SetAlarm(7, 0, days = (1..7).toSet(), dayOffset = 1)
        val asked = prepare(Command.Unclear("کدام؟", listOf(Option("یک بار", null, once), Option("هر روز", null, daily)))) as Preparation.Choose
        assertEquals("کدام؟", asked.prompt)
        assertEquals(listOf("پنجشنبه، دهم دی، ساعت هفت صبح", "ساعت هفت صبح"), asked.options.map { it.detail })
        assertEquals(listOf(once, daily), asked.options.map { it.command })
        val input = prepare(Command.Incomplete("چه ساعتی؟") { Command.SetAlarm(it.length, 0) }) as Preparation.NeedsInput
        assertEquals("چه ساعتی؟", input.prompt)
        assertEquals(Command.SetAlarm(3, 0), input.complete("abc"))
        assertNull(nextIntent())
    }

    @Test fun aDailyAlarmFromTomorrowDoesNotStartTodayUnasked() = runTest {
        installClock()
        val daily = Command.SetAlarm(7, 0, days = (1..7).toSet(), dayOffset = 1)
        val evening = prepare(daily).action()
        assertFalse(evening.needsConfirmation)
        assertEquals("زنگ ساعت هفت صبح، هر روز", evening.summary)
        val early = prepare(daily, "2026-12-29T05:00").action()
        assertTrue(early.needsConfirmation)
        assertContains(early.summary, "از امروز شروع می‌کند، نه از فردا")
        assertNull(nextIntent())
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
