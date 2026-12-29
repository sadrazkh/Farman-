package app.farman.nlu

/**
 * One word of the utterance. [norm] is the word as spoken, normalised; [key] is what rules compare. [start] and [end] point
 * into the original text so that message bodies can be copied unchanged.
 */
internal class Token(
    val start: Int,
    val end: Int,
    val norm: String,
    val key: String,
    /** Punctuation stands between this word and the one before it. */
    val afterBreak: Boolean,
    /** Attached to the previous word by ZWNJ. */
    val attached: Boolean = false,
    /** Present tense ("می‌زنی"), read as an imperative only for harmless commands. */
    val present: Boolean = false,
) {
    fun with(norm: String = this.norm, key: String = this.key, end: Int = this.end, present: Boolean = this.present) =
        Token(start, end, norm, key, afterBreak, attached, present)
}

internal object Tokenizer {
    private val CLOCK = PersianText.fold("ساعت")

    fun tokenize(text: String): List<Token> {
        var tokens = split(text)
        // The recogniser often writes "ساعت ساعت پنج".
        tokens = tokens.filterIndexed { i, t -> i == 0 || t.afterBreak || t.key != CLOCK || tokens[i - 1].key != CLOCK }
        tokens = joinPieces(tokens)
        tokens = tokens.flatMap(::splitJoined)
        tokens = markObjects(tokens)
        return verbs(tokens)
    }

    private fun split(text: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        var broken = false
        var attached = false
        while (i < text.length) {
            val c = text[i]
            val plus = c == '+' && text.getOrNull(i + 1)?.isDigit() == true
            if (!c.isLetterOrDigit() && !plus) {
                if (c == PersianText.ZWNJ) attached = true
                else if (!isMark(c)) {
                    attached = false
                    if (!c.isWhitespace() && c != '-' && c != '_') broken = true
                }
                i++
                continue
            }
            val start = i
            if (c.isDigit() || plus) {
                i++
                while (i < text.length && text[i].isDigit()) i++
                // 7:30 stays one word
                if (i + 2 < text.length && text[i] == ':' && text[i + 1].isDigit() && text[i + 2].isDigit()) i += 3
            } else {
                while (i < text.length && (text[i].isLetter() || isMark(text[i]))) i++
            }
            val raw = text.substring(start, i)
            val norm = if (':' in raw) PersianText.toAsciiDigits(raw) else PersianText.normalize(raw)
            if (norm.isEmpty()) continue
            out += Token(start, i, norm, if (':' in norm) norm else PersianText.fold(norm), broken && out.isNotEmpty(), attached)
            broken = false
            attached = false
        }
        return out
    }

    /** Diacritics and other marks that do not separate words. */
    private fun isMark(c: Char) = c == 'ـ' || c in '\u064B'..'\u065F' || c == '\u0670' || c == '\u200E' || c == '\u200F'

    private fun joinPieces(input: List<Token>): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        while (i < input.size) {
            val t = input[i]
            val phrase = longestPhrase(input, i)
            if (phrase != null) {
                val (size, key) = phrase
                val last = input[i + size - 1]
                val norm = input.subList(i, i + size).joinToString(" ") { it.norm }
                out += t.with(norm = norm, key = key, end = last.end)
                i += size
                continue
            }
            val next = input.getOrNull(i + 1)
            if ((t.key == "می" || t.key == "نمی") && next != null && !next.afterBreak) {
                out += t.with(norm = t.norm + " " + next.norm, key = t.key + next.key, end = next.end)
                i += 2
                continue
            }
            val prev = out.lastOrNull()
            if (prev != null && !t.afterBreak && !Numbers.isDigits(prev.key)) {
                if (t.attached && t.key == "ی") {
                    out[out.lastIndex] = prev.with(end = t.end)
                    i++
                    continue
                }
                if (t.key in Lexicon.suffixes && (t.attached || t.key.length > 1 && t.key !in LONE)) {
                    out[out.lastIndex] = prev.with(norm = prev.norm + " " + t.norm, key = prev.key + t.key, end = t.end)
                    i++
                    continue
                }
            }
            out += t
            i++
        }
        return out
    }

    /** Also words of their own; an ending only when ZWNJ attaches them. */
    private val LONE = Lexicon.w("ام ات ای ست شو")

    private fun longestPhrase(tokens: List<Token>, from: Int): Pair<Int, String>? {
        for (size in minOf(4, tokens.size - from) downTo 1) {
            if ((1 until size).any { tokens[from + it].afterBreak }) continue
            val key = Lexicon.phrases[List(size) { tokens[from + it].key }] ?: continue
            return size to key
        }
        return null
    }

    private fun splitJoined(t: Token): List<Token> {
        val parts = Lexicon.splits[t.key]
        if (parts != null) return parts.mapIndexed { i, k -> Token(t.start, t.end, k, k, t.afterBreak && i == 0) }
        val key = t.key
        val ending = OBJECT_ENDINGS.firstOrNull {
            val stem = key.dropLast(it.length)
            // "مامانش" is somebody else's mother, not "مامان"
            key.endsWith(it) && stem in Lexicon.takesObject && (stem !in Lexicon.kin || it == "رو" || it == "و")
        }
        if (ending != null && key !in Lexicon.takesObject) {
            val stem = key.dropLast(ending.length)
            val noun = t.with(norm = t.norm.replace(" ", "").dropLast(ending.length), key = stem)
            if (ending == "ش") return listOf(noun)
            return listOf(noun, Token(t.start, t.end, "رو", "رو", false))
        }
        if (key.length >= 5 && key !in Lexicon.known && key !in Lexicon.imperative && key[0] in 'ا'..'ی') {
            val close = Lexicon.fuzzy.firstOrNull { it[0] == key[0] && key.length <= it.length && distance(it, key) == 1 }
            if (close != null) return listOf(t.with(key = close))
        }
        return listOf(t)
    }

    private val OBJECT_ENDINGS = listOf("شو", "تو", "مو", "رو", "و", "ش")

    /** Recognisers often write the spoken object marker as "و": "کولر و روشن کن". */
    private fun markObjects(tokens: List<Token>): List<Token> = tokens.mapIndexed { i, t ->
        val prev = tokens.getOrNull(i - 1)
        val next = tokens.getOrNull(i + 1)
        if (t.key == "و" && prev != null && next != null && prev.key in Lexicon.takesObject &&
            (next.key in Lexicon.control || Lexicon.imperative[next.key] in STARTS_PREDICATE)
        ) t.with(key = "رو") else t
    }

    private val STARTS_PREDICATE = Lexicon.w("بگیر بذار ببند بزن")

    private fun verbs(tokens: List<Token>): List<Token> {
        var wanted = false
        return tokens.map { t ->
            if (t.key == WANT || t.key == WANT_FORMAL) wanted = true
            val request = Lexicon.imperative[t.key] ?: if (wanted) Lexicon.firstPerson[t.key] else null
            val present = Lexicon.present[t.key]
            when {
                request != null -> t.with(key = request)
                present != null -> t.with(key = present, present = true)
                else -> t
            }
        }
    }

    private val WANT = PersianText.fold("میخوام")
    private val WANT_FORMAL = PersianText.fold("میخواهم")
}
