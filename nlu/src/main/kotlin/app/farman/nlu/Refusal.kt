package app.farman.nlu

/** Recognises "به مریم زنگ نزن": a command turned down, as opposed to talk the parser does not understand. */
internal class Refusal(private val text: String, private val tokens: List<Token>) {
    fun isClear(): Boolean {
        val at = tokens.indexOfFirst { it.key in positive }
        if (at < 0) return declinesOffer()
        // "به رضا زنگ بزن به علی زنگ نزن" also asks for something that is not being done
        if (tokens.any { it.key in Lexicon.verbs }) return false
        val upToVerb = tokens.subList(0, at + 1)
        return isCommandWithout(tokens) || isCommandWithout(upToVerb) || isShortRefusal(upToVerb)
    }

    /** Whether [words] would be commands, all of them negated, if the negation were taken away. */
    private fun isCommandWithout(words: List<Token>): Boolean {
        val commands = Segmenter(text, words.map { t -> positive[t.key]?.let { t.with(key = it) } ?: t }).solve()
        return !commands.isNullOrEmpty() && commands.size <= words.count { it.key in positive }
    }

    /** "پیام نفرست", "به هیچکس زنگ نزن", "خاموشش نکن": no complete command even without the negation. */
    private fun isShortRefusal(words: List<Token>): Boolean {
        val keys = words.map { it.key }.filter { it !in Lexicon.filler && it !in Lexicon.objectMarker }
        if (keys.any { it in Lexicon.talk || it in UNCERTAIN }) return false
        return keys.getOrNull(keys.size - 2) in COMMAND_WORDS ||
            positive[keys.last()] == "بگو" && keys[0] in Lexicon.prepositions && keys.size <= 6
    }

    /** "نمی‌خواد کولر رو روشن کنی", "لازم نیست به علی زنگ بزنی" */
    private fun declinesOffer(): Boolean {
        val words = tokens.dropWhile { it.key in Lexicon.filler }
        val lead = when {
            words.firstOrNull()?.key in UNWANTED -> 1
            words.firstOrNull()?.key in NEEDED && words.getOrNull(1)?.key == "نیست" -> 2
            else -> return false
        }
        val rest = words.drop(lead).dropWhile { it.key == "که" }
            .map { t -> Lexicon.firstPerson[t.key]?.let { t.with(key = it) } ?: t }
        return Segmenter(text, rest).solve()?.size == 1
    }

    private companion object {
        val positive = Lexicon.negativeImperative
        val COMMAND_WORDS = Lexicon.w("زنگ تماس تلفن پیام پیامک عکس آلارم تایمر یادم یادآوری بیدار بیدارم خبرم صدام") +
            Lexicon.turnOn + Lexicon.turnOff
        val UNCERTAIN = Lexicon.w("چرا مگه اگه اگر وقتی کاش شاید یا که باید نباید چی کی")
        val UNWANTED = Lexicon.w("نمیخواد نمیخوام نمیخواهم نمیخوایم")
        val NEEDED = Lexicon.w("لازم نیازی احتیاجی")
    }
}
