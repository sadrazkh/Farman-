package app.farman.nlu

import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.Channel
import app.farman.core.Command
import app.farman.core.LevelChange
import app.farman.core.MediaAction
import app.farman.core.Question
import app.farman.core.Recipient
import app.farman.core.SettingsPage

/**
 * One row of an utterance table. An empty [expected] list means "exactly one Unknown carrying the text"; [negated] is the
 * flag it must have, null when the row is not about that.
 */
data class Case(val text: String, val expected: List<Command>, val negated: Boolean? = null)

infix fun String.gives(command: Command) = Case(this, listOf(command))
infix fun String.gives(commands: List<Command>) = Case(this, commands)
fun unknown(vararg texts: String) = texts.map { Case(it, emptyList()) }
fun negated(vararg texts: String) = texts.map { Case(it, emptyList(), negated = true) }
fun notNegated(vararg texts: String) = texts.map { Case(it, emptyList(), negated = false) }
fun same(command: Command, vararg texts: String) = texts.map { Case(it, listOf(command)) }

fun call(name: String) = Command.Call(Recipient.Name(name))
fun dial(digits: String) = Command.Call(Recipient.Number(digits))
fun sms(name: String, body: String? = null) = Command.SendMessage(Recipient.Name(name), body)
fun whatsapp(name: String, body: String? = null) = Command.SendMessage(Recipient.Name(name), body, Channel.WHATSAPP)
fun telegram(name: String, body: String? = null) = Command.SendMessage(Recipient.Name(name), body, Channel.TELEGRAM)

fun ac(
    power: Boolean? = null,
    temp: Int? = null,
    delta: Int? = null,
    mode: AcMode? = null,
    fan: AcFan? = null,
    swing: Boolean? = null,
    room: String? = null,
) = Command.AirConditioner(power, temp, delta, mode, fan, swing, room)

fun dev(name: String, on: Boolean, room: String? = null) = Command.Device(name, on, room)
fun alarm(h: Int, m: Int, vararg days: Int, label: String? = null, dayOffset: Int? = null) =
    Command.SetAlarm(h, m, label, days.toSet(), dayOffset)
fun remind(text: String, dayOffset: Int? = null, h: Int? = null, m: Int? = if (h == null) null else 0) =
    Command.Remind(text, dayOffset, h, m)
fun timer(seconds: Int, label: String? = null) = Command.SetTimer(seconds, label)
fun app(name: String) = Command.OpenApp(name)
fun torch(on: Boolean) = Command.Flashlight(on)
fun vol(c: LevelChange) = Command.Volume(c)
fun bright(c: LevelChange) = Command.Brightness(c)
fun media(a: MediaAction) = Command.Media(a)
fun nav(d: String) = Command.Navigate(d)
fun search(q: String) = Command.WebSearch(q)
fun settings(p: SettingsPage) = Command.OpenSettings(p)
fun ask(q: Question) = Command.Ask(q)

/** Returns a description of every row the parser gets wrong. */
fun failures(cases: List<Case>): List<String> {
    val parser = PersianCommandParser()
    return cases.mapNotNull { case ->
        val got = parser.parse(case.text).commands
        val flag = case.negated ?: (got.firstOrNull() as? Command.Unknown)?.negated ?: false
        val want = case.expected.ifEmpty { listOf(Command.Unknown(case.text.trim(), flag)) }
        if (got == want) null else "«${case.text}»\n    want $want\n    got  $got"
    }
}
