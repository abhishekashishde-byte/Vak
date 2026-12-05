package com.ana.keyboard

/** UTF-16 offsets for InputConnection, stepping by Unicode code point to preserve emoji. */
object WordDeletePolicy {
    fun selectionLength(beforeCursor: String, words: Int): Int {
        var start = beforeCursor.length
        repeat(words.coerceIn(0, 40)) {
            while (start > 0 && Character.isWhitespace(beforeCursor.codePointBefore(start))) {
                start -= Character.charCount(beforeCursor.codePointBefore(start))
            }
            while (start > 0) {
                val code = beforeCursor.codePointBefore(start)
                if (Character.isWhitespace(code) || wordPart(code)) break
                start -= Character.charCount(code)
            }
            while (start > 0 && wordPart(beforeCursor.codePointBefore(start))) {
                start -= Character.charCount(beforeCursor.codePointBefore(start))
            }
        }
        return beforeCursor.length - start
    }
    private fun wordPart(code: Int): Boolean = Character.isLetterOrDigit(code) || code == 39 || code == 8217 || code == 95 ||
        when (Character.getType(code)) {
            Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }
}
