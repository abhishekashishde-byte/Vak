package com.ana.keyboard
import org.junit.Assert.*
import org.junit.Test

class EmojiCatalogTest {
    @Test fun searchesAllCategoriesAndThreeLanguageKeywords() {
        assertTrue(EmojiCatalog.search("hund", "Faces", emptyList()).contains("🐶"))
        assertTrue(EmojiCatalog.search("chai", "Recent", emptyList()).contains("☕"))
        assertTrue(EmojiCatalog.search("happy", "Nature", emptyList()).contains("😀"))
        assertTrue(EmojiCatalog.search("", "Food", emptyList()).contains("🍚"))
        assertTrue(EmojiCatalog.search("", "Recent", listOf("👍🏽", "😀", "invalid")).contains("👍🏽"))
    }
    @Test fun skinTonesAndCatalogAreConsistent() {
        assertEquals(6, EmojiCatalog.variants(EmojiCatalog.entries.first { it.glyph == "👍" }).size)
        assertTrue(EmojiCatalog.known("✌🏽"))
        assertEquals(EmojiCatalog.entries.size, EmojiCatalog.entries.map { it.glyph }.distinct().size)
        assertTrue(EmojiCatalog.entries.size > 200)
    }
}
