package com.ana.keyboard

import android.content.Context
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** Heavy multilingual dictionaries and gesture matching run outside the touch/UI thread. */
class LocalSuggestionEngine(
    private val context: Context,
    private val onResult: (word: String, suggestions: List<String>, looksLikeTypo: Boolean) -> Unit,
    private val onNextResult: (previous: String, suggestions: List<String>) -> Unit = { _, _ -> }
) {
    private val offline = OfflineFrequencyLexicon(context.applicationContext)
    private val worker = Executors.newSingleThreadExecutor()
    private val generation = AtomicLong()
    private val requests = AtomicLong()
    @Volatile private var badge = "EN"
    @Volatile private var active = emptyList<String>()
    @Volatile private var inferred = "EN"
    @Volatile private var personalWords = emptySet<String>()
    @Volatile private var learnedCorrections = emptyMap<String, Map<String, String>>()
    @Volatile private var known = emptyMap<String, Set<String>>()

    init { setLanguage(KeyboardPrefs.inputBadge(context)) }

    fun setLanguage(inputBadge: String) {
        val selected = inputBadge.ifBlank { "EN" }
        val enabled = KeyboardPrefs.enabledTypingBadges(context)
        if (badge == selected && active == enabled) return
        badge = selected
        active = enabled
        inferred = active.first()
        refreshUserData()
    }

    fun contextBadge(): String = inferred
    fun isKnownWord(word: String): Boolean = word.lowercase() in personalWords ||
        active.any { knows(word.lowercase(), it) }

    private fun knows(word: String, language: String): Boolean =
        word in known[language].orEmpty() || CoreLexicon.isKnownWord(word, language)

    fun refreshUserData() {
        val enabled = KeyboardPrefs.enabledTypingBadges(context)
        active = enabled
        personalWords = enabled.flatMap {
            KeyboardPrefs.personalDictionary(context, it) + KeyboardPrefs.sharedGlossaryTerms(context, it)
        }.map { it.lowercase() }.toSet()
        learnedCorrections = enabled.associateWith { language ->
            KeyboardPrefs.learnedCorrections(context, language).mapKeys { it.key.lowercase() }.mapValues { it.value.lowercase() }
        }
        val token = generation.incrementAndGet()
        worker.execute {
            val loaded = enabled.associateWith { offline.knownWords(it) }
            if (generation.get() == token) known = loaded
        }
    }

    /** Constant-time explicit slips only. Never scan dictionaries while committing Space. */
    fun fastResult(word: String): CoreLexicon.Result {
        val lower = word.trim().lowercase()
        if (lower in personalWords) return CoreLexicon.Result(emptyList(), false)
        learnedCorrections[inferred]?.get(lower)?.let { return CoreLexicon.Result(listOf(it), true) }
        val correction = if ("EN" in active) TypingCorrections.replacement(lower) else null
        return CoreLexicon.Result(listOfNotNull(correction), correction != null &&
            TypingQualityPolicy.allowAutomaticCorrection(inferred, word, true))
    }

    fun request(word: String, history: String = "") {
        val clean = word.trim()
        val token = requests.incrementAndGet()
        val version = generation.get()
        if (clean.length < 2) { onResult(clean, emptyList(), false); return }
        worker.execute {
            val order = TypingLanguagePolicy.languageOrder(history, active, ::knows)
            if (order.isNotEmpty()) inferred = order.first()
            val lower = clean.lowercase()
            val fast = fastResult(clean)
            val personalCompletions = personalWords.asSequence()
                .filter { it.length > lower.length && it.startsWith(lower) }
                .sortedWith(compareBy<String> { it.length }.thenBy { it }).take(2).toList()
            val result = when {
                lower in personalWords -> CoreLexicon.Result(emptyList(), false)
                fast.suggestions.isNotEmpty() -> fast
                personalCompletions.isNotEmpty() -> CoreLexicon.Result(personalCompletions, false)
                isKnownWord(lower) -> CoreLexicon.Result(emptyList(), false)
                else -> {
                    val candidates = order.flatMap { language ->
                        val options = offline.suggestions(clean, language) ?: CoreLexicon.suggestions(clean, language)
                        options.suggestions.mapIndexed { rank, option ->
                            TypingLanguagePolicy.Candidate(option, language, rank, options.highConfidenceTypo && rank == 0)
                        }
                    }
                    val merged = TypingLanguagePolicy.merge(lower, candidates, order)
                    merged.copy(highConfidenceTypo = TypingQualityPolicy.allowAutomaticCorrection(inferred, clean, merged.highConfidenceTypo))
                }
            }
            val continuation = when {
                result.suggestions.isNotEmpty() && !isKnownWord(lower) -> result.suggestions.firstOrNull()
                result.suggestions.isEmpty() && isKnownWord(lower) -> lower
                else -> null
            }
            val preceding = NextWordContext.words(history).dropLast(1).lastOrNull()
            val completion = continuation?.let { prefix ->
                order.firstNotNullOfOrNull { language ->
                    offline.completion(prefix, language, allowPlural = language != "EN" || preceding !in setOf("a", "an"))
                }
            }
            val choices = if (completion == null) result.suggestions else
                (result.suggestions.take(1) + completion + result.suggestions.drop(1)).distinct()
            if (requests.get() == token && generation.get() == version) onResult(clean, choices, result.highConfidenceTypo)
        }
    }

    fun requestNext(previous: String, history: String = previous) {
        val clean = previous.trim().lowercase()
        val token = requests.incrementAndGet()
        val version = generation.get()
        if (clean.length < 2) { onNextResult(clean, emptyList()); return }
        worker.execute {
            val order = TypingLanguagePolicy.languageOrder(history, active, ::knows)
            if (order.isNotEmpty()) inferred = order.first()
            val words = NextWordContext.words(history)
            val combined = NextWordContext.rank(
                words, order,
                learned = { key, language -> KeyboardPrefs.nextWordSuggestions(context, key, language, 3) },
                phrase = { language -> CoreLexicon.nextWordsContext(history, language, includeGeneric = false) },
                generic = { language -> CoreLexicon.nextWords(clean, language) }
            )
            if (requests.get() == token && generation.get() == version) onNextResult(clean, combined)
        }
    }

    fun learnTransition(previous: String, next: String) {
        val from = previous.trim().lowercase()
        val to = next.trim().lowercase()
        if (from.length < 2 || to.length < 2 || from == to) return
        worker.execute {
            if (!KeyboardPrefs.incognitoEnabled(context) && !KeyboardPrivacySession.protectedInput) {
                val order = TypingLanguagePolicy.languageOrder("$from $to", active, ::knows)
                KeyboardPrefs.learnNextWord(context, from, to, order.firstOrNull() ?: badge)
            }
        }
    }

    fun decodeGlideAsync(trace: AnaKeyboardView.GlideTrace, onDecoded: (String?) -> Unit) {
        val version = generation.get()
        val preferred = (listOf(inferred) + active).distinct()
        worker.execute {
            val candidates = preferred.mapIndexedNotNull { index, language ->
                val word = offline.decodeGlide(trace, language) ?: CoreLexicon.decodeGlide(trace.sequence, language)
                word?.let { it to (GlideShapeMatcher.score(trace, it) + index * 0.003) }
            } + personalWords.map { it to GlideShapeMatcher.score(trace, it) }
            val best = candidates.minByOrNull { it.second }
            val decoded = best?.takeIf { it.second <= 0.23 }?.first
            if (generation.get() == version) onDecoded(decoded)
        }
    }

    fun close() { worker.shutdownNow() }
}
