package com.ana.keyboard

import android.text.InputType
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EntityMemoryInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun ready() {
        val latch = CountDownLatch(1)
        SecurePreferences.runAfterInitialization { latch.countDown() }
        assertTrue(latch.await(20, TimeUnit.SECONDS))
    }
    @Before fun setup() {
        KeyboardPrefs.preparePrivateStorage(context); ready()
        KeyboardPrivacySession.protectedInput = false
        KeyboardPrefs.setIncognitoEnabled(context, false)
        KeyboardPrefs.setEntitySuggestionsEnabled(context, true)
        KeyboardPrefs.clearRememberedEmails(context)
        FormMemory.clear(context)
    }
    @After fun cleanup() {
        KeyboardPrivacySession.protectedInput = false
        KeyboardPrefs.setIncognitoEnabled(context, false)
        KeyboardPrefs.setEntitySuggestionsEnabled(context, true)
        KeyboardPrefs.setWordSuggestionsEnabled(context, true)
        KeyboardPrefs.clearRememberedEmails(context)
        FormMemory.clear(context)
    }
    private fun emailInfo() = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
    private fun editor(text: String = ""): EditText = EditText(context).apply { setText(text); setSelection(text.length) }
    private fun connection(editor: EditText): InputConnection = editor.onCreateInputConnection(EditorInfo())!!

    @Test fun pastedEmailsAreSavedOnFieldFinishAndSuggestedBeforeTyping() {
        instrumentation.runOnMainSync {
            val editor = editor(); val session = EntityInputSession(context)
            session.start(emailInfo(), connection(editor), false)
            editor.setText("alex.mueller@gmail.com"); editor.setSelection(4)
            assertEquals("alex.mueller@gmail.com", session.refresh(false)?.value)
            session.finish(false)
            assertEquals("alex.mueller@gmail.com", KeyboardPrefs.emailSuggestions(context, "").first())
            assertEquals("alex.mueller@gmail.com", KeyboardPrefs.emailSuggestions(context, "al").first())
        }
        ready()
        val raw = context.getSharedPreferences("ana_keyboard_learning_secure_v1", 0).all.toString()
        assertFalse(raw.contains("alex.mueller@gmail.com"))
    }

    @Test fun savedEmailCompletesFromAnUnfinishedNameInPlainText() {
        KeyboardPrefs.setWordSuggestionsEnabled(context, false)
        val address = "alex.mueller@example.com"
        KeyboardPrefs.rememberEmail(context, address)
        val prefix = EmailSuggestionPolicy.savedPrefixAtCursor("Send to alexmu")!!
        assertEquals(listOf(address), KeyboardPrefs.emailSuggestions(context, prefix))
        assertTrue(KeyboardPrefs.emailSuggestions(context, "different").isEmpty())
        assertNull(EmailSuggestionPolicy.savedPrefixAtCursor("Send to "))
        instrumentation.runOnMainSync {
            val message = editor("Send to alexmu please")
            message.setSelection("Send to alexmu".length)
            assertTrue(EntityEditor.replace(connection(message), address, false))
            assertEquals("Send to alex.mueller@example.com please", message.text.toString())
        }
        KeyboardPrefs.setIncognitoEnabled(context, true)
        assertTrue(KeyboardPrefs.emailSuggestions(context, prefix).isEmpty())
    }

    @Test fun typedEmailSnapshotSurvivesOldConnectionBecomingUnavailable() {
        instrumentation.runOnMainSync {
            var active = true
            val field = editor()
            val delegate = connection(field)
            val wrapped = object : android.view.inputmethod.InputConnectionWrapper(delegate, false) {
                override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = if (active) super.getTextBeforeCursor(n, flags) else null
                override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = if (active) super.getTextAfterCursor(n, flags) else null
            }
            val session = EntityInputSession(context)
            session.start(emailInfo(), wrapped, false)
            assertTrue(wrapped.commitText("typed@example.com", 1))
            session.noteEdit()
            assertEquals("typed@example.com", session.refresh(false)?.value)
            active = false
            session.finish(false)
            assertEquals("typed@example.com", KeyboardPrefs.emailSuggestions(context, "ty").first())
        }
    }

    @Test fun fillingMidFieldReplacesOldSuffixAndGenericMessagesKeepSurroundingText() {
        instrumentation.runOnMainSync {
            val field = editor("alex@old.example"); field.setSelection(2)
            assertTrue(EntityEditor.replace(connection(field), "abi@example.com", true))
            assertEquals("abi@example.com", field.text.toString())
            val message = editor("Send to alex@old.example please")
            message.setSelection("Send to alex".length)
            assertTrue(EntityEditor.replace(connection(message), "abi@example.com", false))
            assertEquals("Send to abi@example.com please", message.text.toString())
        }
    }

    @Test fun multilineAddressSaveWorksWithWordPredictionsOffAndDerivesFieldValues() {
        KeyboardPrefs.setWordSuggestionsEnabled(context, false)
        val address = "Hauptstraße 42\n70825 Korntal-Münchingen"
        FormMemory.remember(context, "address", address, explicit = true)
        assertEquals(address, FormMemory.suggestions(context, "address", "Ha").first())
        assertEquals("Hauptstraße 42", FormMemory.suggestions(context, "street", "Ha").first())
        assertEquals("70825", FormMemory.suggestions(context, "postcode", "").first())
        assertEquals("Korntal-Münchingen", FormMemory.suggestions(context, "city", "Ko").first())
        val postal = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS }
        assertEquals("address", FormMemory.category(postal))
        instrumentation.runOnMainSync {
            val field = editor("Haupt"); field.setSelection(2)
            assertTrue(EntityEditor.replace(connection(field), address, true))
            assertEquals(address, field.text.toString())
        }
    }

    @Test fun protectedFieldsAreNeverReadAndIncognitoNeverSavesEntities() {
        instrumentation.runOnMainSync {
            var reads = 0
            val spy = object : BaseInputConnection(editor(), true) {
                override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence { reads++; return "secret@example.com" }
                override fun getTextAfterCursor(n: Int, flags: Int): CharSequence { reads++; return "" }
            }
            val session = EntityInputSession(context)
            session.start(emailInfo(), spy, true)
            session.noteEdit()
            assertNull(session.refresh(false)); assertNull(session.finish(false))
            assertEquals(0, reads)
        }
        KeyboardPrefs.setIncognitoEnabled(context, true)
        KeyboardPrefs.rememberEmail(context, "private@example.com")
        FormMemory.remember(context, "address", "Private Street 12", true)
        KeyboardPrefs.setIncognitoEnabled(context, false)
        assertTrue(KeyboardPrefs.emailSuggestions(context, "").isEmpty())
        assertTrue(FormMemory.suggestions(context, "address", "").isEmpty())
    }

    @Test fun phoneAndIbanMemoryRequireOptInAndMasterToggleStopsSuggestions() {
        FormMemory.remember(context, "phone", "+49 711 1234567", true)
        assertTrue(FormMemory.suggestions(context, "phone", "").isEmpty())
        FormMemory.setSensitiveEntityEnabled(context, "phone", true)
        FormMemory.setSensitiveEntityEnabled(context, "iban", true)
        FormMemory.remember(context, "phone", "+49 711 1234567", true)
        FormMemory.remember(context, "iban", "DE89 3704 0044 0532 0130 00", true)
        assertEquals("+49 711 1234567", FormMemory.suggestions(context, "phone", "+49").first())
        assertEquals("DE89370400440532013000", FormMemory.suggestions(context, "iban", "DE89").first())
        KeyboardPrefs.setEntitySuggestionsEnabled(context, false)
        assertTrue(FormMemory.suggestions(context, "phone", "").isEmpty())
    }

    @Test fun addressCaptureSurvivesFieldChangesWithAutomaticLearningEnabled() {
        FormMemory.setEnabled(context, true)
        instrumentation.runOnMainSync {
            val session = EntityInputSession(context)
            val field = editor()
            val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS }
            session.start(info, connection(field), false)
            field.setText("Hauptstraße 42\n70825 Korntal-Münchingen"); field.setSelection(field.text.length)
            session.finish(false)
            session.start(emailInfo(), connection(editor()), false)
            assertEquals("70825", FormMemory.suggestions(context, "postcode", "").first())
        }
    }
}
