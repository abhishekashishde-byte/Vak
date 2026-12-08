package com.ana.keyboard

internal object NextWordContext {
    private val boundary = Regex("[.!?;:\\n\\r]")
    private val word = Regex("[\\p{L}]+(?:['’][\\p{L}]+)*")

    fun words(history: String): List<String> =
        word.findAll(history.substring((boundary.findAll(history).lastOrNull()?.range?.last ?: -1) + 1).lowercase())
            .map { it.value }.toList().takeLast(4)

    fun rank(
        words: List<String>,
        languages: List<String>,
        learned: (String, String) -> List<String>,
        phrase: (String) -> List<String>,
        generic: (String) -> List<String>
    ): List<String> {
        if (words.isEmpty()) return emptyList()
        val specific = (minOf(3, words.size) downTo 2).flatMap { size ->
            val key = words.takeLast(size).joinToString(" ")
            languages.flatMap { learned(key, it) }
        }
        val candidates = specific + languages.flatMap(phrase) +
            languages.flatMap { learned(words.last(), it) } + languages.flatMap(generic)
        return candidates.distinctBy { it.lowercase() }.take(3)
    }
}
