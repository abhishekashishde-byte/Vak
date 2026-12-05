package com.ana.keyboard

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.InputStream
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

/** Optional fixed, licensed data download. Never accepts user/server supplied executable/model URLs. */
object LocalModelStore {
    const val FILE_NAME = "qwen2.5-1.5b-instruct-q4_k_m.gguf"
    const val BYTES = 1117320736L
    const val SHA256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e"
    const val REVISION = "dd26da440ef0330c47919d1ecae0966d24022222"
    const val MODEL_URL = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/$REVISION/$FILE_NAME"
    const val LICENSE_URL = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/blob/main/LICENSE"
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val cancellation = AtomicBoolean(false)
    @Volatile private var connection: HttpsURLConnection? = null
    @Volatile var busy = false; private set
    @Volatile var status = "Model not checked"; private set
    @Volatile private var verified: File? = null
    @Volatile private var verifiedModified = 0L
    @Volatile var progress = 0; private set

    fun file(context: Context) = File(File(context.noBackupFilesDir, "local-writing"), FILE_NAME)
    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }
    private fun publish(message: String) { status = message; main.post { listeners.forEach { it() } } }
    fun ready(context: Context): Boolean = file(context).let { it == verified && it.length() == BYTES && it.lastModified() == verifiedModified }
    fun hardwareIssue(context: Context): String? {
        if (!android.os.Process.is64Bit() || Build.SUPPORTED_64_BIT_ABIS.none { it == "arm64-v8a" || it == "x86_64" }) return "Local writing requires 64-bit ARM or x86 Android. Typing remains available."
        val memory = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        if (memory.totalMem < 3500L * 1024 * 1024) return "Local writing needs a device with at least 4 GB RAM."
        if (memory.lowMemory || memory.availMem < 1600L * 1024 * 1024) return "Not enough available RAM for local writing. Close other apps and try again."
        return null
    }
    @Synchronized fun open(context: Context): ParcelFileDescriptor {
        check(ready(context)) { "Download and verify the optional model in Local writing settings first." }
        return ParcelFileDescriptor.open(file(context), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    @Synchronized fun check(context: Context) {
        if (busy) return
        val app = context.applicationContext
        busy = true
        publish("Checking model integrity…")
        worker.execute {
            try {
                val f = file(app)
                if (!f.isFile) { verified = null; publish("Optional model not installed • 1.12 GB download") }
                else { f.inputStream().use { verify(it, BYTES, SHA256) }; verifiedModified = f.lastModified(); verified = f; publish("Verified • Qwen 1.5B Q4 • English/German • runs locally") }
            } catch (_: Exception) { verified = null; publish("Model integrity check failed • existing file retained • download again") }
            finally { busy = false; main.post { listeners.forEach { it() } } }
        }
    }
    @Synchronized fun download(context: Context, consent: Boolean) {
        check(consent) { "A model download requires explicit consent." }
        if (busy) return
        val app = context.applicationContext
        val problem = hardwareIssue(app)
        if (problem != null) { publish(problem); return }
        if (app.noBackupFilesDir.usableSpace < BYTES + 768L * 1024 * 1024) { publish("Free at least 2 GB of storage before downloading."); return }
        busy = true; cancellation.set(false); progress = 0
        publish("Downloading optional model • 0% • no keyboard text is sent")
        worker.execute {
            val destination = file(app)
            destination.parentFile!!.mkdirs()
            val partial = File(destination.parentFile, "$FILE_NAME.partial")
            try {
                partial.delete()
                openDownload().inputStream.use { input ->
                    partial.outputStream().use { output ->
                        val digest = MessageDigest.getInstance("SHA-256")
                        val buffer = ByteArray(64 * 1024)
                        var received = 0L
                        val deadline = android.os.SystemClock.elapsedRealtime() + 15 * 60_000
                        while (true) {
                            check(!cancellation.get()) { "Model download cancelled." }
                            check(android.os.SystemClock.elapsedRealtime() < deadline) { "Model download timed out." }
                            val n = input.read(buffer)
                            if (n < 0) break
                            received += n
                            check(received <= BYTES) { "Model exceeded its expected size." }
                            output.write(buffer, 0, n); digest.update(buffer, 0, n)
                            val percent = (received * 100 / BYTES).toInt()
                            if (percent != progress) { progress = percent; publish("Downloading optional model • $percent% • no keyboard text is sent") }
                        }
                        check(received == BYTES && digest.digest().hex() == SHA256) { "Model download failed its SHA-256/size check." }
                        output.fd.sync()
                    }
                }
                check(!cancellation.get()) { "Model download cancelled." }
                check(partial.inputStream().use { input -> val magic = ByteArray(4); input.read(magic) == 4 && magic.contentEquals(byteArrayOf(71, 71, 85, 70)) }) { "Invalid model format." }
                // Replacement is atomic, and only occurs after all validation succeeds.
                Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                verifiedModified = destination.lastModified(); verified = destination
                publish("Verified model installed • Local tools are ready • no automatic cloud fallback")
            } catch (error: Exception) { publish(error.message ?: "Model download failed; previous model retained.") }
            finally { connection?.disconnect(); connection = null; partial.delete(); busy = false; main.post { listeners.forEach { it() } } }
        }
    }
    fun cancelDownload() { cancellation.set(true); connection?.disconnect() }
    @Synchronized fun remove(context: Context) {
        if (busy) return
        verified = null
        file(context).delete()
        publish("Optional model removed. Saved keyboard data is unchanged.")
    }
    private fun openDownload(): HttpsURLConnection {
        var url = URL(MODEL_URL)
        repeat(6) {
            check(!cancellation.get()) { "Model download cancelled." }
            check(url.protocol == "https" && allowedHost(url.host)) { "Untrusted model redirect." }
            val c = (url.openConnection() as HttpsURLConnection).apply {
                instanceFollowRedirects = false; connectTimeout = 30_000; readTimeout = 60_000
                setRequestProperty("Accept-Encoding", "identity")
            }
            connection = c
            when (c.responseCode) {
                200 -> { check(c.contentLengthLong < 0 || c.contentLengthLong == BYTES) { "Unexpected model size." }; return c }
                301, 302, 303, 307, 308 -> { val next = c.getHeaderField("Location") ?: error("Missing model redirect."); c.disconnect(); url = URL(url, next) }
                else -> { val code = c.responseCode; c.disconnect(); error("Model host returned $code. Try again later.") }
            }
        }
        error("Too many model redirects.")
    }
    internal fun allowedHost(host: String) = host == "huggingface.co" || host.endsWith(".huggingface.co") || host == "hf.co" || host.endsWith(".hf.co")
    internal fun verify(input: InputStream, expectedBytes: Long, expectedHash: String) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var count = 0L
        var magic = ByteArray(0)
        while (true) {
            val n = input.read(buffer); if (n < 0) break
            if (count == 0L) magic = buffer.copyOf(n.coerceAtMost(4))
            count += n; check(count <= expectedBytes) { "Invalid model size." }; digest.update(buffer, 0, n)
        }
        check(count == expectedBytes && digest.digest().hex() == expectedHash && magic.contentEquals(byteArrayOf(71, 71, 85, 70))) { "Model integrity check failed." }
    }
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }
}
