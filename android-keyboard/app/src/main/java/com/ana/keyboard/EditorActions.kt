package com.ana.keyboard

import android.icu.text.BreakIterator
import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** Commands use the current editor; no private document snapshots or undo history are retained. */
class EditorActions(private val connection: () -> InputConnection?) {
    enum class Direction { LEFT, RIGHT, UP, DOWN }
    var selecting = false
    fun reset() { selecting = false }
    fun move(direction: Direction): Boolean {
        val ic = connection() ?: return false
        ic.finishComposingText()
        // The receiving editor owns visual wrapping; extracted text exposes only hard newlines.
        if (direction == Direction.UP || direction == Direction.DOWN) {
            val code = if (direction == Direction.UP) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
            if (shortcut(code, if (selecting) KeyEvent.META_SHIFT_ON else 0)) return true
        }
        val extracted = try { ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 100_000; hintMaxLines = 1000 }, 0) } catch (_: Exception) { null }
        if (extracted?.text != null && extracted.partialStartOffset < 0 && extracted.partialEndOffset < 0) {
            val text = extracted.text.toString()
            val start = extracted.selectionStart
            val end = extracted.selectionEnd
            if (start in 0..text.length && end in 0..text.length) {
                val target = when {
                    !selecting && start != end && direction == Direction.LEFT -> minOf(start, end)
                    !selecting && start != end && direction == Direction.RIGHT -> maxOf(start, end)
                    direction == Direction.LEFT || direction == Direction.RIGHT -> {
                        val iterator = BreakIterator.getCharacterInstance().apply { setText(text) }
                        (if (direction == Direction.LEFT) iterator.preceding(end) else iterator.following(end)).let { if (it == BreakIterator.DONE) end else it }
                    }
                    else -> {
                        val lineStart = text.lastIndexOf('\n', (end - 1).coerceAtLeast(-1)) + 1
                        val column = end - lineStart
                        if (direction == Direction.UP) {
                            if (lineStart == 0) 0 else {
                                val previousStart = text.lastIndexOf('\n', lineStart - 2) + 1
                                minOf(previousStart + column, lineStart - 1)
                            }
                        } else {
                            val nextStart = text.indexOf('\n', end).let { if (it < 0) text.length else it + 1 }
                            val nextEnd = text.indexOf('\n', nextStart).let { if (it < 0) text.length else it }
                            minOf(nextStart + column, nextEnd)
                        }
                    }
                }
                return ic.setSelection(extracted.startOffset + if (selecting) start else target, extracted.startOffset + target)
            }
        }
        val code = when (direction) {
            Direction.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT; Direction.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
            Direction.UP -> KeyEvent.KEYCODE_DPAD_UP; Direction.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        }
        return shortcut(code, if (selecting) KeyEvent.META_SHIFT_ON else 0)
    }
    fun context(action: Int): Boolean {
        val ic = connection() ?: return false
        ic.finishComposingText()
        val sent = try { ic.performContextMenuAction(action) } catch (_: Exception) { false }
        if (sent) return true
        return when (action) {
            android.R.id.undo -> shortcut(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON)
            android.R.id.redo -> shortcut(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
            else -> false
        }
    }
    private fun shortcut(code: Int, modifiers: Int): Boolean {
        val ic = connection() ?: return false
        val time = SystemClock.uptimeMillis()
        val down = ic.sendKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, code, 0, modifiers))
        val up = ic.sendKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, code, 0, modifiers))
        return down && up
    }
    fun backspace(): Boolean {
        val ic = connection() ?: return false
        ic.finishComposingText()
        if (!ic.getSelectedText(0).isNullOrEmpty()) return ic.commitText("", 1)
        val before = ic.getTextBeforeCursor(128, 0)?.toString() ?: return shortcut(KeyEvent.KEYCODE_DEL, 0)
        if (before.isEmpty()) return true
        val iterator = BreakIterator.getCharacterInstance().apply { setText(before) }
        val start = iterator.preceding(before.length).coerceAtLeast(0)
        return ic.deleteSurroundingText(before.length - start, 0)
    }
}
