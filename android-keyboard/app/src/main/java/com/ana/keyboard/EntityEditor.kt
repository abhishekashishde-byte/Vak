package com.ana.keyboard

import android.view.inputmethod.InputConnection

/** Bounded field/token operations; replacing an email never leaves an old suffix behind. */
object EntityEditor {
    fun readField(connection: InputConnection, max: Int = 513): String? {
        val before = connection.getTextBeforeCursor(max, 0)?.toString() ?: return null
        val after = connection.getTextAfterCursor(max, 0)?.toString() ?: return null
        val selected = connection.getSelectedText(0)?.toString().orEmpty()
        if (before.length >= max || after.length >= max || before.length + selected.length + after.length > 512) return null
        return before + selected + after
    }

    fun emailAtCursor(connection: InputConnection): String? {
        val before = connection.getTextBeforeCursor(320, 0)?.toString().orEmpty()
        val after = connection.getTextAfterCursor(320, 0)?.toString().orEmpty()
        val left = before.trimEnd(' ', '.', ',', ';', ')', ']', '>').takeLastWhile(::emailCharacter)
        val right = if (before.lastOrNull()?.let(::emailCharacter) == true && before.lastOrNull() != '.') after.takeWhile(::emailCharacter) else ""
        return EmailSuggestionPolicy.normalizeEmail(left + right)
    }

    fun replace(connection: InputConnection, value: String, wholeField: Boolean): Boolean {
        val before = connection.getTextBeforeCursor(513, 0)?.toString() ?: return false
        val after = connection.getTextAfterCursor(513, 0)?.toString() ?: return false
        if (wholeField && (before.length >= 513 || after.length >= 513)) return false
        val left = if (wholeField) before else before.takeLastWhile(::emailCharacter)
        val right = if (wholeField) after else after.takeWhile(::emailCharacter)
        connection.beginBatchEdit()
        return try {
            connection.finishComposingText()
            if (!connection.deleteSurroundingText(left.length, right.length)) false else connection.commitText(value, 1)
        } finally { connection.endBatchEdit() }
    }

    fun emailCharacter(c: Char): Boolean = c.isLetterOrDigit() || c in ".!#$%&'*+/=?^_`{|}~-@"
}
