package com.ana.keyboard

import android.view.inputmethod.InputConnection
import android.view.inputmethod.ExtractedTextRequest

/** Snapshot all text that could be replaced, selection, cursor surroundings and session. */
class LocalWritingTarget(private val connection: InputConnection, private val epoch: Long, val source: String, private val selected: Boolean) {
    private val before = connection.getTextBeforeCursor(source.length + 64, 0)?.toString()
    private val selection = connection.getSelectedText(0)?.toString().orEmpty()
    private val after = connection.getTextAfterCursor(256, 0)?.toString()
    private val cursor = cursorPosition()
    private fun cursorPosition(): Pair<Int, Int>? = connection.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = source.length + 512; hintMaxLines = 12 }, 0)?.let {
        (it.startOffset + it.selectionStart) to (it.startOffset + it.selectionEnd)
    }
    fun unchanged(current: InputConnection?, currentEpoch: Long): Boolean = current === connection && epoch == currentEpoch &&
        cursor != null && cursor == cursorPosition() &&
        before != null && after != null && before == connection.getTextBeforeCursor(source.length + 64, 0)?.toString() &&
        after == connection.getTextAfterCursor(256, 0)?.toString() && selection == connection.getSelectedText(0)?.toString().orEmpty() &&
        (if (selected) selection == source else selection.isEmpty() && before.endsWith(source))
    fun apply(current: InputConnection?, currentEpoch: Long, replacement: String): Boolean {
        if (!unchanged(current, currentEpoch)) return false
        if (selected) return connection.commitText(replacement, 1)
        // Select the old passage before commit rather than deleting it first.
        // An editor that rejects commitText must retain the user's original text.
        val extracted = connection.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = source.length + 512; hintMaxLines = 12 }, 0) ?: return false
        val text = extracted.text?.toString() ?: return false
        val cursor = extracted.selectionStart
        if (cursor != extracted.selectionEnd || cursor < source.length || cursor > text.length ||
            text.substring(cursor - source.length, cursor) != source) return false
        val absoluteCursor = extracted.startOffset + cursor
        connection.beginBatchEdit()
        return try {
            connection.finishComposingText()
            if (!connection.setSelection(absoluteCursor - source.length, absoluteCursor)) false
            else if (connection.getSelectedText(0)?.toString() != source) { connection.setSelection(absoluteCursor, absoluteCursor); false }
            else if (connection.commitText(replacement, 1)) true
            else { connection.setSelection(absoluteCursor, absoluteCursor); false }
        } finally { connection.endBatchEdit() }
    }
}
