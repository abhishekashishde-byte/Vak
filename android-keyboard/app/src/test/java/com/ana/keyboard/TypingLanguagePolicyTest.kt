package com.ana.keyboard

import org.junit.Assert.*
import org.junit.Test

class TypingLanguagePolicyTest {
    @Test fun recentWordsChooseLanguageWithoutChangingLayout() {
        val active = listOf("EN", "DE", "HIN")
        val known: (String, String) -> Boolean = { word, badge -> CoreLexicon.isKnownWord(word, badge) }
        assertEquals("DE", TypingLanguagePolicy.languageOrder("vielen", active, known).first())
        assertEquals("HIN", TypingLanguagePolicy.languageOrder("kya", active, known).first())
        assertEquals("EN", TypingLanguagePolicy.languageOrder("how", active, known).first())
        assertEquals(listOf("DE"), TypingLanguagePolicy.active("EN", setOf("DE")))
    }

    @Test fun ambiguousCorrectionsRemainSuggestionsAndContextRanksThem() {
        val options = listOf(
            TypingLanguagePolicy.Candidate("dark", "EN", 0, true),
            TypingLanguagePolicy.Candidate("darf", "DE", 0, true))
        val result = TypingLanguagePolicy.merge("darm", options, listOf("DE", "EN"))
        assertEquals("darf", result.suggestions.first())
        assertFalse(result.highConfidenceTypo)
    }

    @Test fun commonSlipsAndApostrophesUseExplicitSafeCorrections() {
        assertEquals("the", TypingCorrections.replacement("teh"))
        assertEquals("don't", TypingCorrections.replacement("dont"))
        assertNull(TypingCorrections.replacement("mein"))
        assertNull(TypingCorrections.replacement("Arz"))
        assertNull(TypingCorrections.replacement("were"))
        assertNull(TypingCorrections.replacement("well"))
        assertEquals(1, TypingLanguagePolicy.distance("teh", "the"))
    }
}
