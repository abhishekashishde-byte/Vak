package com.ana.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.InputMethodManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ActiveImeClipboardInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private var originalToolbar = emptySet<String>()
    private lateinit var activity: Stage4EditorActivity
    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) { if (condition()) return; SystemClock.sleep(100) }
        assertTrue(message, condition())
    }
    // Android also exposes a SystemUI overlay named Clipboard after a copy. Target Ana only.
    private fun button(label: String) = device.wait(Until.findObject(By.text(label).pkg(context.packageName)), 5000) ?: error("Missing keyboard button $label")
    private fun copy(value: String) { instrumentation.runOnMainSync { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("test", value)) } }
    private fun contents(): String { var text = ""; instrumentation.runOnMainSync { text = activity.editor.text.toString() }; return text }
    @Before fun setup() {
        KeyboardPrefs.preparePrivateStorage(context)
        val latch = CountDownLatch(1); SecurePreferences.runAfterInitialization { latch.countDown() }; assertTrue(latch.await(20, TimeUnit.SECONDS))
        KeyboardPrefs.setIncognitoEnabled(context, false); KeyboardPrivacySession.protectedInput = false
        KeyboardPrefs.clipboardItems(context).forEach { KeyboardPrefs.deleteClipboardItem(context, it.text) }
        originalToolbar = KeyboardPrefs.toolbarActions(context)
        KeyboardPrefs.toolbarActionOptions.forEach { KeyboardPrefs.setToolbarActionEnabled(context, it.first, it.first == "clipboard") }
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")
        device.executeShellCommand("ime enable com.ana.keyboard/.AnaKeyboardService")
        device.executeShellCommand("ime set com.ana.keyboard/.AnaKeyboardService")
        activity = instrumentation.startActivitySync(Intent(context, Stage4EditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as Stage4EditorActivity
        try {
            await("Receiving editor never gained window focus") { var focused = false; instrumentation.runOnMainSync { focused = activity.hasWindowFocus() }; focused }
        } catch (failure: AssertionError) {
            val window = device.executeShellCommand("dumpsys window").lines().filter {
                it.contains("mCurrentFocus") || it.contains("mFocusedApp") || it.contains("mTopFocusedDisplayId") ||
                    it.contains("mDisplayEnabled") || it.contains("mKeyguard") || it.contains("mScreenOn")
            }.joinToString("\n")
            val power = device.executeShellCommand("dumpsys power").lines().filter { it.contains("mWakefulness") || it.contains("mIsPowered") }.joinToString("\n")
            android.util.Log.e("AnaImeFocus", "screenOn=${device.isScreenOn}\n$window\n$power")
            throw failure
        }
        device.wait(Until.findObject(By.clazz(android.widget.EditText::class.java).pkg(context.packageName)), 5000)?.click()
        instrumentation.runOnMainSync { activity.showKeyboard() }
        assertTrue(device.wait(Until.hasObject(By.desc("Clipboard").pkg(context.packageName)), 8000))
    }
    @After fun cleanup() {
        if (::activity.isInitialized) instrumentation.runOnMainSync { activity.hideKeyboard(); activity.finish() }
        SystemClock.sleep(300)
        KeyboardPrivacySession.protectedInput = false; KeyboardPrefs.setIncognitoEnabled(context, false)
        KeyboardPrefs.toolbarActionOptions.forEach { KeyboardPrefs.setToolbarActionEnabled(context, it.first, it.first in originalToolbar) }
        KeyboardPrefs.clipboardItems(context).forEach { KeyboardPrefs.deleteClipboardItem(context, it.text) }
    }
    @Test fun activeImeCapturesLongTextWithoutOpeningDrawerAndPastesItFully() {
        val value = "x".repeat(19_994) + "\nEND🙂 "
        copy(value)
        await("Active IME listener did not capture copy") { KeyboardPrefs.clipboardHistory(context).contains(value) }
        device.findObject(By.desc("Clipboard").pkg(context.packageName)).click()
        val clip = device.wait(Until.findObject(By.descStartsWith("Paste copied text, 20000").pkg(context.packageName)), 5000) ?: error("Long clipboard row missing")
        clip.click()
        await("Clipboard paste was truncated or changed") { contents() == value }
        button("Edit").click()
        button("Up").click()
        await("Up must move one visual row rather than jump to the beginning of a wrapped paragraph") {
            var position = 0; instrumentation.runOnMainSync { position = activity.editor.selectionEnd }
            position in 19_000 until value.length
        }
        button("Down").click()
        await("Down must return to the final visual row") {
            var position = 0; instrumentation.runOnMainSync { position = activity.editor.selectionEnd }
            position >= value.indexOf('\n') + 1
        }
        button("Select all").click()
        button("Copy").click()
        button("Cut").click()
        await("Cut did not update receiving EditText") { contents().isEmpty() }
        button("Paste").click()
        await("Paste did not update receiving EditText") { contents() == value }
        button("Undo").click()
        await("Undo did not reverse paste") { contents().isEmpty() }
        button("Redo").click()
        await("Redo did not restore paste") { contents() == value }
    }
    @Test fun hiddenImeDoesNotCaptureButCurrentClipIsCapturedWhenItOpens() {
        instrumentation.runOnMainSync { activity.hideKeyboard() }
        SystemClock.sleep(700)
        val text = "capture at input-view start ${System.currentTimeMillis()}"
        copy(text); SystemClock.sleep(400)
        assertFalse(KeyboardPrefs.clipboardHistory(context).contains(text))
        instrumentation.runOnMainSync { activity.showKeyboard() }
        await("Current clip was not captured on input view start") { KeyboardPrefs.clipboardHistory(context).contains(text) }
    }
    @Test fun emojiSkinToneLongPressAndDrawerBackspaceReachTheirCallbacks() {
        val selected = java.util.concurrent.atomic.AtomicReference("")
        val deleted = java.util.concurrent.atomic.AtomicInteger(0)
        instrumentation.runOnMainSync {
            activity.hideKeyboard()
            activity.setContentView(EmojiPanelView(activity).apply {
                // This debug activity draws edge-to-edge; the real IME has a separate window.
                setPadding(0, (48 * resources.displayMetrics.density).toInt(), 0, 0)
                listener = object : EmojiPanelView.Listener {
                    override fun onEmoji(emoji: String) { selected.set(emoji) }
                    override fun onBackspace() { deleted.incrementAndGet() }
                    override fun onGifRequested() {}
                    override fun onBackToLetters() {}
                }
            })
        }
        button("People").click()
        button("👍").longClick()
        button("👍🏽").click()
        await("Skin-tone popup did not insert the selected variant") { selected.get() == "👍🏽" }
        val backspace = device.wait(Until.findObject(By.desc("Delete previous character").pkg(context.packageName)), 5000) ?: error("Emoji drawer backspace missing")
        backspace.click()
        assertEquals(1, deleted.get())
    }
    @Test fun passwordFieldBlocksCaptureAndOtpQuickPasteDoesNotLearn() {
        instrumentation.runOnMainSync {
            activity.editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            activity.editor.hint = "Password"
            (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).restartInput(activity.editor)
            activity.showKeyboard()
        }
        SystemClock.sleep(700)
        copy("private-copy-should-not-be-saved"); SystemClock.sleep(500)
        assertFalse(KeyboardPrefs.clipboardHistory(context).contains("private-copy-should-not-be-saved"))
        instrumentation.runOnMainSync {
            activity.editor.inputType = InputType.TYPE_CLASS_NUMBER
            activity.editor.hint = "Verification code"
            (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).restartInput(activity.editor)
            activity.showKeyboard()
        }
        SystemClock.sleep(500)
        copy("123456")
        val chip = device.wait(Until.findObject(By.text("Paste code · 123456").pkg(context.packageName)), 8000) ?: error("OTP quick paste missing")
        chip.click()
        await("OTP did not paste") { contents() == "123456" }
        assertFalse(KeyboardPrefs.clipboardHistory(context).contains("123456"))
    }
}
