package com.ana.keyboard

import org.junit.Assert.*
import org.junit.Test

class VoiceLanguageTest {
    @Test fun speechLanguageHasItsOwnValidatedDefaultAndHindiModel() {
        assertEquals("en-IN", VoiceLanguage.valid(""))
        assertEquals("hi-IN", VoiceLanguage.valid("HI-in"))
        assertEquals("de-DE", VoiceLanguage.valid("de-DE"))
        assertEquals("en-IN", VoiceLanguage.valid("https://example.com"))
    }
    @Test fun installedModelRequiresRequestedDialectRatherThanGuessingFromLanguagePrefix() {
        assertTrue(VoiceLanguage.installed("en-IN", listOf("en_IN")))
        assertFalse(VoiceLanguage.installed("en-IN", listOf("en-US", "en")))
        assertFalse(VoiceLanguage.installed("hi-IN", listOf("en-IN")))
    }
}
