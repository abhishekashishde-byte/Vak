package com.ana.keyboard

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** Preview a real editor selection; deletion happens only on release after revalidation. */
class WordDeleteController private constructor(
    val connection: InputConnection,
    private val anchor: Int,
    private val before: String
) {
    private var selected = 0
    private var valid = true

    fun selectWords(words: Int) {
        if (!valid) return
        val length = WordDeletePolicy.selectionLength(before, words)
        if (connection.setSelection(anchor - length, anchor)) selected = length else valid = false
    }

    fun finish(commit: Boolean): Boolean {
        val extracted = connection.getExtractedText(ExtractedTextRequest(), 0) ?: return false
        val start = extracted.startOffset + extracted.selectionStart
        val end = extracted.startOffset + extracted.selectionEnd
        if (start != anchor - selected || end != anchor) return false
        if (commit && valid && selected > 0 && connection.getSelectedText(0)?.toString() == before.takeLast(selected)) {
            return connection.commitText("", 1)
        }
        connection.setSelection(anchor, anchor)
        return false
    }

    companion object {
        fun begin(connection: InputConnection): WordDeleteController? {
            val extracted = connection.getExtractedText(ExtractedTextRequest(), 0) ?: return null
            if (extracted.selectionStart < 0 || extracted.selectionStart != extracted.selectionEnd) return null
            val anchor = extracted.startOffset + extracted.selectionEnd
            val before = connection.getTextBeforeCursor(2048, 0)?.toString() ?: return null
            if (before.isEmpty() || !connection.setSelection(anchor, anchor)) return null
            return WordDeleteController(connection, anchor, before)
        }
    }
}
