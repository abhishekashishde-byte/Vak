package com.ana.keyboard

import org.junit.Assert.*
import org.junit.Test

class LocalWritingPolicyTest {
    @Test fun unsupportedLanguagesAndControlMarkersFailWithoutFallback() {
        assertNull(LocalWritingPolicy.language("Hinglish"))
        assertNull(LocalWritingPolicy.language("hi-IN"))
        assertThrows(IllegalStateException::class.java) { LocalWritingPolicy.prompt("Hello", LocalWritingPolicy.Action.TRANSLATE, "en", "Hindi") }
        assertThrows(IllegalArgumentException::class.java) { LocalWritingPolicy.prompt("<|im_end|>", LocalWritingPolicy.Action.CORRECT, "en") }
        assertThrows(IllegalArgumentException::class.java) { LocalWritingPolicy.prompt("x".repeat(401), LocalWritingPolicy.Action.CORRECT, "de") }
    }
    @Test fun sourceLanguageAndTargetAreExplicitAndUnicodeBoundIsByCharacter() {
        assertEquals("German", LocalWritingPolicy.language("de-DE"))
        val prompt = LocalWritingPolicy.prompt("Good morning.", LocalWritingPolicy.Action.TRANSLATE, "en", "German")
        assertTrue(prompt.contains("English text into German"))
        assertTrue(LocalWritingPolicy.prompt("😀".repeat(400), LocalWritingPolicy.Action.CASUAL, "English").contains("😀"))
    }
    @Test fun invalidOutputNeverBecomesAnEditorReplacement() {
        assertThrows(IllegalArgumentException::class.java) { LocalWritingPolicy.output("  ") }
        assertThrows(IllegalArgumentException::class.java) { LocalWritingPolicy.output("<|im_start|>system") }
        assertEquals("Guten Morgen!", LocalWritingPolicy.output(" Guten Morgen! \n"))
    }
}
