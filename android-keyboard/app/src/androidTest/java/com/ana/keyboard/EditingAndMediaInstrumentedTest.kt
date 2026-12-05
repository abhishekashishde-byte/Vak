package com.ana.keyboard

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditingAndMediaInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun connection(field: EditText) = field.onCreateInputConnection(EditorInfo())!!
    @Test fun detachedEditorFallbackSelectionUndoRedoAndEmojiBackspace() {
        instrumentation.runOnMainSync {
            val editor = EditText(context).apply { setText("abc\ndef\nghi"); setSelection(5) }
            val ic = connection(editor)
            // This editor has no window to receive DPAD events. Exercise extracted-text fallback;
            // the active-IME test separately verifies native movement through visual wrapped rows.
            val detached = object : android.view.inputmethod.InputConnectionWrapper(ic, false) {
                override fun sendKeyEvent(event: android.view.KeyEvent) = false
            }
            val actions = EditorActions { detached }
            assertTrue(actions.move(EditorActions.Direction.UP)); assertEquals(1, editor.selectionEnd)
            assertTrue(actions.move(EditorActions.Direction.DOWN)); assertEquals(5, editor.selectionEnd)
            actions.selecting = true
            assertTrue(actions.move(EditorActions.Direction.RIGHT)); assertEquals("e", ic.getSelectedText(0).toString())
            assertTrue(actions.move(EditorActions.Direction.LEFT)); assertEquals(5, editor.selectionEnd)
            actions.selecting = false
            assertTrue(actions.context(android.R.id.selectAll)); assertEquals(editor.text.toString(), ic.getSelectedText(0).toString())
            // Native undo/redo on a real editable, rather than a key-event-only mock.
            editor.setSelection(editor.text.length); ic.commitText("!", 1)
            assertTrue(actions.context(android.R.id.undo)); assertEquals("abc\ndef\nghi", editor.text.toString())
            assertTrue(actions.context(android.R.id.redo)); assertEquals("abc\ndef\nghi!", editor.text.toString())
            editor.setText("hi👍🏽"); editor.setSelection(editor.text.length)
            assertTrue(actions.backspace()); assertEquals("hi", editor.text.toString())
            editor.setText("hi👨‍👩‍👦"); editor.setSelection(editor.text.length)
            assertTrue(actions.backspace()); assertEquals("hi", editor.text.toString())
        }
    }
    @Test fun unsupportedEditorsAndRichContentFailuresAreHonest() {
        instrumentation.runOnMainSync {
            var commits = 0
            val rejected = object : BaseInputConnection(View(context), false) {
                override fun performContextMenuAction(id: Int) = false
                override fun sendKeyEvent(event: android.view.KeyEvent) = false
                override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?): Boolean { commits++; return false }
            }
            assertFalse(EditorActions { rejected }.context(android.R.id.copy))
            assertFalse(EditorActions { rejected }.context(android.R.id.undo))
            val info = EditorInfo().apply { contentMimeTypes = arrayOf("image/*") }
            val uri = Uri.parse("content://com.ana.keyboard.gifs/1234")
            assertFalse(RichContentInserter.insert(rejected, info, uri, "image/gif", true, "GIF")); assertEquals(0, commits)
            assertFalse(RichContentInserter.insert(rejected, info, Uri.parse("https://example.com/image.gif"), "image/gif", false, "GIF")); assertEquals(0, commits)
            info.contentMimeTypes = arrayOf("text/plain")
            assertFalse(RichContentInserter.insert(rejected, info, uri, "image/gif", false, "GIF")); assertEquals(0, commits)
            info.contentMimeTypes = arrayOf("image/*")
            assertFalse(RichContentInserter.insert(rejected, info, uri, "image/gif", false, "GIF")); assertEquals(1, commits)
        }
    }
    @Test fun supportedContentCarriesReadGrantAndLocalGifProviderWorksOffline() {
        val bytes = android.util.Base64.decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7", android.util.Base64.DEFAULT)
        val uri = GifCache.put(context, bytes)
        assertArrayEquals(bytes, context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        assertNull(GifCache.file(context, Uri.parse("content://com.ana.keyboard.gifs/../../secret")))
        var failed = false
        try { context.contentResolver.openFileDescriptor(uri, "rw")?.close() } catch (_: Exception) { failed = true }
        assertTrue(failed)
        instrumentation.runOnMainSync {
            val receiver = object : BaseInputConnection(View(context), false) {
                override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
                    assertEquals(uri, inputContentInfo.contentUri)
                    assertEquals(InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, flags)
                    assertEquals("image/gif", inputContentInfo.description.getMimeType(0))
                    return true
                }
            }
            assertTrue(RichContentInserter.insert(receiver, EditorInfo().apply { contentMimeTypes = arrayOf("*/*") }, uri, "image/gif", false, "GIF"))
        }
    }
    @Test fun drawerSearchKeysOperateInsideTheImeAndEmojiRecentsRespectPrivacy() {
        fun all(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()
        instrumentation.runOnMainSync {
            var query = ""
            val search = DrawerSearchView(context, "Search") { query = it }
            all(search).filterIsInstance<TextView>().first { it.text == "Search" }.performClick()
            for (letter in listOf("c", "a", "t")) all(search).filterIsInstance<Button>().first { it.text == letter }.performClick()
            assertEquals("cat", query)
            all(search).filterIsInstance<Button>().first { it.text == "⌫" }.performClick()
            assertEquals("ca", query)
            KeyboardPrivacySession.protectedInput = false; KeyboardPrefs.setIncognitoEnabled(context, false)
            KeyboardPrefs.rememberEmoji(context, "👍🏽")
            assertEquals("👍🏽", KeyboardPrefs.recentEmoji(context).first())
            KeyboardPrivacySession.protectedInput = true
            KeyboardPrefs.rememberEmoji(context, "🐱")
            assertEquals("👍🏽", KeyboardPrefs.recentEmoji(context).first())
            KeyboardPrivacySession.protectedInput = false
            KeyboardPrefs.setIncognitoEnabled(context, true); KeyboardPrefs.rememberEmoji(context, "🌍")
            assertEquals("👍🏽", KeyboardPrefs.recentEmoji(context).first())
            KeyboardPrefs.setIncognitoEnabled(context, false)
            val panel = EmojiPanelView(context)
            assertTrue(all(panel).filterIsInstance<Button>().any { it.text == "⌫" })
            assertTrue(all(panel).filterIsInstance<Button>().any { it.text == "Food" })
        }
    }
}
