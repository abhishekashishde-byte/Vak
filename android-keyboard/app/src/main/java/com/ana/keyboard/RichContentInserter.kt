package com.ana.keyboard

import android.content.ClipDescription
import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo

object RichContentInserter {
    private val imageTypes = setOf("image/gif", "image/png", "image/jpeg", "image/webp", "image/heic", "image/heif")
    fun accepts(info: EditorInfo?, mime: String): Boolean = mime in imageTypes && info?.contentMimeTypes.orEmpty().any { ClipDescription.compareMimeTypes(mime, it) }
    fun insert(connection: InputConnection?, info: EditorInfo?, uri: Uri, mime: String, privateInput: Boolean, label: String): Boolean {
        if (privateInput || uri.scheme != "content" || uri.authority.isNullOrBlank() || !accepts(info, mime)) return false
        return try {
            connection?.commitContent(InputContentInfo(uri, ClipDescription(label, arrayOf(mime)), null), InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null) == true
        } catch (_: Exception) { false }
    }
}
