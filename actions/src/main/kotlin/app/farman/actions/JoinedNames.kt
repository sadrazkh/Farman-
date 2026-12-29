package app.farman.actions

import app.farman.core.Command
import app.farman.core.Recipient

/**
 * Commands [from] until [until] were meant for several people, but the phone book holds one contact called [name]
 * ("علی و سارا"); [command] is for that contact. With [sure] false [people] are in the phone book too.
 */
data class JoinedContact(
    val from: Int,
    val until: Int,
    val name: String,
    val people: List<String>,
    val command: Command,
    val sure: Boolean,
)

private const val SAME_NAME = 0.95
private const val LONGER_NAME = 0.9
private const val FOUND = 0.8

/** [spoken] is the whole sentence: "به علی و به سارا" is two people whatever the phone book says. */
internal fun joinedContacts(
    commands: List<Command>,
    spoken: String,
    people: List<Person>,
    rank: NameRanker,
): List<JoinedContact> {
    val names = people.map { it.name }.distinct()
    val found = mutableListOf<JoinedContact>()
    var from = 0
    while (from < commands.size) {
        val joined = (sameRun(commands, from) downTo from + 2).firstNotNullOfOrNull { until ->
            val parts = commands.subList(from, until).map { (it.who as Recipient.Name).query }
            join(parts, spoken, names, rank)?.let { (name, sure) ->
                JoinedContact(from, until, name, parts, commands[from].to(Recipient.Name(name)), sure)
            }
        }
        if (joined != null) found += joined
        from = joined?.until ?: (from + 1)
    }
    return found
}

/** End of the commands from [from] that differ only in the name. */
private fun sameRun(commands: List<Command>, from: Int): Int {
    if (commands[from].who !is Recipient.Name) return from
    var end = from + 1
    while (end < commands.size) {
        val who = commands[end].who as? Recipient.Name ?: break
        if (commands[from].to(who) != commands[end]) break
        end++
    }
    return end
}

private fun join(parts: List<String>, spoken: String, names: List<String>, rank: NameRanker): Pair<String, Boolean>? {
    val whole = parts.joinToString(" و ")
    if (" $whole " !in " $spoken ") return null
    val (index, score) = rank(whole, names).maxByOrNull { it.second } ?: return null
    val name = names[index]
    // A longer name must hold the "و" as well: "علی سارا رضایی" is somebody else.
    if (score < SAME_NAME && (score < LONGER_NAME || " و " !in name)) return null
    val others = names - name
    val separate = parts.all { part -> rank(part, others).any { it.second >= FOUND } }
    return name to (score >= SAME_NAME && !separate)
}

private val Command.who: Recipient?
    get() = when (this) {
        is Command.Call -> who
        is Command.SendMessage -> who
        else -> null
    }

private fun Command.to(who: Recipient): Command = when (this) {
    is Command.Call -> copy(who = who)
    is Command.SendMessage -> copy(who = who)
    else -> this
}
