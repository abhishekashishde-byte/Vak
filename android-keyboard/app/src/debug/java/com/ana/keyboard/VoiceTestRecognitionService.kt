package com.ana.keyboard

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Debug-only scripted provider. Exercises Android's real binder/API path; never claims acoustic inference. */
class VoiceTestRecognitionService : RecognitionService() {
    private val handler = Handler(Looper.getMainLooper())
    override fun onStartListening(intent: Intent, listener: Callback) {
        lastLanguage = intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE).orEmpty()
        starts++
        listener.readyForSpeech(Bundle())
        listener.partialResults(words("partial draft"))
        handler.postDelayed({ try { listener.endOfSpeech() } catch (_: Exception) {} }, 100)
        handler.postDelayed({ try { listener.results(words("Final speech after a delayed response")) } catch (_: Exception) {} }, 3700)
    }
    override fun onStopListening(listener: Callback) = Unit
    override fun onCancel(listener: Callback) { handler.removeCallbacksAndMessages(null) }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy() }
    private fun words(text: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }
    companion object {
        @Volatile var lastLanguage = ""
        @Volatile var starts = 0
    }
}
