package com.ana.keyboard

import android.view.inputmethod.InputConnection

/** A delayed result must never overwrite a new field, selection or text typed after recording. */
class VoiceEditorTarget(private val connection: InputConnection, private val epoch: Long) {
    private val before = connection.getTextBeforeCursor(256, 0)?.toString()
    private val selected = connection.getSelectedText(0)?.toString().orEmpty()
    private val after = connection.getTextAfterCursor(256, 0)?.toString()
    fun unchanged(current: InputConnection?, currentEpoch: Long): Boolean =
        current === connection && currentEpoch == epoch &&
            before != null && after != null &&
            current.getTextBeforeCursor(256, 0)?.toString() == before &&
            current.getSelectedText(0)?.toString().orEmpty() == selected &&
            current.getTextAfterCursor(256, 0)?.toString() == after
    fun insert(text: String): Boolean = connection.commitText(text, 1)
}
