package com.ana.keyboard

import org.junit.Assert.*
import org.junit.Test

class WordDeletePolicyTest {
    @Test fun wordsIncludeTrailingSpacesAndPunctuation() {
        assertEquals(7, WordDeletePolicy.selectionLength("hello world  ", 1))
        assertEquals(13, WordDeletePolicy.selectionLength("hello world  ", 2))
        assertEquals(6, WordDeletePolicy.selectionLength("Hello,world!", 1))
        assertEquals(0, WordDeletePolicy.selectionLength("hello world", 0))
    }

    @Test fun apostrophesAndUnicodeAreNotSplit() {
        val words = listOf("don't", "München", "e\u0301clair", "नमस्ते", "🙂", "👨‍👩‍👦")
        words.forEach { word -> assertEquals(word, word.length, WordDeletePolicy.selectionLength("Hi $word", 1)) }
    }

    @Test fun excessiveSwipesStopAtTheAvailableText() {
        assertEquals(5, WordDeletePolicy.selectionLength("a b c", 400))
        assertEquals(0, WordDeletePolicy.selectionLength("", 10))
    }
}
