package com.ana.keyboard

import android.view.inputmethod.InputConnection

/** Snapshot all text that could be replaced, selection, cursor surroundings and session. */
class LocalWritingTarget(private val connection: InputConnection, private val epoch: Long, val source: String, private val selected: Boolean) {
    private val before = connection.getTextBeforeCursor(source.length + 64, 0)?.toString()
    private val selection = connection.getSelectedText(0)?.toString().orEmpty()
    private val after = connection.getTextAfterCursor(256, 0)?.toString()
    fun unchanged(current: InputConnection?, currentEpoch: Long): Boolean = current === connection && epoch == currentEpoch &&
        before != null && after != null && before == connection.getTextBeforeCursor(source.length + 64, 0)?.toString() &&
        after == connection.getTextAfterCursor(256, 0)?.toString() && selection == connection.getSelectedText(0)?.toString().orEmpty() &&
        (if (selected) selection == source else selection.isEmpty() && before.endsWith(source))
    fun apply(current: InputConnection?, currentEpoch: Long, replacement: String): Boolean {
        if (!unchanged(current, currentEpoch)) return false
        connection.beginBatchEdit()
        return try {
            if (!selected && !connection.deleteSurroundingText(source.length, 0)) false
            else connection.commitText(replacement, 1)
        } finally { connection.endBatchEdit() }
    }
}
