package com.ana.keyboard

import android.os.Handler
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClipboardInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val normal = ClipboardPolicy.Access.NORMAL
    private fun ready() {
        val latch = CountDownLatch(1); SecurePreferences.runAfterInitialization { latch.countDown() }
        assertTrue(latch.await(20, TimeUnit.SECONDS))
    }
    @Before fun setup() {
        KeyboardPrefs.preparePrivateStorage(context); ready()
        KeyboardPrefs.setIncognitoEnabled(context, false); KeyboardPrivacySession.protectedInput = false
        // A preceding real-IME test may leave an ordinary system clip. Remove that fixture too.
        instrumentation.runOnMainSync {
            (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).clearPrimaryClip()
        }
        KeyboardPrefs.clipboardItems(context).forEach { KeyboardPrefs.deleteClipboardItem(context, it.text) }
    }
    @After fun cleanup() {
        KeyboardPrivacySession.protectedInput = false
        KeyboardPrefs.setIncognitoEnabled(context, false)
        KeyboardPrefs.clipboardItems(context).forEach { KeyboardPrefs.deleteClipboardItem(context, it.text) }
    }
    @Test fun fullLongPayloadIsEncryptedRetainedPinnedSearchedAndDeleted() {
        val text = "  " + "A".repeat(18_000) + "\nEND 🙂  "
        KeyboardPrefs.rememberClipboard(context, text)
        assertEquals(text, KeyboardPrefs.clipboardItems(context).single().text)
        KeyboardPrefs.toggleClipboardPin(context, text)
        repeat(24) { KeyboardPrefs.rememberClipboard(context, "clip $it", System.currentTimeMillis() + it) }
        assertEquals(20, KeyboardPrefs.clipboardItems(context).size)
        assertTrue(KeyboardPrefs.clipboardItems(context).first().pinned)
        KeyboardPrefs.clearClipboardHistory(context)
        assertEquals(text, KeyboardPrefs.clipboardItems(context).single().text)
        ready()
        val raw = java.io.File(context.applicationInfo.dataDir, "shared_prefs/ana_clipboard_secure_v1.xml").readText()
        assertFalse(raw.contains("AAAAAAA")); assertFalse(raw.contains("END 🙂"))
        KeyboardPrefs.deleteClipboardItem(context, text)
        assertTrue(KeyboardPrefs.clipboardItems(context).isEmpty())
    }
    @Test fun activeCaptureDoesNotReadInProtectedFieldsAndOtpDoesNotPersist() {
        var reads = 0; val stamp = System.currentTimeMillis()
        lateinit var session: ClipboardSession
        instrumentation.runOnMainSync {
            session = ClipboardSession(context, Handler(Looper.getMainLooper()), { reads++; ClipboardSnapshot("123456", copiedAt = stamp) }, {}, {})
            session.capture(ClipboardPolicy.Access.NONE)
            assertEquals(0, reads)
            session.capture(ClipboardPolicy.Access.OTP_ONLY)
            assertEquals("123456", session.otp)
            assertTrue(KeyboardPrefs.clipboardItems(context).isEmpty())
            session.close()
        }
        ready()
        assertFalse(context.getSharedPreferences("ana_clipboard_secure_v1", 0).all.toString().contains("123456"))
    }
    @Test fun restartExpiryPurgesLegacyAndCurrentCodeWithoutRenewingTimestamp() {
        val old = System.currentTimeMillis() - 61_000
        var cleared = 0
        instrumentation.runOnMainSync {
            val session = ClipboardSession(context, Handler(Looper.getMainLooper()), { ClipboardSnapshot("Your OTP: 543210", copiedAt = old) }, { cleared++ }, {})
            session.capture(normal)
            assertNull(session.quick); assertNull(session.otp); assertEquals(1, cleared)
            session.close()
            val restarted = ClipboardSession(context, Handler(Looper.getMainLooper()), { ClipboardSnapshot("Your OTP: 543210", copiedAt = old) }, { cleared++ }, {})
            restarted.capture(normal)
            assertNull(restarted.otp); assertEquals(2, cleared); restarted.close()
        }
        assertTrue(KeyboardPrefs.clipboardItems(context).isEmpty())
    }
    @Test fun liveSixtySecondCleanupFiresWhileDrawerIsClosed() {
        androidx.test.uiautomator.UiDevice.getInstance(instrumentation).executeShellCommand("ime enable com.ana.keyboard/.AnaKeyboardService")
        androidx.test.uiautomator.UiDevice.getInstance(instrumentation).executeShellCommand("ime set com.ana.keyboard/.AnaKeyboardService")
        val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val expired = CountDownLatch(1)
        val started = System.currentTimeMillis()
        lateinit var session: ClipboardSession
        instrumentation.runOnMainSync {
            manager.setPrimaryClip(android.content.ClipData.newPlainText("verification code", "765432"))
            session = ClipboardSession(context, Handler(Looper.getMainLooper()), { ClipboardSession.read(manager) }, {
                ClipboardSession.clearMatching(manager, it)
                if (manager.primaryClip == null) expired.countDown()
            }, {})
            session.capture(normal)
            assertEquals("765432", session.otp)
            session.hide() // Timer survives closing the panel/input view.
        }
        assertTrue("Actual 60-second cleanup did not fire", expired.await(65, TimeUnit.SECONDS))
        val elapsed = System.currentTimeMillis() - started
        assertTrue(elapsed >= 59_900 && elapsed < 65_000)
        instrumentation.runOnMainSync { assertNull(session.quick); assertNull(session.otp); assertNull(manager.primaryClip); session.close() }
        assertTrue(KeyboardPrefs.clipboardItems(context).isEmpty())
    }
    @Test fun expiringOldCodeCannotRemoveNewerClipboardContent() {
        var time = System.currentTimeMillis()
        val firstTime = time
        var source = ClipboardSnapshot("Your OTP 112233", copiedAt = time)
        var clears = 0
        instrumentation.runOnMainSync {
            val session = ClipboardSession(context, Handler(Looper.getMainLooper()), { source }, { expected -> if (source == expected) clears++ }, {}, { time })
            session.capture(normal)
            time += 20_000
            source = ClipboardSnapshot("new ordinary clip", copiedAt = time)
            session.capture(normal)
            time = firstTime + 60_001
            session.expire()
            assertEquals(0, clears)
            assertEquals("new ordinary clip", session.quick?.text)
            session.close()
        }
    }

    @Test fun sensitiveClipAndAmbiguousOtpMessageNeverEnterHistory() {
        instrumentation.runOnMainSync {
            var source = ClipboardSnapshot("a-secret", copiedAt = System.currentTimeMillis(), sensitive = true)
            val session = ClipboardSession(context, Handler(Looper.getMainLooper()), { source }, {}, {})
            session.capture(normal); assertNull(session.quick)
            source = ClipboardSnapshot("OTP 123456; call 07111", copiedAt = System.currentTimeMillis())
            session.capture(normal); assertNull(session.otp)
            assertTrue(KeyboardPrefs.clipboardItems(context).isEmpty())
            session.close()
        }
    }

    @Test fun deletingACopyPreventsItFromReappearingOnNextInputView() {
        val stamp = System.currentTimeMillis()
        instrumentation.runOnMainSync {
            val source = ClipboardSnapshot("remove this copy", copiedAt = stamp)
            val session = ClipboardSession(context, Handler(Looper.getMainLooper()), { source }, {}, {})
            session.capture(normal)
            assertTrue(KeyboardPrefs.clipboardHistory(context).contains(source.text))
            KeyboardPrefs.deleteClipboardItem(context, source.text)
            session.hide(); session.capture(normal)
            assertNull(session.quick)
            assertFalse("Deleted copy reappeared", KeyboardPrefs.clipboardHistory(context).contains(source.text))
            session.close()
        }
    }

    @Test fun expiredHistoryIsActuallyRemovedAndPostcodesArePreserved() {
        val store = SecurePreferences.open(context, "ana_clipboard", "ana_keyboard", setOf("clipboard_history"))
        val old = System.currentTimeMillis() - 3_600_001
        store.edit().putString("clipboard_history", """[{"text":"expired","pinned":false,"createdAt":$old},{"text":"OTP 123456","pinned":true,"createdAt":$old}]""").apply()
        assertTrue(KeyboardPrefs.clipboardItems(context).isEmpty())
        assertEquals("[]", store.getString("clipboard_history", ""))
        KeyboardPrefs.rememberClipboard(context, "70825")
        assertEquals("70825", KeyboardPrefs.clipboardHistory(context).single())
    }
}
