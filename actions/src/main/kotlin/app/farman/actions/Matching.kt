package app.farman.actions

internal typealias NameRanker = (query: String, names: List<String>) -> List<Pair<Int, Double>>

/** One number of one person. [name] is null for a number that is not in the contacts. */
internal data class Target(val name: String?, val number: String, val kind: String? = null) {
    val display: String
        get() = PhoneNumbers.display(number).let { if (name == null) it else "$name، $it" }
}

/** [targets] is empty when nobody fits. [weak] means the best name differs noticeably from what was said. */
internal data class Match(val targets: List<Target>, val weak: Boolean)

private const val EXACT = 0.999
private const val WEAK_BELOW = 0.8

/** Wide enough that a contact stored in Latin letters still competes with one stored in Persian. */
private const val ABOUT_EQUAL = 0.12

/** The best match and those too close to it to decide without asking. An exact match only competes with others. */
internal fun List<Pair<Int, Double>>.contenders(): List<Pair<Int, Double>> {
    val best = maxOfOrNull { it.second } ?: return emptyList()
    val limit = if (best >= EXACT) EXACT else best - ABOUT_EQUAL
    return filter { it.second >= limit }.sortedByDescending { it.second }
}

internal fun matchPeople(query: String, people: List<Person>, forMessage: Boolean, rank: NameRanker): Match {
    val contenders = rank(query, people.map { it.name }).contenders()
    val targets = contenders.flatMap { (index, _) ->
        val person = people[index]
        val mobiles = person.phones.filter { it.mobile }
        val phones = if (forMessage && mobiles.isNotEmpty()) mobiles else person.phones
        phones.map { Target(person.name, it.number, it.kind) }
    }
    return Match(
        // The same person is often stored twice, on the phone and in an account.
        targets = targets.distinctBy { PhoneNumbers.key(it.number) },
        weak = contenders.isNotEmpty() && contenders.first().second < WEAK_BELOW,
    )
}

/** Several people may share a home number; naming only one of them could mislead. */
internal fun nameOf(number: String, people: List<Person>): String? {
    val key = PhoneNumbers.key(number)
    return people.filter { person -> person.phones.any { PhoneNumbers.key(it.number) == key } }
        .map { it.name }.distinct().take(2).joinToString(" یا ").ifEmpty { null }
}
