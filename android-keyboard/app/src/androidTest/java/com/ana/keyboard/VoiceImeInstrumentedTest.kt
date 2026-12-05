package com.ana.keyboard

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceImeInstrumentedTest {
    @Test fun realImeUsesIndependentSpeechLanguageAndWaitsForDelayedNativeResult() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val previousService = device.executeShellCommand("settings get secure voice_recognition_service").trim()
        val previousLanguage = KeyboardPrefs.spokenLanguage(context)
        val previousMode = KeyboardPrefs.dictationMode(context)
        val previousStrict = KeyboardPrefs.strictOfflineVoice(context)
        val previousPrefer = KeyboardPrefs.preferOnDeviceDictation(context)
        val previousVoice = KeyboardPrefs.voiceTypingEnabled(context)
        val previousLayout = KeyboardPrefs.inputLanguage(context)
        val previousIncognito = KeyboardPrefs.incognitoEnabled(context)
        val previousAi = KeyboardPrefs.aiAllowedForPackage(context, context.packageName)
        val previousToolbar = KeyboardPrefs.toolbarActionOptions.map { it.first }.filter { KeyboardPrefs.toolbarActionEnabled(context, it) }.toSet()
        var activity: Stage4EditorActivity? = null
        try {
            device.executeShellCommand("input keyevent KEYCODE_WAKEUP"); device.executeShellCommand("wm dismiss-keyguard")
            device.executeShellCommand("pm grant com.ana.keyboard android.permission.RECORD_AUDIO")
            device.executeShellCommand("settings put secure voice_recognition_service com.ana.keyboard/.VoiceTestRecognitionService")
            KeyboardPrefs.setVoiceTypingEnabled(context, true)
            KeyboardPrefs.toolbarActionOptions.forEach { KeyboardPrefs.setToolbarActionEnabled(context, it.first, it.first == "voice") }
            KeyboardPrefs.setAiAllowedForPackage(context, context.packageName, true)
            KeyboardPrefs.setSpokenLanguage(context, "en-IN"); KeyboardPrefs.setDictationMode(context, "exact")
            KeyboardPrefs.setStrictOfflineVoice(context, false); KeyboardPrefs.setPreferOnDeviceDictation(context, false)
            KeyboardPrefs.setIncognitoEnabled(context, false)
            // German layout must not force German recognition for English speech.
            KeyboardPrefs.setInputLanguage(context, "German")
            device.executeShellCommand("ime enable com.ana.keyboard/.AnaKeyboardService")
            device.executeShellCommand("ime set com.ana.keyboard/.AnaKeyboardService")
            activity = instrumentation.startActivitySync(Intent(context, Stage4EditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as Stage4EditorActivity
            val editorActivity = activity
            await("Receiving editor focus") { var focused = false; instrumentation.runOnMainSync { focused = editorActivity.hasWindowFocus() }; focused }
            instrumentation.runOnMainSync { editorActivity.showKeyboard() }
            val mic = device.wait(Until.findObject(By.desc("Voice typing").pkg(context.packageName)), 8000) ?: error("Voice toolbar missing")
            val startCount = VoiceTestRecognitionService.starts
            mic.click()
            await("Native scripted recognition service was not called") { VoiceTestRecognitionService.starts > startCount }
            assertEquals("en-IN", VoiceTestRecognitionService.lastLanguage)
            await("Delayed final transcript was lost or replaced by partial") {
                var text = ""; instrumentation.runOnMainSync { text = editorActivity.editor.text.toString() }
                text == "Final speech after a delayed response "
            }
            // A new editor after dictation starts must never receive the old result.
            device.wait(Until.findObject(By.desc("Voice typing").pkg(context.packageName)), 5000)!!.click()
            await("Second native request") { VoiceTestRecognitionService.starts > startCount + 1 }
            instrumentation.runOnMainSync { editorActivity.editor.setText("typed while waiting"); editorActivity.editor.setSelection(19) }
            SystemClock.sleep(4300)
            instrumentation.runOnMainSync { assertEquals("typed while waiting", editorActivity.editor.text.toString()) }
            // Per-app Cloud AI-off must never send microphone audio to the standard network-capable provider.
            KeyboardPrefs.setAiAllowedForPackage(context, context.packageName, false)
            val beforeBlocked = VoiceTestRecognitionService.starts
            device.wait(Until.findObject(By.desc("Voice typing").pkg(context.packageName)), 5000)!!.click()
            SystemClock.sleep(800)
            assertEquals(beforeBlocked, VoiceTestRecognitionService.starts)
        } finally {
            activity?.let { instrumentation.runOnMainSync { it.hideKeyboard(); it.finish() } }
            if (previousService.matches(Regex("[A-Za-z0-9_.$/]+")) && previousService != "null") device.executeShellCommand("settings put secure voice_recognition_service $previousService")
            else device.executeShellCommand("settings delete secure voice_recognition_service")
            KeyboardPrefs.setSpokenLanguage(context, previousLanguage); KeyboardPrefs.setDictationMode(context, previousMode)
            KeyboardPrefs.setStrictOfflineVoice(context, previousStrict); KeyboardPrefs.setPreferOnDeviceDictation(context, previousPrefer)
            KeyboardPrefs.setVoiceTypingEnabled(context, previousVoice); KeyboardPrefs.setIncognitoEnabled(context, previousIncognito)
            KeyboardPrefs.setAiAllowedForPackage(context, context.packageName, previousAi)
            KeyboardPrefs.setInputLanguage(context, previousLayout)
            KeyboardPrefs.toolbarActionOptions.forEach { KeyboardPrefs.setToolbarActionEnabled(context, it.first, it.first in previousToolbar) }
        }
    }
    private fun await(message: String, predicate: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < end) { if (predicate()) return; SystemClock.sleep(50) }
        assertTrue(message, predicate())
    }
}
