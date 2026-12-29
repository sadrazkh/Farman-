package app.farman.actions

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import app.farman.core.ActionResult
import app.farman.core.Command
import app.farman.core.Day
import app.farman.core.LevelChange
import app.farman.core.MediaAction
import app.farman.core.Option
import app.farman.core.Preparation
import app.farman.core.Question
import app.farman.core.SettingsPage
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Calendar
import kotlin.math.roundToInt

/** Everything that stays on the phone: clock, lamp, levels, media, maps, web, settings, questions. */
internal class DeviceActions(private val context: Context, private val now: () -> ZonedDateTime) {
    private val screens = Screens(context)

    fun alarm(command: Command.SetAlarm): Preparation {
        if (command.hour !in 0..23 || command.minute !in 0..59) {
            return Preparation.Failed("این ساعت درست نیست؛ ساعت زنگ را دوباره بگویید.")
        }
        val at = LocalTime.of(command.hour, command.minute)
        val current = now()
        val days = command.days.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet()
        if (days.isNotEmpty()) return weeklyAlarm(current, at, days, command.label, command.dayOffset ?: 0)

        val rings = nextRing(current, at)
        val named = when (val found = findDay(current, command.dayOffset, command.day, at)) {
            is DayFound.On -> found.date
            is DayFound.Not -> return Preparation.Failed(found.message)
            is DayFound.OneOf -> return whichDay(current, found.dates) { command.copy(dayOffset = null, day = it) }
        }
        val meant = named ?: rings
        if (meant < rings) return Preparation.Failed(PAST)
        if (meant > rings) return calendarInsteadOfAlarm(current, meant, at, command.label)
        return clockAlarm(current, meant, at, command.label, command.day != null) ?: Preparation.Failed(NO_CLOCK)
    }

    private sealed interface DayFound {
        /** Null when no day was named. */
        class On(val date: LocalDate?) : DayFound
        class OneOf(val dates: List<LocalDate>) : DayFound
        class Not(val message: String) : DayFound
    }

    private fun findDay(current: ZonedDateTime, offset: Int?, day: Day?, at: LocalTime?): DayFound {
        val today = current.toLocalDate()
        if (day == null) return DayFound.On(offset?.let { today.plusDays(it.toLong()) })
        return when (day) {
            is Day.Weekday -> {
                val dates = Days.weekday(day, today, todayIsOver = at != null && nextRing(current, at) > today)
                dates.singleOrNull()?.let(DayFound::On) ?: DayFound.OneOf(dates)
            }
            is Day.Jalali -> {
                val year = day.year ?: Days.nextYear(day, today)
                val date = JalaliDate(year, day.month, day.day).toLocalDate()
                    ?: return DayFound.Not("اسفند ${PersianText.number(year)} بیست و نه روز است؛ روز را دوباره بگویید.")
                val name = PersianText.date(date)
                when {
                    date < today -> DayFound.Not("$name گذشته است؛ روز را دوباره بگویید.")
                    day.weekday != null && Days.calendarNumber(date) != day.weekday ->
                        DayFound.Not("روز هفته و تاریخ با هم نمی‌خوانند: $name. دوباره بگویید.")
                    else -> DayFound.On(date)
                }
            }
        }
    }

    /** The options hold a full date, so that they still mean the same after midnight. */
    private fun whichDay(current: ZonedDateTime, dates: List<LocalDate>, command: (Day) -> Command): Preparation {
        val nextWeek = Days.startOfNextWeek(current.toLocalDate())
        val options = dates.map {
            val offset = ChronoUnit.DAYS.between(current.toLocalDate(), it)
            val jalali = JalaliDate.from(it)
            val label =
                if (offset <= 2) "${dayName(current, it)}، ${PersianText.weekday(it)}"
                else "${PersianText.weekday(it)}، ${PersianText.dayAndMonth(it)}"
            Option(label, if (it < nextWeek) "همین هفته" else "هفتهٔ بعد", command(Day.Jalali(jalali.day, jalali.month, jalali.year)))
        }
        return Preparation.Choose("کدام ${PersianText.weekday(dates[0])}؟", options)
    }

    /** Day and time of an alarm or reminder, to tell the readings of an unclear sentence apart. */
    fun describe(command: Command): String? {
        val current = now()
        fun text(hour: Int?, minute: Int?, offset: Int?, day: Day?): String? {
            val at = if (hour in 0..23) LocalTime.of(hour!!, minute?.takeIf { it in 0..59 } ?: 0) else null
            val date = (findDay(current, offset, day, at) as? DayFound.On)?.date
            return listOfNotNull(
                date?.let { PersianText.weekday(it) + "، " + PersianText.dayAndMonth(it) },
                at?.let { "ساعت ${PersianText.time(it.hour, it.minute)}" },
            ).joinToString("، ").ifEmpty { null }
        }
        return when (command) {
            is Command.SetAlarm ->
                if (command.days.isEmpty()) text(command.hour, command.minute, command.dayOffset, command.day)
                else listOfNotNull(
                    PersianText.weekdays(command.days).takeIf { command.days.size < 7 }, text(command.hour, command.minute, null, null),
                ).joinToString("، ")
            is Command.Remind -> text(command.hour, command.minute, command.dayOffset, command.day)
            else -> null
        }
    }

    /** [from] is the first day it should ring, counted from today; clock apps start at once. */
    private fun weeklyAlarm(current: ZonedDateTime, at: LocalTime, days: Set<Int>, label: String?, from: Int): Preparation {
        val intent = alarmIntent(at, label).putExtra(AlarmClock.EXTRA_DAYS, ArrayList(days.sorted()))
        if (!screens.canOpen(intent)) return Preparation.Failed(NO_CLOCK)
        val time = PersianText.time(at.hour, at.minute)
        val summary = listOfNotNull("زنگ ساعت $time", PersianText.weekdays(days), label?.let { "برای «$it»" }).joinToString("، ")
        val today = current.toLocalDate()
        val first = generateSequence(nextRing(current, at)) { it.plusDays(1) }.first { Days.calendarNumber(it) in days }
        val early = first < today.plusDays(from.toLong())
        val warning =
            if (early) "برنامهٔ ساعت این زنگ را از ${dayName(current, first)} شروع می‌کند، نه از ${dayName(current, today.plusDays(from.toLong()))}. "
            else ""
        return ready(warning + summary + if (early) "؛ گذاشته شود؟" else "", needsConfirmation = early) {
            if (screens.open(intent)) done("زنگ ساعت $time به برنامهٔ ساعت سپرده شد.") else failed(NO_CLOCK)
        }
    }

    /** A one-time alarm that rings on [day], which must be the day of [nextRing]. Null without a clock app. */
    private fun clockAlarm(
        current: ZonedDateTime, day: LocalDate, at: LocalTime, label: String?, withWeekday: Boolean,
    ): Preparation? {
        val intent = alarmIntent(at, label)
        if (!screens.canOpen(intent)) return null
        val time = PersianText.time(at.hour, at.minute)
        val weekday = PersianText.weekday(day).takeIf { withWeekday }
        val summary = listOfNotNull("زنگ ساعت $time", dayName(current, day), weekday, label?.let { "برای «$it»" })
        return ready(summary.joinToString("، ")) {
            val ranAt = now()
            when {
                nextRing(ranAt, at) != day -> failed("همین حالا از این ساعت گذشت و زنگی گذاشته نشد؛ دوباره بگویید.")
                screens.open(intent) -> done("زنگ ساعت $time ${dayName(ranAt, day)} به برنامهٔ ساعت سپرده شد.")
                else -> failed(NO_CLOCK)
            }
        }
    }

    private fun alarmIntent(at: LocalTime, label: String?): Intent {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, at.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, at.minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        label?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
        return intent
    }

    /**
     * Clock apps take no date: a one-time alarm rings at the next occurrence of its time. Compared as instants, the
     * way clock apps do it, because a time can be skipped or come twice when daylight saving changes.
     */
    private fun nextRing(current: ZonedDateTime, at: LocalTime): LocalDate {
        val today = current.toLocalDate()
        val ring = today.atTime(at).atZone(current.zone).withLaterOffsetAtOverlap()
        return if (ring.toInstant() > current.toInstant()) today else today.plusDays(1)
    }

    /** The user asked to be woken, so a calendar entry is only opened after a yes. */
    private fun calendarInsteadOfAlarm(
        current: ZonedDateTime, day: LocalDate, at: LocalTime, label: String?,
    ): Preparation {
        val tomorrow = day == current.toLocalDate().plusDays(1)
        val dayName = dayName(current, day)
        val problem =
            if (tomorrow) "برنامهٔ ساعت این زنگ را برای امروز می‌گذارد، نه فردا."
            else "برنامهٔ ساعت زنگ را برای $dayName نمی‌گذارد."
        val title = label ?: "یادآوری"
        val event = eventIntent(title, day, at, current.zone)
        if (!screens.canOpen(event)) {
            return Preparation.Failed(
                if (tomorrow) "$problem امروز بعد از این ساعت دوباره بگویید."
                else "$problem یک روز قبل، بعد از همین ساعت، بگویید «فردا».",
            )
        }
        // Shortly after midnight "tomorrow" often means the coming morning.
        val hint =
            if (tomorrow && current.hour < 4) " اگر منظورتان همین امروز است، بگویید «نه» و دستور را با «امروز» بگویید."
            else ""
        val time = PersianText.time(at.hour, at.minute)
        val question = "به‌جایش رویداد تقویم «$title» برای ${fullDay(current, day)}، ساعت $time باز شود؟"
        return ready("$problem $question تقویم مثل ساعت زنگ نمی‌زند.$hint", needsConfirmation = true) {
            openEvent(event)
        }
    }

    fun remind(command: Command.Remind): Preparation {
        val text = command.text.trim()
        if (text.isEmpty()) {
            return Preparation.NeedsInput("چه چیزی را یادتان بیندازم؟") { command.copy(text = it) }
        }
        val hour = command.hour
        val minute = command.minute ?: 0
        if ((hour != null && hour !in 0..23) || minute !in 0..59) {
            return Preparation.Failed("این ساعت درست نیست؛ ساعت یادآوری را دوباره بگویید.")
        }
        val current = now()
        val at = hour?.let { LocalTime.of(it, minute) }
        val rings = at?.let { nextRing(current, it) }
        val named = when (val found = findDay(current, command.dayOffset, command.day, at)) {
            is DayFound.On -> found.date
            is DayFound.Not -> return Preparation.Failed(found.message)
            is DayFound.OneOf -> return whichDay(current, found.dates) { command.copy(dayOffset = null, day = it) }
        }
        val day = named ?: rings
        if (day != null && day < (rings ?: current.toLocalDate())) return Preparation.Failed(PAST)
        if (at != null && day != null && day == rings) {
            clockAlarm(current, day, at, text, command.day != null)?.let { return it }
        }

        val event = eventIntent(text, day, at, current.zone)
        if (!screens.canOpen(event)) {
            return Preparation.Failed(
                if (day != null && day == rings) NO_CLOCK
                else "برای این یادآوری، برنامهٔ تقویم لازم است که روی گوشی نیست؛ یکی نصب کنید.",
            )
        }
        val summary = listOfNotNull(
            "رویداد تقویم «$text»",
            day?.let { fullDay(current, it) },
            at?.let { "ساعت ${PersianText.time(it.hour, it.minute)}" } ?: "تمام روز".takeIf { day != null },
        ).joinToString("، ")
        return ready(summary) { openEvent(event, dayMissing = day == null) }
    }

    /** The calendar's screen for a new event; the user saves it there. Without [day] the user also picks the time. */
    private fun eventIntent(title: String, day: LocalDate?, at: LocalTime?, zone: ZoneId): Intent {
        // With the type given, Android need not ask the calendar provider, which may be hidden from this app.
        val intent = Intent(Intent.ACTION_INSERT)
            .setDataAndType(CalendarContract.Events.CONTENT_URI, "vnd.android.cursor.dir/event")
            .putExtra(CalendarContract.Events.TITLE, title)
        if (day == null) return intent
        // All-day events run from midnight to midnight in UTC, whatever the phone's time zone.
        val start = if (at == null) day.atStartOfDay(ZoneOffset.UTC) else day.atTime(at).atZone(zone)
        val end = if (at == null) start.plusDays(1) else start.plusMinutes(EVENT_MINUTES)
        return intent
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.toInstant().toEpochMilli())
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end.toInstant().toEpochMilli())
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, at == null)
    }

    private fun openEvent(event: Intent, dayMissing: Boolean = false): ActionResult {
        if (!screens.open(event)) return failed("تقویم باز نشد و یادآوری ثبت نشد.")
        val todo = if (dayMissing) "روز و ساعت را انتخاب کنید و دکمهٔ ذخیره را بزنید" else "خودتان دکمهٔ ذخیره را بزنید"
        return done("تقویم باز شد؛ $todo. تقویم مثل ساعت زنگ نمی‌زند.")
    }

    private fun dayName(current: ZonedDateTime, day: LocalDate): String =
        when (val offset = ChronoUnit.DAYS.between(current.toLocalDate(), day).toInt()) {
            0 -> "امروز"
            1 -> "فردا"
            2 -> "پس‌فردا"
            else -> "${PersianText.number(offset)} روز دیگر"
        }

    /** "فردا، چهارشنبه"; further away with the date, "شش روز دیگر، دوشنبه، چهاردهم دی". */
    private fun fullDay(current: ZonedDateTime, day: LocalDate): String {
        val near = "${dayName(current, day)}، ${PersianText.weekday(day)}"
        if (day <= current.toLocalDate().plusDays(2)) return near
        val year = JalaliDate.from(day).year.takeIf { it != JalaliDate.from(current.toLocalDate()).year }
        return listOfNotNull("$near، ${PersianText.dayAndMonth(day)}", year?.let(PersianText::number)).joinToString(" ")
    }

    fun timer(command: Command.SetTimer): Preparation {
        if (command.seconds !in 1..SECONDS_IN_DAY) {
            return Preparation.Failed("زمان‌سنج باید بین یک ثانیه و یک روز باشد.")
        }
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, command.seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        command.label?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
        if (!screens.canOpen(intent)) return Preparation.Failed(NO_CLOCK)

        val length = PersianText.duration(command.seconds)
        return ready("زمان‌سنج $length" + command.label?.let { "، برای «$it»" }.orEmpty()) {
            if (screens.open(intent)) done("زمان‌سنج $length به برنامهٔ ساعت سپرده شد.") else failed(NO_CLOCK)
        }
    }

    fun showAlarms(): Preparation {
        val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS)
        if (!screens.canOpen(intent)) return Preparation.Failed(NO_CLOCK)
        return ready("باز کردن فهرست زنگ‌ها") {
            if (screens.open(intent)) done("فهرست زنگ‌ها باز شد.") else failed(NO_CLOCK)
        }
    }

    fun flashlight(command: Command.Flashlight): Preparation {
        val cameras = context.getSystemService(CameraManager::class.java)
        val camera = cameras?.let(::cameraWithFlash) ?: return Preparation.Failed("این گوشی چراغ‌قوه ندارد.")
        val verb = if (command.on) "روشن" else "خاموش"
        return ready("$verb کردن چراغ‌قوه") {
            try {
                cameras.setTorchMode(camera, command.on)
                done("چراغ‌قوه $verb شد.")
            } catch (_: CameraAccessException) {
                failed("چراغ‌قوه $verb نشد؛ شاید برنامهٔ دیگری از دوربین استفاده می‌کند.")
            }
        }
    }

    private fun cameraWithFlash(cameras: CameraManager): String? = try {
        cameras.cameraIdList
            .map { it to cameras.getCameraCharacteristics(it) }
            .filter { it.second.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            .sortedByDescending {
                it.second.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
            .firstOrNull()?.first
    } catch (_: CameraAccessException) {
        null
    }

    fun volume(command: Command.Volume): Preparation = ready("تغییر صدا") {
        val audio = context.getSystemService(AudioManager::class.java)
        try {
            changeVolume(audio, command.change)
        } catch (_: SecurityException) {
            failed("حالت «مزاحم نشوید» روشن است و نمی‌گذارد صدا عوض شود؛ اول آن را خاموش کنید.")
        }
    }

    private fun changeVolume(audio: AudioManager, change: LevelChange): ActionResult {
        if (audio.isVolumeFixed) return failed("صدای این دستگاه از داخل برنامه عوض نمی‌شود.")
        val stream = AudioManager.STREAM_MUSIC
        if (change == LevelChange.Mute) {
            audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            return done("صدا قطع شد.")
        }
        if (audio.isStreamMute(stream)) audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
        if (change == LevelChange.Unmute) return done("صدا وصل شد.")

        val min = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) audio.getStreamMinVolume(stream) else 0
        val max = audio.getStreamMaxVolume(stream)
        val old = (audio.getStreamVolume(stream) - min).toDouble() / (max - min)
        var level = min + (newLevel(old, change, step = 0.15) * (max - min)).roundToInt()
        if (change is LevelChange.Percent && change.value > 0) level = level.coerceAtLeast(min + 1)
        audio.setStreamVolume(stream, level, AudioManager.FLAG_SHOW_UI)
        // The phone may refuse without an error, for example above the safe headphone level.
        val actual = (audio.getStreamVolume(stream) - min) * 100.0 / (max - min)
        return done("صدا روی ${PersianText.number(actual.roundToInt())} درصد است.")
    }

    fun brightness(command: Command.Brightness): Preparation {
        if (!Settings.System.canWrite(context)) {
            return ready("باز کردن صفحهٔ اجازهٔ تغییر روشنایی") {
                val grant = Intent(
                    Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", context.packageName, null),
                )
                screens.open(grant, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS))
                failed("برای تغییر روشنایی، اجازهٔ «تغییر تنظیمات سیستم» را به فرمان بدهید و دوباره بگویید.")
            }
        }
        return ready("تغییر روشنایی صفحه") {
            val resolver = context.contentResolver
            val old = Brightness.toSlider(
                Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, Brightness.MAX / 2),
            )
            val new = newLevel(old, command.change, step = 0.2)
            Settings.System.putInt(
                resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
            if (Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, Brightness.toSetting(new))) {
                done("روشنایی روی ${PersianText.number((new * 100).roundToInt())} درصد است.")
            } else {
                failed("روشنایی عوض نشد.")
            }
        }
    }

    fun media(command: Command.Media): Preparation {
        val (key, what) = when (command.action) {
            MediaAction.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY to "پخش"
            MediaAction.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE to "توقف پخش"
            MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT to "آهنگ بعدی"
            MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS to "آهنگ قبلی"
        }
        return ready(what) {
            val audio = context.getSystemService(AudioManager::class.java)
            val time = SystemClock.uptimeMillis()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                audio.dispatchMediaKeyEvent(KeyEvent(time, time, action, key, 0))
            }
            done("دستور «$what» به برنامهٔ پخش فرستاده شد.")
        }
    }

    fun navigate(command: Command.Navigate): Preparation {
        val place = command.destination.trim()
        if (place.isEmpty()) return Preparation.NeedsInput("کجا می‌خواهید بروید؟") { Command.Navigate(it) }
        val query = Uri.encode(place)
        return ready("مسیریابی به $place") {
            when {
                screens.open(view("google.navigation:q=$query")) -> done("مسیر $place در نقشه باز شد.")
                screens.open(
                    view("geo:0,0?q=$query"),
                    view("https://www.google.com/maps/search/?api=1&query=$query"),
                ) -> done("$place روی نقشه باز شد؛ مسیریابی را از همان‌جا شروع کنید.")
                else -> failed("برنامهٔ نقشه پیدا نشد؛ نشان یا بلد را نصب کنید.")
            }
        }
    }

    fun search(command: Command.WebSearch): Preparation {
        val query = command.query.trim()
        if (query.isEmpty()) return Preparation.NeedsInput("چه چیزی را جست‌وجو کنم؟") { Command.WebSearch(it) }
        return ready("جست‌وجوی «$query» در وب") {
            val opened = screens.open(
                view("https://www.google.com/search?q=${Uri.encode(query)}"),
                Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query),
            )
            if (opened) done("نتیجهٔ جست‌وجو باز شد.") else failed("مرورگری روی این گوشی پیدا نشد.")
        }
    }

    private fun view(uri: String) = Intent(Intent.ACTION_VIEW, Uri.parse(uri))

    fun settings(command: Command.OpenSettings): Preparation {
        val panels = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        // Android does not let apps switch these, only show where the switch is.
        val (name, actions, hasSwitch) = when (command.page) {
            SettingsPage.WIFI -> Page(
                "وای‌فای", listOfNotNull(Settings.Panel.ACTION_WIFI.takeIf { panels }, Settings.ACTION_WIFI_SETTINGS),
            )
            SettingsPage.MOBILE_DATA -> Page(
                "اینترنت همراه",
                listOfNotNull(
                    Settings.Panel.ACTION_INTERNET_CONNECTIVITY.takeIf { panels },
                    Settings.ACTION_DATA_ROAMING_SETTINGS,
                    Settings.ACTION_WIRELESS_SETTINGS,
                ),
            )
            SettingsPage.BLUETOOTH -> Page("بلوتوث", listOf(Settings.ACTION_BLUETOOTH_SETTINGS))
            // Not in the public API, but present on nearly all phones; the next one is the fallback.
            SettingsPage.HOTSPOT -> Page(
                "هات‌اسپات", listOf("android.settings.TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS),
            )
            SettingsPage.LOCATION -> Page("موقعیت مکانی", listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            SettingsPage.AIRPLANE -> Page("حالت هواپیما", listOf(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
            SettingsPage.BATTERY -> Page(
                "باتری", listOf(Intent.ACTION_POWER_USAGE_SUMMARY, Settings.ACTION_BATTERY_SAVER_SETTINGS), false,
            )
            SettingsPage.DISPLAY -> Page("صفحهٔ نمایش", listOf(Settings.ACTION_DISPLAY_SETTINGS), false)
            SettingsPage.SOUND -> Page("صدا", listOf(Settings.ACTION_SOUND_SETTINGS), false)
            SettingsPage.MAIN -> Page("گوشی", emptyList(), false)
        }
        return ready("باز کردن تنظیمات $name") {
            val intents = (actions + Settings.ACTION_SETTINGS).map(::Intent)
            when {
                !screens.open(*intents.toTypedArray()) -> failed("تنظیمات $name باز نشد.")
                hasSwitch -> done("تنظیمات $name باز شد؛ خودتان آن را روشن یا خاموش کنید.")
                else -> done("تنظیمات $name باز شد.")
            }
        }
    }

    private data class Page(val name: String, val actions: List<String>, val hasSwitch: Boolean = true)

    fun takePhoto(): Preparation = ready("باز کردن دوربین") {
        if (screens.open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) {
            done("دوربین باز شد؛ دکمهٔ عکس را بزنید.")
        } else {
            failed("برنامهٔ دوربین پیدا نشد.")
        }
    }

    fun answer(command: Command.Ask): Preparation = when (command.question) {
        Question.TIME -> ready("گفتن ساعت") {
            val time = now()
            done("ساعت ${PersianText.time(time.hour, time.minute)} است.")
        }
        Question.DATE -> ready("گفتن تاریخ") { done("امروز ${PersianText.date(now().toLocalDate())} است.") }
        Question.BATTERY -> ready("گفتن شارژ باتری") { battery() }
    }

    private fun battery(): ActionResult {
        val state = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = state?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = state?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level < 0 || scale <= 0) return failed("میزان شارژ باتری معلوم نیست.")
        val percent = PersianText.number(level * 100 / scale)
        return done(
            when (state?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
                BatteryManager.BATTERY_STATUS_FULL -> "باتری پر است."
                BatteryManager.BATTERY_STATUS_CHARGING -> "باتری $percent درصد دارد و در حال شارژ است."
                else -> "باتری $percent درصد شارژ دارد."
            },
        )
    }

    private companion object {
        const val SECONDS_IN_DAY = 86_400
        const val EVENT_MINUTES = 30L
        const val PAST = "این ساعت امروز گذشته است؛ برای فردا بگویید «فردا»."
        const val NO_CLOCK = "برنامهٔ ساعتی که این کار را انجام دهد روی گوشی نیست."
    }
}
