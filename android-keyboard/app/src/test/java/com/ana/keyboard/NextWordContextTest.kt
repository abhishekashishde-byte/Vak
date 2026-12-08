package com.ana.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class NextWordContextTest {
    @Test fun longestLearnedContextInAnyEnabledLanguageBeatsGenericWords() {
        val words = NextWordContext.words("We talked yesterday. Ich komme morgen")
        val results = NextWordContext.rank(words, listOf("EN", "DE", "HIN"),
            learned = { key, language ->
                when (key to language) {
                    "ich komme morgen" to "DE" -> listOf("vorbei")
                    "komme morgen" to "DE" -> listOf("später", "vorbei")
                    else -> emptyList()
                }
            },
            phrase = { emptyList() },
            generic = { if (it == "EN") listOf("tomorrow") else emptyList() })
        assertEquals(listOf("vorbei", "später", "tomorrow"), results)
    }

    @Test fun contextDoesNotReuseThePreviousSentence() {
        assertEquals(emptyList<String>(), NextWordContext.words("What do you think? "))
        assertEquals(listOf("mujhe", "ghar", "jana"), NextWordContext.words("Good morning! Mujhe ghar jana"))
    }
}
