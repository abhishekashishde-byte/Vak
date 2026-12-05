package com.ana.keyboard

import android.speech.SpeechRecognizer

object VoiceDictationPolicy {
    private val word = Regex("""[\p{L}\p{M}\p{N}]+""")

    fun bestText(finalText: String?, partialText: String?): String {
        val final = finalText.orEmpty().trim()
        val partial = partialText.orEmpty().trim()
        if (final.isBlank()) return partial
        val confirmed = word.findAll(final.lowercase(java.util.Locale.ROOT)).map { it.value }.toList()
        val preview = word.findAll(partial.lowercase(java.util.Locale.ROOT)).map { it.value }.toList()
        if (confirmed.size < 3 || preview.size - confirmed.size < 2) return final

        // Keep a fuller preview only when the final appears to have dropped words,
        // rather than corrected or replaced them. Never concatenate hypotheses.
        var matched = 0
        for (token in preview) {
            if (matched < confirmed.size && token == confirmed[matched]) matched++
        }
        return if (matched == confirmed.size) partial else final
    }

    fun shouldRecycleRecognizer(error: Int): Boolean = error in setOf(
        SpeechRecognizer.ERROR_CLIENT,
        SpeechRecognizer.ERROR_SERVER,
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT
    )

    fun shouldFallbackFromOnDevice(error: Int): Boolean = shouldRecycleRecognizer(error)
}
