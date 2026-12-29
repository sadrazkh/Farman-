package app.farman.core

/** What the user asked for, independent of how it is carried out. */
sealed interface Command {
    data class Call(val who: Recipient) : Command

    /** [body] is null when the user named a person but not a text; the assistant then asks for it. */
    data class SendMessage(
        val who: Recipient,
        val body: String?,
        val channel: Channel = Channel.SMS,
    ) : Command

    /**
     * [days] uses java.util.Calendar day numbers (SUNDAY = 1) and repeats every week; empty means once. [dayOffset] or
     * [day], never both, is set when the user named the day of a one-time alarm; [dayOffset] is 0 today, 1 tomorrow and so
     * on. With [days], [dayOffset] is the first day the alarm should ring ("از فردا هر روز").
     */
    data class SetAlarm(
        val hour: Int,
        val minute: Int,
        val label: String? = null,
        val days: Set<Int> = emptySet(),
        val dayOffset: Int? = null,
        val day: Day? = null,
    ) : Command

    data class SetTimer(val seconds: Int, val label: String? = null) : Command

    /**
     * "یادم بنداز فردا ساعت ۵ به علی زنگ بزنم". [text] is what to be reminded of, as spoken. [dayOffset] counts days
     * from today and [day] is any other day; both null means the day was not named. [hour] and [minute] are both null when no time was said.
     */
    data class Remind(
        val text: String,
        val dayOffset: Int? = null,
        val hour: Int? = null,
        val minute: Int? = null,
        val day: Day? = null,
    ) : Command

    /** Opens the clock app's list of alarms, where they can be changed or turned off. */
    data object ShowAlarms : Command
    data class OpenApp(val name: String) : Command
    data class Flashlight(val on: Boolean) : Command
    data class Volume(val change: LevelChange) : Command
    data class Brightness(val change: LevelChange) : Command
    data class Media(val action: MediaAction) : Command
    data class Navigate(val destination: String) : Command
    data class WebSearch(val query: String) : Command
    data class OpenSettings(val page: SettingsPage) : Command
    data object TakePhoto : Command
    data class Ask(val question: Question) : Command

    /** Only the fields the user mentioned are non-null. [power] null with a temperature means "adjust while on". */
    data class AirConditioner(
        val power: Boolean? = null,
        val temperature: Int? = null,
        val temperatureDelta: Int? = null,
        val mode: AcMode? = null,
        val fan: AcFan? = null,
        val swing: Boolean? = null,
        val room: String? = null,
    ) : Command

    /** Any other switchable device: lamp, socket, fan, TV, water pump. [name] is as spoken, without the verb. */
    data class Device(val name: String, val on: Boolean, val room: String? = null) : Command

    /** The sentence has more than one honest reading. Nothing happens before the user has picked one of [options]. */
    data class Unclear(val prompt: String, val options: List<Option>) : Command

    /** Something is missing, such as the hour. [complete] takes the user's answer and may well ask again. */
    data class Incomplete(val prompt: String, val complete: (String) -> Command) : Command

    /** [negated]: the user said not to do something ("به مریم زنگ نزن"), so nothing is done on purpose. */
    data class Unknown(val text: String, val negated: Boolean = false) : Command
}

/** A day that takes today's date and a calendar to work out. */
sealed interface Day {
    /** [weekday] is a java.util.Calendar number. */
    data class Weekday(val weekday: Int, val week: Week = Week.COMING) : Day

    /** A date of the Iranian calendar; without [year] the next one to come. [weekday], if said as well, must agree. */
    data class Jalali(val day: Int, val month: Int, val year: Int? = null, val weekday: Int? = null) : Day
}

enum class Week {
    /** "شنبه" */
    COMING,

    /** "شنبهٔ بعد": the coming one or the one in next week, which are not always the same. */
    NEXT,

    /** "شنبهٔ هفتهٔ بعد"; weeks start on Saturday. */
    NEXT_WEEK,
}

sealed interface Recipient {
    /** As spoken, normalised, without the Persian "به" / "با" / "رو". */
    data class Name(val query: String) : Recipient

    /** ASCII digits, optional leading +. */
    data class Number(val digits: String) : Recipient
}

enum class Channel { SMS, WHATSAPP, TELEGRAM }

sealed interface LevelChange {
    data object Up : LevelChange
    data object Down : LevelChange
    data object Mute : LevelChange
    data object Unmute : LevelChange
    data object Max : LevelChange
    data object Min : LevelChange
    data class Percent(val value: Int) : LevelChange
}

enum class MediaAction { PLAY, PAUSE, NEXT, PREVIOUS }
enum class SettingsPage { WIFI, BLUETOOTH, MOBILE_DATA, HOTSPOT, LOCATION, AIRPLANE, BATTERY, DISPLAY, SOUND, MAIN }
enum class Question { TIME, DATE, BATTERY }

enum class AcMode { AUTO, COOL, HEAT, DRY, FAN }
enum class AcFan { AUTO, LOW, MEDIUM, HIGH }

/** One utterance may hold several commands, in the order spoken. Never empty; not understood = one [Command.Unknown]. */
data class Parsed(val commands: List<Command>, val normalizedText: String)

interface CommandParser {
    fun parse(text: String): Parsed
}
