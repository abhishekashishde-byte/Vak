package com.ana.keyboard

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.view.inputmethod.BaseInputConnection
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceRecognitionInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private class Sink : VoiceRecognitionController.Events {
        val statuses = mutableListOf<String>(); val partials = mutableListOf<String>(); val results = mutableListOf<Pair<String, Boolean>>(); val errors = mutableListOf<String>()
        override fun status(message: String) { statuses += message }
        override fun partial(text: String) { partials += text }
        override fun result(text: String, incomplete: Boolean) { results += text to incomplete }
        override fun failed(message: String) { errors += message }
    }
    private class Engine : VoiceRecognitionController.Backend {
        lateinit var listener: RecognitionListener
        var started = 0; var stopped = 0; var closed = 0; var intent: Intent? = null
        var installed: List<String>? = listOf("en-IN", "de-DE", "hi-IN")
        var supportError: Int? = null
        override fun listen(listener: RecognitionListener) { this.listener = listener }
        override fun support(intent: Intent, callback: (List<String>?, Int?) -> Unit) { callback(installed, supportError) }
        override fun start(intent: Intent) { this.intent = intent; started++ }
        override fun stop() { stopped++ }
        override fun close() { closed++ }
    }
    private class Factory(var local: Boolean = true) : VoiceRecognitionController.Factory {
        val engines = mutableListOf<Engine>(); val kinds = mutableListOf<Boolean>()
        override fun standardAvailable() = true
        override fun onDeviceAvailable() = local
        override fun create(onDevice: Boolean) = Engine().also { engines += it; kinds += onDevice }
    }
    private fun words(vararg texts: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(*texts)) }

    @Test fun strictOfflineCannotConstructOnlineEngineEvenWhenUnavailable() {
        instrumentation.runOnMainSync {
            val factory = Factory(false); val sink = Sink()
            val controller = VoiceRecognitionController(context, sink, factory)
            controller.start(VoiceRecognitionController.Options("en-IN", true, false))
            assertTrue(factory.engines.isEmpty()); assertEquals(1, sink.errors.size); assertFalse(controller.active)
        }
    }
    @Test fun wrongOrUnverifiableOfflineLanguageCannotStartMicrophone() {
        instrumentation.runOnMainSync {
            val factory = object : VoiceRecognitionController.Factory {
                val engine = Engine().apply { installed = listOf("en-US") }
                override fun standardAvailable() = true
                override fun onDeviceAvailable() = true
                override fun create(onDevice: Boolean): VoiceRecognitionController.Backend { assertTrue(onDevice); return engine }
            }
            val sink = Sink(); val controller = VoiceRecognitionController(context, sink, factory)
            controller.start(VoiceRecognitionController.Options("en-IN", true, false))
            assertEquals(0, factory.engine.started); assertEquals(1, sink.errors.size)
            factory.engine.installed = null; factory.engine.supportError = SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT
            controller.start(VoiceRecognitionController.Options("en-IN", true, false))
            assertEquals(0, factory.engine.started); assertEquals(2, sink.errors.size)
        }
    }
    @Test fun languageRequestAndStopBeforeReadyUseNativeReadyCallbackAndRetainFinal() {
        instrumentation.runOnMainSync {
            val factory = Factory(); val sink = Sink(); val controller = VoiceRecognitionController(context, sink, factory)
            controller.start(VoiceRecognitionController.Options("hi-IN", true, false))
            val engine = factory.engines.single()
            assertEquals("hi-IN", engine.intent!!.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
            assertTrue(engine.intent!!.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
            controller.stop(); assertEquals(0, engine.stopped)
            engine.listener.onReadyForSpeech(Bundle()); assertEquals(1, engine.stopped)
            engine.listener.onPartialResults(words("partial"))
            engine.listener.onResults(words("", "final"))
            engine.listener.onResults(words("duplicate"))
            assertEquals(listOf("final" to false), sink.results)
            controller.cancel()
        }
    }
    @Test fun delayedFinalBeyondOldDeadlineWinsAndCancelledCallbacksCannotContaminateNewSession() {
        val factory = Factory(); val sink = Sink(); lateinit var controller: VoiceRecognitionController; lateinit var old: Engine
        instrumentation.runOnMainSync {
            controller = VoiceRecognitionController(context, sink, factory)
            controller.start(VoiceRecognitionController.Options("en-IN", false, false)); old = factory.engines.last()
            old.listener.onReadyForSpeech(Bundle()); old.listener.onPartialResults(words("a wrong partial")); old.listener.onEndOfSpeech()
        }
        SystemClock.sleep(3300)
        instrumentation.runOnMainSync {
            old.listener.onResults(words("The complete final result"))
            assertEquals(listOf("The complete final result" to false), sink.results)
            controller.start(VoiceRecognitionController.Options("de-DE", false, false))
            old.listener.onResults(words("stale")); old.listener.onError(SpeechRecognizer.ERROR_CLIENT)
            val current = factory.engines.last(); current.listener.onReadyForSpeech(Bundle())
            current.listener.onPartialResults(words("kept partial")); current.listener.onError(SpeechRecognizer.ERROR_NETWORK)
            assertEquals(listOf("The complete final result" to false, "kept partial" to true), sink.results)
            assertEquals(listOf(false, false), factory.kinds)
            controller.cancel()
        }
    }
    @Test fun editorSnapshotRejectsChangedFieldSelectionAndTypedTextWithoutMutatingPreview() {
        instrumentation.runOnMainSync {
            val editor = EditText(context).apply { setText("Hello selected world"); setSelection(6, 14) }
            val connection = BaseInputConnection(editor, true)
            // Real EditText supplies its editable through its native InputConnection.
            val native = editor.onCreateInputConnection(android.view.inputmethod.EditorInfo())!!
            val target = VoiceEditorTarget(native, 5)
            assertTrue(target.unchanged(native, 5)); assertEquals("selected", native.getSelectedText(0).toString())
            assertFalse(target.unchanged(native, 6)); assertFalse(target.unchanged(connection, 5))
            editor.setSelection(0); assertFalse(target.unchanged(native, 5))
            editor.setText("changed"); assertFalse(target.unchanged(native, 5))
        }
    }
    @Test fun actualDeviceCapabilityIsRecordedWithoutPretendingAcousticAccuracy() {
        instrumentation.runOnMainSync {
            val platform = VoiceRecognitionController.PlatformFactory(context)
            Log.i("AnaVoiceCapability", "api=${android.os.Build.VERSION.SDK_INT} standard=${platform.standardAvailable()} onDevice=${platform.onDeviceAvailable()} microphoneAccuracy=NOT_MEASURED syntheticControllerTests=true")
            val factory = Factory(); val sink = Sink(); val controller = VoiceRecognitionController(context, sink, factory)
            controller.start(VoiceRecognitionController.Options("de-DE", false, false))
            assertTrue(sink.statuses.any { it.contains("Starting") })
            controller.cancel()
        }
    }
}
