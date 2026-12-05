package com.ana.keyboard

import android.content.Context
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlin.math.max

/** Local, bounded imports. No URI/URL from a background can start a network player. */
object KeyboardMediaStore {
    const val MAX_BYTES = 32 * 1024 * 1024
    const val MAX_VIDEO_MS = 30_000L
    private const val PREFIX = "ana-background:"
    data class Media(val reference: String, val kind: String, val file: File)
    fun directory(context: Context) = File(context.noBackupFilesDir, "keyboard-backgrounds").apply { mkdirs() }
    fun localFile(context: Context, reference: String): File? {
        if (!reference.startsWith(PREFIX)) return null
        val name = reference.removePrefix(PREFIX)
        if (!Regex("[a-f0-9-]{36}\\.(gif|mp4|image)").matches(name)) return null
        return File(directory(context), name).takeIf { it.isFile && it.length() in 1..MAX_BYTES.toLong() }
    }
    fun kind(reference: String): String = when {
        reference.endsWith(".mp4") && reference.startsWith(PREFIX) -> "video"
        reference.endsWith(".gif") && reference.startsWith(PREFIX) -> "gif"
        else -> "image"
    }
    fun import(context: Context, uri: Uri): Media {
        require(uri.scheme == "content") { "Choose a local file with Android's file picker." }
        return context.contentResolver.openInputStream(uri)?.use { importStream(context, it) }
            ?: error("The selected file could not be opened.")
    }
    /** Used by the picker and instrumented fixtures; always validates actual bytes. Call on a worker. */
    fun importStream(context: Context, input: InputStream): Media {
        val pending = File(directory(context), UUID.randomUUID().toString() + ".pending")
        try {
            pending.outputStream().use { output ->
                val buffer = ByteArray(32 * 1024); var total = 0
                while (true) {
                    val count = input.read(buffer); if (count < 0) break
                    total += count
                    require(total <= MAX_BYTES) { "Background files must be 32 MB or smaller." }
                    output.write(buffer, 0, count)
                }
                require(total > 0) { "The selected file is empty." }
                output.fd.sync()
            }
            val header = pending.inputStream().use { stream ->
                val bytes = ByteArray(12)
                val count = stream.read(bytes)
                if (count < 0) ByteArray(0) else bytes.copyOf(count)
            }
            val mp4 = header.size >= 12 && String(header, 4, 4, Charsets.US_ASCII) == "ftyp"
            val extension: String
            if (mp4) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(pending.absolutePath)
                    val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    require(duration in 1..MAX_VIDEO_MS && width > 0 && height > 0 && max(width, height) <= 1920 && width.toLong() * height <= 1920L * 1080) {
                        "Choose an MP4 up to 30 seconds and 1920 × 1080 (portrait is supported)."
                    }
                    val frame = retriever.getFrameAtTime(0)
                    require(frame != null) { "This video cannot be decoded on this device." }
                    frame.recycle()
                } finally { retriever.release() }
                extension = "mp4"
            } else {
                val decoded = ImageDecoder.decodeDrawable(ImageDecoder.createSource(pending)) { decoder, info, _ ->
                    val w = info.size.width; val h = info.size.height
                    require(w in 1..4096 && h in 1..4096 && w.toLong() * h <= 16_000_000) { "Image dimensions are too large." }
                    val scale = minOf(1f, 1200f / w, 700f / h)
                    decoder.setTargetSize(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                (decoded as? android.graphics.drawable.AnimatedImageDrawable)?.stop()
                extension = if (header.size >= 6 && String(header, 0, 6, Charsets.US_ASCII) in setOf("GIF87a", "GIF89a")) "gif" else "image"
            }
            val file = File(directory(context), pending.nameWithoutExtension + "." + extension)
            check(pending.renameTo(file)) { "The background could not be saved." }
            return Media(PREFIX + file.name, if (extension == "mp4") "video" else extension, file)
        } finally { pending.delete() }
    }
    fun select(context: Context, media: Media) {
        val old = localFile(context, KeyboardPrefs.backgroundUri(context))
        KeyboardPrefs.setBackgroundPreset(context, "none")
        KeyboardPrefs.setBackgroundUri(context, media.reference)
        if (old != media.file) old?.delete()
        directory(context).listFiles()?.filter { it != media.file }?.forEach { it.delete() }
    }
    fun clear(context: Context) {
        KeyboardPrefs.setBackgroundUri(context, "")
        directory(context).listFiles()?.forEach { it.delete() }
    }
}
