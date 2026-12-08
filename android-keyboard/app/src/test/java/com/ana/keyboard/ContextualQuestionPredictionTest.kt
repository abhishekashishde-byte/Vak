package com.ana.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class ContextualQuestionPredictionTest {
    @Test fun englishQuestionSuggestionsChangeWithThePhrase() {
        assertEquals(listOf("do", "is", "are"), CoreLexicon.nextWordsContext("What", "EN"))
        assertEquals(listOf("you", "we", "they"), CoreLexicon.nextWordsContext("What do", "EN"))
        assertEquals(listOf("want", "think", "have"), CoreLexicon.nextWordsContext("What do you", "EN"))
        assertEquals(listOf("want", "think", "have"), CoreLexicon.nextWordsContext("What do you ", "EN"))
    }
}
