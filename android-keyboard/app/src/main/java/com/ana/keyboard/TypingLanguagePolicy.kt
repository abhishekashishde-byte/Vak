package com.ana.keyboard

/** Local, word-level language scoring. Layout selection does not force the sentence language. */
object TypingLanguagePolicy {
    val supported = listOf("EN", "DE", "HIN")
    data class Candidate(val word: String, val badge: String, val rank: Int, val confident: Boolean)

    fun active(primary: String, enabled: Set<String>): List<String> {
        val valid = supported.filter { it in enabled }.ifEmpty { listOf(primary.takeIf { it in supported } ?: "EN") }
        return (listOf(primary).filter { it in valid } + valid).distinct()
    }

    fun languageOrder(history: String, active: List<String>, known: (String, String) -> Boolean): List<String> {
        val words = Regex("[\\p{L}']+").findAll(history.lowercase()).map { it.value }.toList().takeLast(6)
        for (word in words.asReversed()) {
            val strong = active.filter { CoreLexicon.isKnownWord(word, it) }
            if (strong.size == 1) return strong + active.filterNot { it == strong.first() }
            val matches = active.filter { known(word, it) }
            if (matches.size == 1) return matches + active.filterNot { it == matches.first() }
        }
        return active
    }

    fun merge(typed: String, candidates: List<Candidate>, order: List<String>, max: Int = 5): CoreLexicon.Result {
        val ranked = candidates.filter { it.word != typed }.sortedWith(
            compareBy<Candidate> { distance(typed, it.word) }
                .thenBy { it.rank * 0.3 + order.indexOf(it.badge).coerceAtLeast(0) * 0.6 }
        ).distinctBy { it.word.lowercase() }
        val top = ranked.firstOrNull()
        val second = ranked.getOrNull(1)
        val unambiguous = top != null && (second == null || distance(typed, top.word) < distance(typed, second.word))
        return CoreLexicon.Result(ranked.take(max).map { it.word }, top?.confident == true && unambiguous)
    }

    fun distance(a: String, b: String): Int {
        var previousPrevious = IntArray(b.length + 1)
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1,
                    previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    current[j] = minOf(current[j], previousPrevious[j - 2] + 1)
                }
            }
            previousPrevious = previous
            previous = current
        }
        return previous[b.length]
    }
}
