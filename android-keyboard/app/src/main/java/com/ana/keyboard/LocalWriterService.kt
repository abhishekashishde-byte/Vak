package com.ana.keyboard

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import java.util.concurrent.Executors

internal object LocalWriterNative {
    val available = try { System.loadLibrary("ana_writer"); true } catch (_: LinkageError) { false }
    external fun generate(fd: Int, prompt: ByteArray, budget: Int): ByteArray
    external fun cancel()
    external fun peakRssKb(): Long
}

/** Bound to the visible IME, not an Activity/AICore session. Android's isolated UID
 * has no application permissions (including INTERNET) and receives one read-only FD.
 * A native crash or memory failure cannot erase data or crash the keyboard process. */
class LocalWriterService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var running = false
    @Volatile private var requestCancelled = false
    private val incoming = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == CANCEL) { requestCancelled = true; if (LocalWriterNative.available) LocalWriterNative.cancel(); return }
            if (msg.what != GENERATE) return
            @Suppress("DEPRECATION") val fd = msg.data.getParcelable<ParcelFileDescriptor>("model")
            val reply = msg.replyTo ?: run { fd?.close(); return }
            if (running || fd == null) { fd?.close(); reply(reply, "", "Local runtime is busy or missing its model.", 0); return }
            val prompt = msg.data.getByteArray("prompt") ?: byteArrayOf()
            val budget = msg.data.getInt("budget", 128)
            if (prompt.size !in 1..6000 || budget !in 1..160) { fd.close(); reply(reply, "", "Invalid local request.", 0); return }
            running = true; requestCancelled = false
            worker.execute {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                val start = SystemClock.elapsedRealtime()
                try {
                    check(!requestCancelled) { "Local request cancelled." }
                    check(checkSelfPermission(android.Manifest.permission.INTERNET) == PackageManager.PERMISSION_DENIED) { "Local runtime was not isolated." }
                    check(LocalWriterNative.available) { "Local runtime could not load on this device." }
                    val result = fd.use { LocalWriterNative.generate(it.fd, prompt, budget).toString(Charsets.UTF_8) }
                    reply(reply, LocalWritingPolicy.output(result), "", SystemClock.elapsedRealtime() - start)
                } catch (error: Throwable) {
                    try { fd.close() } catch (_: Exception) {}
                    reply(reply, "", error.message?.take(240) ?: "Local runtime stopped. Original text retained.", SystemClock.elapsedRealtime() - start)
                } finally { running = false; prompt.fill(0) }
            }
        }
    })
    private fun reply(target: Messenger, output: String, error: String, elapsed: Long) {
        try { target.send(Message.obtain(null, RESULT).apply { data = Bundle().apply {
            putString("text", output); putString("error", error); putLong("elapsed", elapsed)
            putLong("pssKb", Debug.getPss()); putLong("peakRssKb", if (LocalWriterNative.available) LocalWriterNative.peakRssKb() else -1)
            putBoolean("internet", checkSelfPermission(android.Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED)
        } }) } catch (_: RemoteException) {}
    }
    override fun onBind(intent: Intent): IBinder = incoming.binder
    override fun onUnbind(intent: Intent): Boolean { requestCancelled = true; if (LocalWriterNative.available) LocalWriterNative.cancel(); stopSelf(); return false }
    override fun onDestroy() { if (LocalWriterNative.available) LocalWriterNative.cancel(); worker.shutdownNow(); super.onDestroy() }
    companion object { const val GENERATE = 1; const val CANCEL = 2; const val RESULT = 3 }
}
