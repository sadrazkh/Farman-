package app.farman.speech

import org.json.JSONArray

/** The text of one session, kept up to date from TinyASR's events (their form is documented in tinyasr.h). */
internal class Transcript {
    private class Word(val text: String, val join: Boolean)

    private val committed = mutableListOf<Word>()
    private var pending = emptyList<Word>()

    /** Committed words, then those that may still change. */
    val text: String get() = join(committed + pending)

    /** Punctuation alone is not speech. */
    val isEmpty: Boolean get() = (committed + pending).none { w -> w.text.any(Char::isLetterOrDigit) }

    /**
     * Takes the events of one push. True when they end the speaker's turn: TinyASR then commits everything it has. A
     * commit that leaves words open is only a sentence end inside running speech.
     */
    fun apply(events: String): Boolean {
        val list = JSONArray(events)
        var commits = false
        for (i in 0 until list.length()) {
            val event = list.getJSONObject(i)
            when (event.getString("type")) {
                "commit" -> {
                    committed += words(event.getJSONArray("words"))
                    commits = true
                }
                "replace" -> {
                    committed.clear()
                    committed += words(event.getJSONArray("words"))
                }
                "partial" -> pending = words(event.getJSONArray("open")) + words(event.getJSONArray("tail"))
            }
        }
        return commits && pending.isEmpty()
    }

    private fun words(list: JSONArray): List<Word> = List(list.length()) {
        val word = list.getJSONObject(it)
        Word(word.getString("text"), word.optBoolean("join"))
    }

    private fun join(words: List<Word>) = buildString {
        for (w in words) {
            if (isNotEmpty() && !w.join) append(' ')
            append(w.text)
        }
    }.trim()
}
