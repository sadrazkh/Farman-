package app.farman.speech

import org.json.JSONArray

/** The text of one session, kept up to date from TinyASR's events (their form is documented in tinyasr.h). */
internal class Transcript {
    private val committed = mutableListOf<Word>()
    private var pending = emptyList<Word>()

    /** Committed words, then those that may still change. */
    val words: List<Word> get() = committed + pending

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
        Word(word.getString("text"), word.optDouble("start", 0.0).toFloat(), word.optBoolean("join"))
    }
}

/** The words as text; empty if there is only punctuation, which is not speech. */
internal fun List<Word>.joined(): String = if (none { w -> w.text.any(Char::isLetterOrDigit) }) "" else buildString {
    for (w in this@joined) {
        if (isNotEmpty() && !w.join) append(' ')
        append(w.text)
    }
}.trim()
