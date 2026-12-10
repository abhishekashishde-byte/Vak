package com.ana.keyboard

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Owns one microphone request. No network recognizer is ever constructed in strict mode. */
class VoiceRecognitionController(
    private val context: Context,
    private val events: Events,
    private val factory: Factory = PlatformFactory(context),
    private val handler: Handler = Handler(Looper.getMainLooper())
) {
    data class Options(val language: String, val strictOffline: Boolean, val preferOnDevice: Boolean)
    interface Events {
        fun status(message: String)
        fun partial(text: String)
        fun result(text: String, incomplete: Boolean)
        fun failed(message: String)
    }
    interface Backend {
        fun listen(listener: RecognitionListener)
        fun support(intent: Intent, callback: (List<String>?, Int?) -> Unit)
        fun start(intent: Intent)
        fun stop()
        fun close()
    }
    interface Factory {
        fun standardAvailable(): Boolean
        fun onDeviceAvailable(): Boolean
        fun create(onDevice: Boolean): Backend
    }
    class PlatformFactory(private val context: Context) : Factory {
        override fun standardAvailable() = SpeechRecognizer.isRecognitionAvailable(context)
        override fun onDeviceAvailable() = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        override fun create(onDevice: Boolean): Backend {
            val recognizer = if (onDevice && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                else SpeechRecognizer.createSpeechRecognizer(context)
            return object : Backend {
                override fun listen(listener: RecognitionListener) = recognizer.setRecognitionListener(listener)
                override fun support(intent: Intent, callback: (List<String>?, Int?) -> Unit) {
                    if (Build.VERSION.SDK_INT < 33) { callback(null, null); return }
                    recognizer.checkRecognitionSupport(intent, context.mainExecutor, object : RecognitionSupportCallback {
                        override fun onSupportResult(support: RecognitionSupport) = callback(support.installedOnDeviceLanguages, null)
                        override fun onError(error: Int) = callback(null, error)
                    })
                }
                override fun start(intent: Intent) = recognizer.startListening(intent)
                override fun stop() = recognizer.stopListening()
                override fun close() { try { recognizer.cancel() } finally { recognizer.destroy() } }
            }
        }
    }

    private var generation = 0L
    private var backend: Backend? = null
    private var partial = ""
    private var fullerPartial = ""
    private var done = true
    private var ready = false
    private var stopRequested = false
    private var startupTimeout: Runnable? = null
    private var finalTimeout: Runnable? = null
    private var sessionTimeout: Runnable? = null
    var onDevice: Boolean = false; private set
    val active: Boolean get() = !done

    fun start(options: Options) {
        cancel()
        val token = generation
        done = false; ready = false; stopRequested = false; partial = ""
        onDevice = options.strictOffline || options.preferOnDevice && factory.onDeviceAvailable() || !factory.standardAvailable()
        if (onDevice && !factory.onDeviceAvailable()) {
            fail("On-device speech is unavailable on this device. Strict offline voice never falls back to online recognition."); return
        }
        if (!onDevice && !factory.standardAvailable()) { fail("No Android speech recognition service is installed."); return }
        val request = request(options.language, options.strictOffline)
        try {
            backend = factory.create(onDevice)
            backend!!.listen(object : RecognitionListener {
                private fun valid() = token == generation && !done
                override fun onReadyForSpeech(params: Bundle?) {
                    if (!valid()) return
                    ready = true; startupTimeout?.let(handler::removeCallbacks)
                    events.status("${if (onDevice) "ON DEVICE" else "ANDROID SPEECH • may use network"} • ${VoiceLanguage.label(options.language)} • speak now")
                    if (stopRequested) backend?.stop()
                }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() { if (valid()) awaitFinal(token) }
                override fun onPartialResults(results: Bundle?) {
                    if (!valid()) return
                    firstText(results).takeIf { it.isNotBlank() }?.let { preview ->
                        partial = preview
                        fullerPartial = VoiceDictationPolicy.bestText(preview, fullerPartial)
                        events.partial(preview)
                    }
                }
                override fun onResults(results: Bundle?) {
                    if (valid()) finish(firstText(results), incomplete = false)
                }
                override fun onError(error: Int) {
                    if (!valid()) return
                    if (partial.isNotBlank()) finish("", incomplete = true)
                    else fail(errorMessage(error, options.language, onDevice))
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            startupTimeout = Runnable { if (token == generation && !done && !ready) fail("Speech service did not become ready. Check Android microphone access and the selected speech service.") }.also { handler.postDelayed(it, 15_000) }
            // Language availability is checked before microphone use on APIs that report it.
            if (onDevice) {
                backend!!.support(request) { installed, error ->
                    if (token != generation || done) return@support
                    if (installed != null && !VoiceLanguage.installed(options.language, installed)) {
                        fail("${VoiceLanguage.label(options.language)} offline speech model is not installed. Open Voice settings to download/check it.")
                    } else if (error != null && options.strictOffline) {
                        fail("The speech service cannot verify the offline language model (error $error). Strict offline voice has stopped.")
                    } else startBackend(request, token)
                }
            } else startBackend(request, token)
        } catch (_: Exception) { fail("Speech service could not start. Check the spoken language and Android speech service in settings.") }
    }

    private fun startBackend(intent: Intent, token: Long) {
        if (token != generation || done) return
        try {
            events.status("Starting ${if (onDevice) "on-device" else "Android"} speech…")
            backend?.start(intent)
            sessionTimeout = Runnable { if (token == generation && !done) stop() }.also { handler.postDelayed(it, 120_000) }
        } catch (_: Exception) { fail("Speech service could not start. Tap the microphone to retry.") }
    }
    fun stop() {
        if (done || stopRequested) return
        stopRequested = true
        awaitFinal(generation)
        try { if (ready) backend?.stop() } catch (_: Exception) { finish("", incomplete = true) }
    }
    private fun awaitFinal(token: Long) {
        events.status("Finishing dictation…")
        if (finalTimeout != null) return
        // A 2.8-second deadline discarded delayed final server results. Never turn partials into a claimed final result.
        finalTimeout = Runnable { if (token == generation && !done) finish("", incomplete = true) }.also { handler.postDelayed(it, 12_000) }
    }
    private fun finish(final: String, incomplete: Boolean) {
        if (done) return
        val preview = VoiceDictationPolicy.bestText(partial, fullerPartial)
        val text = VoiceDictationPolicy.bestText(final, preview)
        val unconfirmed = incomplete || text != final.trim()
        release()
        if (text.isBlank()) events.failed("No speech was understood. Check the spoken language, microphone access and recognition service.")
        else events.result(text, unconfirmed)
    }
    private fun fail(message: String) { if (!done) { release(); events.failed(message) } }
    private fun release() {
        done = true
        startupTimeout?.let(handler::removeCallbacks); startupTimeout = null
        finalTimeout?.let(handler::removeCallbacks); finalTimeout = null
        sessionTimeout?.let(handler::removeCallbacks); sessionTimeout = null
        val old = backend; backend = null; partial = ""; fullerPartial = ""
        // Leave the native callback before closing a recognizer that just delivered its final result.
        handler.post { try { old?.close() } catch (_: Exception) {} }
    }
    fun cancel() { generation++; release() }

    companion object {
        fun request(language: String, strictOffline: Boolean) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, VoiceLanguage.valid(language))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            if (strictOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            if (Build.VERSION.SDK_INT >= 33) putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
        }
        private fun firstText(bundle: Bundle?): String = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        fun errorMessage(error: Int, language: String, local: Boolean): String = when (error) {
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "${VoiceLanguage.label(language)} speech model is unavailable. Check/download it in Voice settings."
            SpeechRecognizer.ERROR_NO_MATCH -> "Speech was not understood in ${VoiceLanguage.label(language)}. Check the spoken language and try again."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Check Android microphone access and speak after ‘speak now’."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Check Ana microphone permission and Android Mic access in Quick Settings."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> if (local) "On-device recognizer failed; no online fallback was used." else "Android speech recognition could not reach its service. Retry or use an installed offline model."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Android speech service is busy. Wait a moment, then tap the microphone again."
            else -> "Android speech service failed (error $error). Tap the microphone to retry."
        }
    }
}
