package com.ana.keyboard

/** Speech is deliberately independent of the keyboard layout and translation target. */
object VoiceLanguage {
    val choices = linkedMapOf(
        "en-IN" to "English (India)", "en-GB" to "English (UK)",
        "en-US" to "English (US)", "de-DE" to "German", "hi-IN" to "Hindi"
    )
    fun valid(tag: String): String = choices.keys.firstOrNull { it.equals(tag, true) } ?: "en-IN"
    fun label(tag: String): String = choices.getValue(valid(tag))
    fun installed(requested: String, languages: List<String>): Boolean =
        languages.any { it.replace('_', '-').equals(requested, true) }
}
