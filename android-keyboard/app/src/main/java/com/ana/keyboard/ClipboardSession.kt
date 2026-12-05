package com.ana.keyboard

import android.content.ClipboardManager
import android.content.Context
import android.os.Handler

data class ClipboardSnapshot(
    val text: String = "", val label: String = "", val copiedAt: Long,
    val sensitive: Boolean = false, val imageUri: String = "", val imageMime: String = ""
)

/** OTP content is volatile only. A content-free copy timestamp prevents restart re-capture. */
class ClipboardSession(
    private val context: Context,
    private val handler: Handler,
    private val read: () -> ClipboardSnapshot?,
    private val clearMatching: (ClipboardSnapshot) -> Unit,
    private val changed: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis
) {
    var quick: ClipboardSnapshot? = null; private set
    var otp: String? = null; private set
    private var expiring: ClipboardSnapshot? = null
    private val cleanup = Runnable { expire(); changed() }

    fun capture(access: ClipboardPolicy.Access) {
        quick = null; otp = null
        // Expiry is allowed even after hiding the IME; collection is not.
        expire()
        if (access == ClipboardPolicy.Access.NONE) return
        val clip = try { read() } catch (_: Exception) { null } ?: return
        if (KeyboardPrefs.isDismissedClipboardTimestamp(context, clip.copiedAt) && !KeyboardPrefs.isOtpClipboardTimestamp(context, clip.copiedAt)) return
        val code = ClipboardPolicy.otpCode(clip.text, clip.label, access == ClipboardPolicy.Access.OTP_ONLY)
        val marked = KeyboardPrefs.isOtpClipboardTimestamp(context, clip.copiedAt)
        if (code != null || marked || ClipboardPolicy.containsOtp(clip.text, clip.label)) {
            KeyboardPrefs.markOtpClipboard(context, clip.copiedAt, clip.text)
            expiring = clip
            if (ClipboardPolicy.expired(clip.copiedAt, ClipboardPolicy.OTP_TTL_MS, now())) {
                clearMatching(clip); expiring = null
            } else if (code != null) {
                quick = clip; otp = code
            }
        } else if (access == ClipboardPolicy.Access.NORMAL && !clip.sensitive) {
            if (clip.imageUri.isNotBlank()) quick = clip
            else if (clip.text.isNotBlank() && !ClipboardPolicy.expired(clip.copiedAt, ClipboardPolicy.HISTORY_TTL_MS, now())) {
                val bounded = clip.copy(text = ClipboardPolicy.boundedText(clip.text))
                quick = bounded
                KeyboardPrefs.rememberClipboard(context, bounded.text, clip.copiedAt)
            }
        }
        schedule()
    }

    fun expire() {
        val time = now()
        expiring?.let { clip ->
            if (ClipboardPolicy.expired(clip.copiedAt, ClipboardPolicy.OTP_TTL_MS, time)) {
                clearMatching(clip); expiring = null
                if (quick?.copiedAt == clip.copiedAt) { otp = null; quick = null }
            }
        }
        val value = quick
        if (value != null && ClipboardPolicy.expired(value.copiedAt, if (otp != null) ClipboardPolicy.OTP_TTL_MS else ClipboardPolicy.HISTORY_TTL_MS, time)) {
            quick = null; otp = null
        }
        KeyboardPrefs.clipboardItems(context) // Removes expired records from cache AND encrypted persistence.
        schedule()
    }

    fun expireQuickIfNeeded() {
        val clip = quick ?: return
        if (ClipboardPolicy.expired(clip.copiedAt, if (otp != null) ClipboardPolicy.OTP_TTL_MS else ClipboardPolicy.HISTORY_TTL_MS, now())) expire()
    }
    fun hide() { quick = null; otp = null }
    fun close() { handler.removeCallbacks(cleanup); quick = null; otp = null; expiring = null }
    private fun schedule() {
        handler.removeCallbacks(cleanup)
        val deadlines = KeyboardPrefs.clipboardItems(context).filterNot { it.pinned }.map { it.createdAt + ClipboardPolicy.HISTORY_TTL_MS }.toMutableList()
        expiring?.let { deadlines += it.copiedAt + ClipboardPolicy.OTP_TTL_MS }
        deadlines.minOrNull()?.let { handler.postDelayed(cleanup, (it - now()).coerceAtLeast(1)) }
    }

    companion object {
        /** Restart cleanup uses metadata only, including when a private field forbids reading text. */
        fun cleanupPersistedOtp(context: Context, manager: ClipboardManager, now: Long = System.currentTimeMillis()) {
            try {
                val description = manager.primaryClipDescription ?: return
                if (KeyboardPrefs.isOtpClipboardTimestamp(context, description.timestamp) &&
                    ClipboardPolicy.expired(description.timestamp, ClipboardPolicy.OTP_TTL_MS, now) &&
                    manager.primaryClipDescription?.timestamp == description.timestamp) manager.clearPrimaryClip()
            } catch (_: Exception) { }
        }
        fun read(manager: ClipboardManager): ClipboardSnapshot? {
            val clip = manager.primaryClip ?: return null
            if (clip.itemCount == 0) return null
            val item = clip.getItemAt(0)
            val description = clip.description
            val imageMime = description.filterMimeTypes("image/*")?.firstOrNull().orEmpty()
            return ClipboardSnapshot(
                // Never coerce URIs: doing so can read a provider or perform unexpected I/O.
                text = item.text?.toString().orEmpty(), label = description.label?.toString().orEmpty(),
                copiedAt = description.timestamp,
                sensitive = description.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true,
                imageUri = if (item.uri?.scheme == "content" && imageMime.isNotBlank()) item.uri.toString() else "",
                imageMime = imageMime
            )
        }
        fun clearMatching(manager: ClipboardManager, expected: ClipboardSnapshot) {
            try {
                // Cleanup must not read a newly copied password if the field changed meanwhile.
                val description = manager.primaryClipDescription
                if (description?.timestamp == expected.copiedAt && description.label?.toString().orEmpty() == expected.label) manager.clearPrimaryClip()
            } catch (_: Exception) { /* Android may deny access after the default IME changes. */ }
        }
    }
}
