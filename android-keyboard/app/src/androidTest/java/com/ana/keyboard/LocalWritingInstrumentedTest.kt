package com.ana.keyboard

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class LocalWritingInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun model() {
        LocalModelStore.check(context)
        val end = SystemClock.elapsedRealtime() + 30_000
        while (LocalModelStore.busy && SystemClock.elapsedRealtime() < end) SystemClock.sleep(50)
        assertTrue("Actual pinned model must be provisioned and verified: ${LocalModelStore.status}", LocalModelStore.ready(context))
    }
    private fun generate(action: LocalWritingPolicy.Action, text: String, language: String = "en", target: String = language): String {
        model()
        val latch = CountDownLatch(1)
        var result: LocalWriterClient.Result? = null
        var client: LocalWriterClient? = null
        instrumentation.runOnMainSync {
            client = LocalWriterClient(context)
            client!!.start(LocalWritingPolicy.prompt(text, action, language, target), 128) { result = it; latch.countDown() }
        }
        try { assertTrue("Actual inference timed out", latch.await(215, TimeUnit.SECONDS)) }
        finally { instrumentation.runOnMainSync { client?.close() } }
        val r = result ?: error("No inference result")
        assertEquals("Actual model failed: ${r.error}", "", r.error)
        assertFalse("Isolated inference must have no INTERNET permission", r.internetGranted)
        assertTrue(r.text.isNotBlank())
        Log.i("AnaLocalWriting", "fixture=$action language=$language target=$target elapsedMs=${r.elapsedMs} pssAfterKb=${r.pssKb} peakRssKb=${r.peakRssKb} isolatedNoInternet=${!r.internetGranted} output=${r.text}")
        return r.text
    }
    @Test fun actualEnglishGrammar() {
        val output = generate(LocalWritingPolicy.Action.CORRECT, "She go to school every day.")
        assertTrue(output, output.lowercase().contains("she goes to school"))
    }
    @Test fun actualGermanGrammar() {
        val output = generate(LocalWritingPolicy.Action.CORRECT, "Ich habe ein Frage.", "de")
        assertTrue(output, output.lowercase().contains("eine frage"))
    }
    @Test fun actualEnglishFormalRewriting() {
        val formal = generate(LocalWritingPolicy.Action.FORMAL, "Hey, send me the report.")
        assertTrue(formal, formal.contains("report", true) && Regex("send|forward|share", RegexOption.IGNORE_CASE).containsMatchIn(formal) && Regex("please|could|kindly|would|may", RegexOption.IGNORE_CASE).containsMatchIn(formal))
    }
    @Test fun actualEnglishCasualRewriting() {
        val casual = generate(LocalWritingPolicy.Action.CASUAL, "I would be grateful if you could send me the report.")
        assertTrue(casual, casual.contains("report", true) && Regex("send|forward|share", RegexOption.IGNORE_CASE).containsMatchIn(casual) && !casual.contains("grateful", true))
    }
    @Test fun actualEnglishConciseRewriting() {
        val source = "At this point in time, I would like to ask you to send me the report."
        val concise = generate(LocalWritingPolicy.Action.CONCISE, source)
        assertTrue(concise, concise.contains("report", true) && Regex("send|forward|share", RegexOption.IGNORE_CASE).containsMatchIn(concise) && concise.length < source.length)
    }
    @Test fun actualGermanFormalRewriting() {
        val formal = generate(LocalWritingPolicy.Action.FORMAL, "Schick mir den Bericht.", "de")
        assertTrue(formal, formal.contains("Bericht") && Regex("send|schick|zukommen|übermittel", RegexOption.IGNORE_CASE).containsMatchIn(formal) && Regex("bitte|könnten|würden", RegexOption.IGNORE_CASE).containsMatchIn(formal))
    }
    @Test fun actualGermanCasualRewriting() {
        val casual = generate(LocalWritingPolicy.Action.CASUAL, "Ich wäre Ihnen dankbar, wenn Sie mir den Bericht senden könnten.", "de")
        assertTrue(casual, casual.contains("Bericht") && Regex("send|schick|zukommen|übermittel", RegexOption.IGNORE_CASE).containsMatchIn(casual) && !casual.contains("Ihnen"))
    }
    @Test fun actualGermanConciseRewriting() {
        val source = "Zu diesem Zeitpunkt möchte ich Sie darum bitten, mir den Bericht zu senden."
        val concise = generate(LocalWritingPolicy.Action.CONCISE, source, "de")
        assertTrue(concise, concise.contains("Bericht") && Regex("send|schick|zukommen|übermittel", RegexOption.IGNORE_CASE).containsMatchIn(concise) && concise.length < source.length)
    }
    @Test fun actualEnglishGermanTranslationBothDirections() {
        val german = generate(LocalWritingPolicy.Action.TRANSLATE, "Good morning.", "en", "de")
        assertTrue(german, german.trim().startsWith("Guten Morgen", true))
        val english = generate(LocalWritingPolicy.Action.TRANSLATE, "Vielen Dank.", "de", "en")
        assertTrue(english, Regex("^(thank|many thanks)", RegexOption.IGNORE_CASE).containsMatchIn(english.trim()))
    }
    @Test fun integrityChecksRejectTruncationCorruptionAndUntrustedHosts() {
        val bytes = "GGUFtest".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
        LocalModelStore.verify(ByteArrayInputStream(bytes), bytes.size.toLong(), hash)
        assertThrows(IllegalStateException::class.java) { LocalModelStore.verify(ByteArrayInputStream(bytes.dropLast(1).toByteArray()), bytes.size.toLong(), hash) }
        assertThrows(IllegalStateException::class.java) { LocalModelStore.verify(ByteArrayInputStream("XXXXtest".toByteArray()), bytes.size.toLong(), hash) }
        assertFalse(LocalModelStore.allowedHost("huggingface.co.attacker.example"))
        assertFalse(LocalModelStore.allowedHost("localhost"))
        assertTrue(LocalModelStore.allowedHost("cas-bridge.xethub.hf.co"))
        assertTrue(LocalModelStore.file(context).canonicalPath.startsWith(context.noBackupFilesDir.canonicalPath + "/"))
    }
    @Test fun explicitInAppDownloadVerifiesAndInstallsActualModel() {
        assertThrows(IllegalStateException::class.java) { LocalModelStore.download(context, consent = false) }
        model()
        val start = SystemClock.elapsedRealtime()
        LocalModelStore.download(context, consent = true)
        val end = start + 10 * 60_000
        while (LocalModelStore.busy && SystemClock.elapsedRealtime() < end) SystemClock.sleep(100)
        assertFalse("In-app download timed out: ${LocalModelStore.status}", LocalModelStore.busy)
        assertTrue("Actual in-app model installation failed: ${LocalModelStore.status}", LocalModelStore.status.startsWith("Verified model installed"))
        assertTrue(LocalModelStore.ready(context))
        assertEquals(LocalModelStore.BYTES, LocalModelStore.file(context).length())
        Log.i("AnaLocalWriting", "actualInAppDownload=true sha256Verified=true bytes=${LocalModelStore.BYTES} elapsedMs=${SystemClock.elapsedRealtime() - start}")
    }
    @Test fun cancelledModelReplacementPreservesInstalledFile() {
        model()
        val before = LocalModelStore.file(context).lastModified()
        LocalModelStore.download(context, consent = true)
        LocalModelStore.cancelDownload()
        val end = SystemClock.elapsedRealtime() + 65_000
        while (LocalModelStore.busy && SystemClock.elapsedRealtime() < end) SystemClock.sleep(50)
        assertFalse(LocalModelStore.busy)
        assertTrue(LocalModelStore.ready(context))
        assertEquals(before, LocalModelStore.file(context).lastModified())
    }
    @Test fun editorPreviewAndLateAcceptNeverChangeNewTextOrField() {
        instrumentation.runOnMainSync {
            val editor = EditText(context).apply { setText("Before. She go to school."); setSelection(text.length) }
            val connection = editor.onCreateInputConnection(EditorInfo())!!
            val target = LocalWritingTarget(connection, 1, "She go to school.", false)
            assertEquals("Before. She go to school.", editor.text.toString())
            editor.setSelection(0)
            assertFalse(target.apply(connection, 1, "She goes to school."))
            editor.setSelection(editor.text.length)
            assertFalse(target.apply(connection, 2, "She goes to school."))
            assertTrue(target.apply(connection, 1, "She goes to school."))
            assertEquals("Before. She goes to school.", editor.text.toString())
        }
    }
    @Test fun realDefaultImeRunsModelAndRequiresExplicitAccept() {
        model()
        val device = UiDevice.getInstance(instrumentation)
        val previousToolbar = KeyboardPrefs.toolbarEnabled(context)
        val previousIncognito = KeyboardPrefs.incognitoEnabled(context)
        val previousAi = KeyboardPrefs.aiAllowedForPackage(context, context.packageName)
        var activity: Stage4EditorActivity? = null
        try {
            KeyboardPrefs.setToolbarEnabled(context, true); KeyboardPrefs.setIncognitoEnabled(context, false)
            // Local tools must work with this app's Cloud AI permission off.
            KeyboardPrefs.setAiAllowedForPackage(context, context.packageName, false)
            context.getSharedPreferences("ana_keyboard_settings", 0).edit().putString("local_writing_language", "en").commit()
            device.executeShellCommand("input keyevent KEYCODE_WAKEUP"); device.executeShellCommand("wm dismiss-keyguard")
            device.executeShellCommand("ime enable com.ana.keyboard/.AnaKeyboardService")
            device.executeShellCommand("ime set com.ana.keyboard/.AnaKeyboardService")
            activity = instrumentation.startActivitySync(Intent(context, Stage4EditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as Stage4EditorActivity
            val active = activity
            instrumentation.runOnMainSync { active.editor.setText("She go to school every day."); active.editor.setSelection(active.editor.text.length); active.showKeyboard() }
            val local = device.wait(Until.findObject(By.text("Local").pkg(context.packageName)), 10_000) ?: error("Local toolbar missing")
            local.click()
            val correct = device.wait(Until.findObject(By.text("Correct").pkg(context.packageName)), 5000) ?: error("Local tools menu missing")
            correct.click()
            val accept = device.wait(Until.findObject(By.text("Accept").pkg(context.packageName)), 210_000) ?: error("Local inference preview missing")
            instrumentation.runOnMainSync { assertEquals("She go to school every day.", active.editor.text.toString()) }
            accept.click()
            SystemClock.sleep(200)
            instrumentation.runOnMainSync { assertTrue(active.editor.text.toString(), active.editor.text.toString().contains("She goes to school")) }
        } finally {
            activity?.let { instrumentation.runOnMainSync { it.hideKeyboard(); it.finish() } }
            KeyboardPrefs.setToolbarEnabled(context, previousToolbar); KeyboardPrefs.setIncognitoEnabled(context, previousIncognito)
            KeyboardPrefs.setAiAllowedForPackage(context, context.packageName, previousAi)
        }
    }
    @Test fun rejectingEditorKeepsOriginalPassageWithoutDelete() {
        instrumentation.runOnMainSync {
            val editor = EditText(context).apply { setText("Before. She go to school."); setSelection(text.length) }
            val base = editor.onCreateInputConnection(EditorInfo())!!
            var deletes = 0
            val rejecting = object : android.view.inputmethod.InputConnectionWrapper(base, false) {
                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean = false
                override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean { deletes++; return super.deleteSurroundingText(beforeLength, afterLength) }
            }
            val target = LocalWritingTarget(rejecting, 1, "She go to school.", false)
            assertFalse(target.apply(rejecting, 1, "She goes to school."))
            assertEquals(0, deletes)
            assertEquals("Before. She go to school.", editor.text.toString())
        }
    }
}
