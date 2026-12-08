package com.ana.keyboard

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MultilingualTypingInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun englishGermanAndHinglishPredictionsWorkWithoutLayoutSwitches() {
        KeyboardPrefs.setInputLanguage(context, "English")
        listOf("EN", "DE", "HIN").forEach { KeyboardPrefs.setTypingLanguageEnabled(context, it, true) }
        val sink = AtomicReference<(String, List<String>) -> Unit>({ _, _ -> })
        val engine = LocalSuggestionEngine(context, { _, _, _ -> }, { previous, words -> sink.get()(previous, words) })
        try {
            engine.setLanguage("EN")
            fun next(word: String): List<String> {
                val latch = CountDownLatch(1); var result = emptyList<String>()
                sink.set { previous, choices -> if (previous == word) { result = choices; latch.countDown() } }
                engine.requestNext(word, word)
                assertTrue("Prediction timed out for $word", latch.await(20, TimeUnit.SECONDS))
                return result
            }
            assertEquals("Dank", next("vielen").first())
            assertEquals("hai", next("kya").first())
            assertEquals("are", next("how").first())
            assertEquals("English", KeyboardPrefs.inputLanguage(context))
        } finally { engine.close() }
    }

    @Test fun mixedLanguageWordsAndNamesArePreservedWhileExplicitSlipsAreCorrected() {
        KeyboardPrefs.preparePrivateStorage(context)
        val ready = CountDownLatch(1)
        SecurePreferences.runAfterInitialization { ready.countDown() }
        assertTrue(ready.await(20, TimeUnit.SECONDS))
        KeyboardPrefs.addPersonalWord(context, "Arz", "EN", false)
        KeyboardPrefs.learnCorrection(context, "hallo", "hello", "EN", false)
        val sink = AtomicReference<(String, List<String>, Boolean) -> Unit>({ _, _, _ -> })
        val engine = LocalSuggestionEngine(context, { word, choices, auto -> sink.get()(word, choices, auto) })
        try {
            engine.setLanguage("EN")
            fun result(word: String, history: String = ""): Pair<List<String>, Boolean> {
                val latch = CountDownLatch(1); var result = emptyList<String>() to false
                sink.set { input, choices, auto -> if (input == word) { result = choices to auto; latch.countDown() } }
                engine.request(word, history)
                assertTrue("Correction timed out for $word", latch.await(20, TimeUnit.SECONDS))
                return result
            }
            assertTrue(result("hallo", "vielen hallo").first.isEmpty())
            assertTrue(result("kya").first.isEmpty())
            assertTrue(result("Arz").first.isEmpty())
            assertEquals("don't", result("dont").first.first())
            assertEquals("the", result("teh").first.first())
        } finally {
            engine.close()
            KeyboardPrefs.removePersonalWord(context, "Arz", "EN", false)
            KeyboardPrefs.removeLearnedCorrection(context, "hallo", "EN", false)
        }
    }

    @Test fun offlineCompletionsUseTheWordFamilyInSingularContext() {
        val lexicon = OfflineFrequencyLexicon(context)
        val completion = lexicon.completion("option", "EN", allowPlural = false)
        assertEquals("optional", completion)
    }

    @Test fun glideCandidatesUseActualGeometryAcrossEnabledLanguages() {
        val engine = LocalSuggestionEngine(context, { _, _, _ -> })
        try {
            engine.setLanguage("EN")
            val centers = buildMap {
                listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEachIndexed { row, letters ->
                    letters.forEachIndexed { column, letter ->
                        put(letter, AnaKeyboardView.GlidePoint((column + 0.5f + row * 0.3f) / 10f, (row + 1f) / 4f))
                    }
                }
            }
            for (word in listOf("hello", "haus")) {
                val trace = AnaKeyboardView.GlideTrace(word.replace("ll", "l"), word.map { centers.getValue(it) }, centers)
                val latch = CountDownLatch(1); var decoded: String? = null
                engine.decodeGlideAsync(trace) { decoded = it; latch.countDown() }
                assertTrue("Glide decoder timed out", latch.await(20, TimeUnit.SECONDS))
                assertEquals(word, decoded)
            }
        } finally { engine.close() }
    }
}
