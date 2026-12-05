package com.ana.keyboard

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

/** Local, short-lived, read-only media. Reading a grant never initiates a network request. */
object GifCache {
    const val MAX_BYTES = 12 * 1024 * 1024
    private const val MAX_AGE_MS = 30 * 60 * 1000L
    private fun directory(context: Context) = File(context.cacheDir, "shared-gifs").apply { mkdirs() }
    fun put(context: Context, bytes: ByteArray): Uri {
        require(bytes.size in 10..MAX_BYTES && String(bytes, 0, 6, Charsets.US_ASCII) in setOf("GIF87a", "GIF89a")) { "Invalid GIF" }
        val width = (bytes[6].toInt() and 255) or ((bytes[7].toInt() and 255) shl 8)
        val height = (bytes[8].toInt() and 255) or ((bytes[9].toInt() and 255) shl 8)
        require(width in 1..4096 && height in 1..4096) { "Invalid GIF dimensions" }
        require(android.graphics.Movie.decodeByteArray(bytes, 0, bytes.size) != null) { "Unreadable GIF" }
        val dir = directory(context)
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.forEachIndexed { index, file ->
            if (index >= 11 || ClipboardPolicy.expired(file.lastModified(), MAX_AGE_MS, System.currentTimeMillis())) file.delete()
        }
        val token = UUID.randomUUID().toString().replace("-", "")
        val file = File(dir, token + ".gif")
        file.outputStream().use { it.write(bytes) }
        return Uri.parse("content://com.ana.keyboard.gifs/$token")
    }
    fun file(context: Context, uri: Uri): File? {
        if (uri.scheme != "content" || uri.authority != "com.ana.keyboard.gifs" || uri.pathSegments.size != 1) return null
        val token = uri.lastPathSegment?.takeIf { it.matches(Regex("[a-f0-9]{32}")) } ?: return null
        val file = File(directory(context), token + ".gif")
        if (!file.isFile) return null
        if (ClipboardPolicy.expired(file.lastModified(), MAX_AGE_MS, System.currentTimeMillis())) { file.delete(); return null }
        return file
    }
}

class GifContentProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/gif"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("GIF content is read-only")
        val file = context?.let { GifCache.file(it, uri) } ?: throw FileNotFoundException("GIF expired or unavailable")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
