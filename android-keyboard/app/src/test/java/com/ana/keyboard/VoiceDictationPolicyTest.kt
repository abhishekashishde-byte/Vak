package com.ana.keyboard

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceDictationPolicyTest {
    @Test fun finalResultWins() {
        assertEquals("final words", VoiceDictationPolicy.bestText(" final words ", "partial words"))
    }

    @Test fun partialResultIsKeptWhenFinalIsEmpty() {
        assertEquals("partial words", VoiceDictationPolicy.bestText("", " partial words "))
    }

    @Test fun truncatedFinalKeepsFullerMatchingPreview() {
        val preview = "hi mujhe ghar jana hai kal and mujhe aisa lagta hai ki hame 10 baje nikalna chahiye"
        assertEquals(preview, VoiceDictationPolicy.bestText("mujhe jana kal mujhe lagta 10 baje", preview))
    }

    @Test fun correctedNumberInFinalTakesPrecedence() {
        assertEquals("We leave at eleven", VoiceDictationPolicy.bestText("We leave at eleven", "I think we should leave at ten tomorrow"))
    }

    @Test fun onDeviceClientFailureFallsBackNextTime() {
        assertTrue(VoiceDictationPolicy.shouldFallbackFromOnDevice(SpeechRecognizer.ERROR_CLIENT))
    }

    @Test fun busyRecognizerMustBeRecreated() {
        assertTrue(VoiceDictationPolicy.shouldRecycleRecognizer(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
    }

    @Test fun clientRecognizerFailureMustBeRecreated() {
        assertTrue(VoiceDictationPolicy.shouldRecycleRecognizer(SpeechRecognizer.ERROR_CLIENT))
    }
}
