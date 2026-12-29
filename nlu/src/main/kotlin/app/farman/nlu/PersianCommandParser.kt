package app.farman.nlu

import app.farman.core.Command
import app.farman.core.CommandParser
import app.farman.core.Option
import app.farman.core.Parsed

/**
 * Rule based parser for spoken Persian commands. Stateless, deterministic and safe to share between threads.
 *
 * The utterance is cut into segments at "و", "بعد", punctuation and after verbs; every segment must be explained by one
 * rule down to its last word, otherwise the whole utterance is [Command.Unknown]. That is what keeps negations,
 * conditions ("اگه علی اومد…"), postponed requests ("فردا به علی زنگ بزن") and ordinary talk from being carried out.
 */
class PersianCommandParser : CommandParser {
    override fun parse(text: String): Parsed {
        val tokens = Tokenizer.tokenize(text)
        val commands = Segmenter(text, tokens).solve().orEmpty()
        return Parsed(
            commands.ifEmpty { listOf(Command.Unknown(text.trim(), negated = Refusal(text, tokens).isClear())) },
            PersianText.normalize(text),
        )
    }
}

/** Finds the cut of the utterance into the fewest, longest segments that the rules understand completely. */
internal class Segmenter(private val text: String, private val tokens: List<Token>) {
    private val solved = arrayOfNulls<Solution>(tokens.size + 1)

    private class Solution(val pieces: List<Piece>?)

    /** The commands in the words from [start] to [end]; [remindOf] as in [Rules]. */
    private class Piece(val start: Int, val end: Int, val commands: List<Command>, val remindOf: ((String) -> Command?)?)

    fun solve(): List<Command>? = solve(0)?.let(::askAboutSecondHalf)?.let(::mergeAirConditioner)

    /** All commands from word [from] to the end, or null if any part is not understood. */
    private fun solve(from: Int): List<Piece>? {
        var start = from
        if (from > 0) while (start < tokens.size && tokens[start].key in Lexicon.connector) start++
        if (start >= tokens.size) return if (start == from) emptyList() else null
        solved[start]?.let { return it.pieces }
        solved[start] = Solution(null)
        var result: List<Piece>? = null
        for (end in tokens.size downTo start + 1) {
            if (end < tokens.size && !canCut(end)) continue
            val first = segment(start, end) ?: continue
            val rest = solve(end) ?: continue
            result = listOf(first) + rest
            break
        }
        solved[start] = Solution(result)
        return result
    }

    /**
     * "یادم بنداز قرص بخورم و کولر رو خاموش کن": now, or is that something to be reminded of too? What cannot be the text of
     * a reminder ("ساعت چنده"), what is said to be for now and what stands apart without "و" is a command of its own.
     */
    private fun askAboutSecondHalf(pieces: List<Piece>): List<Command>? {
        val out = ArrayList<Command>()
        var i = 0
        while (i < pieces.size) {
            val piece = pieces[i++]
            out += piece.commands
            val remindOf = piece.remindOf ?: continue
            val from = i
            while (i < pieces.size && mayBeReminder(pieces[i], first = i == from)) i++
            if (i == from) continue
            val now = mergeAirConditioner(pieces.subList(from, i).flatMap { it.commands }).singleOrNull() ?: return null
            val first = tokens[pieces[from].start]
            val spoken = PersianText.normalizeLetters(text.substring(first.start, tokens[pieces[i - 1].end - 1].end)).trim()
            out += Command.Unclear(
                "«$spoken» همین حالا انجام شود یا آن را هم یادتان بیندازم؟",
                listOf(
                    Option("همین حالا", "الان انجام شود", now),
                    Option("بعداً یادم بنداز", "جزو یادآوری", remindOf(spoken) ?: return null),
                ),
            )
        }
        return out
    }

    private fun mayBeReminder(piece: Piece, first: Boolean): Boolean {
        if (first && tokens[piece.start - 1].key != "و") return false
        if ((piece.start until piece.end).any { tokens[it].key in NOW } || piece.commands.isEmpty()) return false
        return piece.commands.none {
            it is Command.SetAlarm || it is Command.SetTimer || it is Command.Remind || it is Command.Ask ||
                it is Command.ShowAlarms || it is Command.Unclear || it is Command.Incomplete
        }
    }

    private fun canCut(at: Int): Boolean {
        val next = tokens[at]
        val prev = tokens[at - 1].key
        return next.afterBreak || next.key in Lexicon.connector || prev in Lexicon.verbs ||
            prev in Lexicon.complaint || next.key in Lexicon.complaint || next.key in Lexicon.complaintExtra ||
            prev in Lexicon.filler || prev in Lexicon.questionEnd
    }

    private fun segment(start: Int, end: Int): Piece? {
        val words = tokens.subList(start, end)
        // "گرممه، کولر رو روشن کن": the reason is allowed but means nothing by itself
        if (words.any { it.key in Lexicon.complaint } &&
            words.all { it.key in Lexicon.complaint || it.key in Lexicon.complaintExtra }
        ) return Piece(start, end, emptyList(), null)
        if (words.all { it.key in Lexicon.filler }) return Piece(start, end, emptyList(), null)
        val following = tokens.subList(end, tokens.size)
        val rules = Rules(text, words, first = start == 0, last = end == tokens.size, following) { commandFollows(start + it, end) }
        return rules.match()?.let { Piece(start, end, it, rules.remindOf) }
    }

    /** Whether a complete command starts after a conjunction somewhere from [from] on; keeps free text from hiding it. */
    private fun commandFollows(from: Int, end: Int): Boolean {
        for (i in from + 1 until end) {
            val cut = tokens[i].afterBreak || tokens[i].key in Lexicon.connector
            if (cut && solve(i).orEmpty().any { it.commands.isNotEmpty() }) return true
        }
        return false
    }

    /** "کولر رو روشن کن و بذار رو ۲۲" is one state for the unit, not two. */
    private fun mergeAirConditioner(commands: List<Command>): List<Command> {
        val out = ArrayList<Command>()
        for (c in commands) {
            val last = out.lastOrNull()
            val merged = if (c is Command.AirConditioner && last is Command.AirConditioner) merge(last, c) else null
            if (merged != null) out[out.lastIndex] = merged else out += c
        }
        return out
    }

    private companion object {
        val NOW = Lexicon.w("الان حالا فورا فوری همینالان")
    }

    private fun merge(a: Command.AirConditioner, b: Command.AirConditioner): Command.AirConditioner? {
        if (a.power == false || b.power == false) return null
        if (b.room != null && b.room != a.room) return null
        fun clash(x: Any?, y: Any?) = x != null && y != null
        if (clash(a.power, b.power) || clash(a.mode, b.mode) || clash(a.fan, b.fan) || clash(a.swing, b.swing)) return null
        if (clash(a.temperature ?: a.temperatureDelta, b.temperature ?: b.temperatureDelta)) return null
        return Command.AirConditioner(
            a.power ?: b.power, a.temperature ?: b.temperature, a.temperatureDelta ?: b.temperatureDelta,
            a.mode ?: b.mode, a.fan ?: b.fan, a.swing ?: b.swing, a.room,
        )
    }
}
