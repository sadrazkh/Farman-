package app.farman.nlu

/** [index] is the position in the list given to [NameMatcher.rank]; [score] is 1.0 for the same name. */
data class Match(val index: Int, val name: String, val score: Double)

/**
 * Finds which stored names (contacts, devices, apps) a spoken name may refer to.
 *
 * Rough meaning of the score: 1.0 same name; from 0.9 the same name spelled otherwise, in the other script, or without
 * its title; 0.8 to 0.9 the spoken part is a complete part of a longer name; below 0.8 a guess (beginning of a word,
 * one wrong letter). Names that contradict the query, such as another surname, are left out.
 */
class NameMatcher {
    fun rank(query: String, names: List<String>): List<Match> {
        val q = Name(query)
        if (q.words.isEmpty()) return emptyList()
        return names.mapIndexedNotNull { i, name ->
            val score = score(q, Name(name))
            if (score < MIN) null else Match(i, name, score)
        }.sortedByDescending { it.score } // stable: equal scores keep the given order
    }

    fun asRanker(): (query: String, names: List<String>) -> List<Pair<Int, Double>> =
        { query, names -> rank(query, names).map { it.index to it.score } }

    private class Name(text: String) {
        val plain = PersianText.normalize(text).lowercase()
        val folded = PersianText.fold(plain).split(' ').filter { it.isNotEmpty() && it !in PLURAL }
        /** Without titles, unless the name is nothing but a title ("دکتر"). */
        val words = folded.filter { it !in TITLES }.ifEmpty { folded }
        val joined = folded.joinToString("")
        val joinedWords = words.joinToString("")
    }

    private fun score(q: Name, n: Name): Double {
        if (n.words.isEmpty()) return 0.0
        if (q.plain == n.plain) return 1.0
        if (q.joined == n.joined) return 0.97
        if (q.joinedWords == n.joinedWords) return 0.95
        return maxOf(byWords(q.words, n.words), sameWord(q.joinedWords, n.joinedWords) - 0.02)
    }

    private fun byWords(q: List<String>, n: List<String>): Double {
        val free = n.toMutableList()
        var sum = 0.0
        var missing = 0
        for (word in q) {
            val best = free.maxByOrNull { sameWord(word, it) }
            val s = best?.let { sameWord(word, it) } ?: 0.0
            if (s < MIN_WORD) missing++ else {
                sum += s
                free.remove(best)
            }
        }
        val matched = q.size - missing
        if (matched == 0) return 0.0
        val average = sum / matched
        return when {
            missing == 0 -> average * (1 - 0.1 * minOf(free.size, 1) - 0.02 * minOf(maxOf(free.size - 1, 0), 3))
            free.isNotEmpty() -> 0.0 // each side has a word the other lacks: "علی رضایی" is not "علی محمدی"
            else -> average * 0.65 * matched / q.size + 0.2
        }
    }

    /** How likely two folded words are the same one, 0..1. */
    private fun sameWord(a: String, b: String): Double {
        if (a == b) return 1.0
        if (isPersian(a) != isPersian(b)) {
            if (SYNONYMS.any { a in it && b in it }) return 0.95
            return if (isPersian(a)) Translit.similarity(a, b) else Translit.similarity(b, a)
        }
        if (isPersian(a)) {
            if (withoutEnding(a) == b || withoutEnding(b) == a || withoutEnding(a) == withoutEnding(b)) return 0.95
            if (formal(a) == formal(b)) return 0.93
            // Recognisers mix up a final م and ن: "مرین" for "مریم"
            if (a.length == b.length && a.length >= 4 && a.dropLast(1) == b.dropLast(1) && a.last() in "من" && b.last() in "من") return 0.74
            val sa = withoutEnding(a)
            val sb = withoutEnding(b)
            if (SYNONYMS.any { (a in it || sa in it) && (b in it || sb in it) }) return 0.88
        }
        val shorter = minOf(a.length, b.length)
        if (shorter >= 3 && (a.startsWith(b) || b.startsWith(a))) return 0.78
        // Short names one letter apart are usually different people (حسن/حسین, احمد/حمید), and so are احمدی/محمدی.
        if (shorter >= 5 && a[0] == b[0]) {
            val d = distance(a, b)
            if (d == 1) return 0.76
            if (d == 2 && shorter >= 8) return 0.72
        }
        return 0.0
    }

    private companion object {
        const val MIN = 0.5
        const val MIN_WORD = 0.7

        fun words(s: String) = s.split(' ').map(PersianText::fold).toSet()
        val TITLES = words("آقا آقای اقای خانم خانوم خانمه دکتر مهندس استاد حاج حاجی حاجآقا سید جان جون عزیزم عزیز dr mr mrs ms eng")
        val PLURAL = words("ها های")
        val SYNONYMS = listOf(
            words("مامان مادر مامانی مامی mom mum maman mother mama"),
            words("بابا پدر بابایی باباجون dad baba father papa"),
            words("داداش برادر داداشی brother dadash"),
            words("آبجی خواهر sister abji"),
            words("خونه خانه منزل home"),
            words("عشقم همسرم همسر love"),
            words("تلویزیون تیوی tv"),
            words("چراغ لامپ light lamp"),
        )

        fun isPersian(word: String) = word.any { it in '\u0600'..'\u06FF' }

        /** "مامانم" to "مامان", "بابام" to "بابا", "چراغها" to "چراغ". */
        fun withoutEnding(w: String): String = when {
            w.length >= 5 && w.endsWith("ها") -> w.dropLast(2)
            w.length >= 5 && w.endsWith("مون") -> w.dropLast(3)
            w.length >= 4 && w.endsWith("م") -> w.dropLast(1)
            else -> w
        }

        /** Spoken vowels to written ones: خونه/خانه, میدون/میدان, حموم/حمام. */
        fun formal(w: String): String = if (w.length < 4) w else w.replace("ون", "ان").replace("وم", "ام")
    }
}

/** Levenshtein with adjacent transpositions counted as one. */
internal fun distance(a: String, b: String): Int {
    var before = IntArray(b.length + 1)
    var last = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val row = IntArray(b.length + 1)
        row[0] = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) row[j] = minOf(row[j], before[j - 2] + 1)
        }
        before = last
        last = row
    }
    return last[b.length]
}

/**
 * Compares a Persian word with a Latin one. Persian does not write short vowels, so the consonants must agree exactly and
 * the vowels between them only have to be compatible; that keeps حسن/Hassan apart from حسین/Hossein.
 */
internal object Translit {
    /** [gaps] has one entry before each consonant and one after the last. */
    private class Skeleton(val consonants: String, val gaps: List<String>)

    fun similarity(persian: String, latin: String): Double {
        val p = persian(persian)
        val l = latin(latin.lowercase())
        val candidates = if (l.consonants.endsWith("h") && l.gaps.last().isEmpty()) {
            // A final h is usually silent (Fatemeh, Sarah) but not always (Fattah).
            listOf(l, Skeleton(l.consonants.dropLast(1), l.gaps.dropLast(1)))
        } else {
            listOf(l)
        }
        return candidates.maxOf { compare(p, it) }
    }

    private fun compare(p: Skeleton, l: Skeleton): Double {
        if (p.consonants.isEmpty() || p.consonants != l.consonants) return 0.0
        if (p.gaps[0].isEmpty() != l.gaps[0].isEmpty()) return 0.0
        var penalties = 0
        for (i in 1 until p.gaps.size) {
            val written = p.gaps[i]
            val latin = l.gaps[i]
            val last = i == p.gaps.size - 1
            if (written.isEmpty()) {
                if (last && latin.isNotEmpty()) penalties += 2
                if (latin.any { it in "iy" } || "ee" in latin || "oo" in latin || "ou" in latin) penalties++
            } else {
                if ('a' in written && latin.none { it in "ao" }) penalties++
                if ('i' in written && latin.none { it in "iye" }) penalties++
                if ('u' in written && latin.none { it in "ouvw" }) penalties++
                if ('e' in written && latin.none { it in "ea" }) penalties++
            }
        }
        // One shared consonant is weak evidence, so then the vowels must fit perfectly.
        if (penalties > 0 && p.consonants.length == 1) return 0.0
        return (0.92 - 0.09 * penalties).coerceAtLeast(0.0)
    }

    private fun persian(word: String): Skeleton {
        val consonants = StringBuilder()
        val gaps = arrayListOf("")
        fun vowel(v: String) { gaps[gaps.size - 1] += v }
        word.forEachIndexed { i, c ->
            val consonant = when (c) {
                'ب' -> 'b'; 'پ' -> 'p'; 'ت' -> 't'; 'س' -> 's'; 'ج' -> 'j'; 'چ' -> 'c'; 'خ' -> 'x'; 'د' -> 'd'; 'ز' -> 'z'
                'ر' -> 'r'; 'ژ' -> 'j'; 'ش' -> 'S'; 'ق' -> 'q'; 'ف' -> 'f'; 'ک' -> 'k'; 'گ' -> 'g'; 'ل' -> 'l'; 'م' -> 'm'
                'ن' -> 'n'
                'ه' -> if (i == word.lastIndex && i > 0 && word[i - 1] !in "اوی") null.also { vowel("e") } else 'h'
                'و' -> if (i == 0) 'v' else null.also { vowel("u") }
                'ی' -> if (i == 0) 'y' else null.also { vowel("i") }
                'ا' -> null.also { vowel("a") }
                'ع' -> null.also { if (i == 0) vowel("a") }
                else -> c
            }
            if (consonant != null && consonants.lastOrNull() == consonant && gaps.last().isEmpty() && c == word[i - 1]) return@forEachIndexed
            if (consonant != null) {
                consonants.append(consonant)
                gaps += ""
            }
        }
        return Skeleton(consonants.toString(), gaps)
    }

    private fun latin(word: String): Skeleton {
        val consonants = StringBuilder()
        val gaps = arrayListOf("")
        var i = 0
        while (i < word.length) {
            val c = word[i]
            val next = word.getOrNull(i + 1)
            var step = 1
            val consonant: Char? = when {
                next == 'h' && c in "sckgzp" -> {
                    step = 2
                    when (c) { 's' -> 'S'; 'c' -> 'c'; 'k' -> 'x'; 'g' -> 'q'; 'z' -> 'j'; else -> 'f' }
                }
                c == 'c' -> if (next != null && next in "iye") 's' else 'k'
                c in "aeiou" -> null
                c in "vwy" -> if (i == 0) (if (c == 'y') 'y' else 'v') else null
                c in "'`" -> { i++; continue }
                else -> c
            }
            if (consonant == null) {
                gaps[gaps.size - 1] += c
            } else if (i == 0 || word[i - 1] != c || gaps.last().isNotEmpty()) { // doubled letters count once
                consonants.append(consonant)
                gaps += ""
            }
            i += step
        }
        return Skeleton(consonants.toString(), gaps)
    }
}
