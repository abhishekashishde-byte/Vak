package com.ana.keyboard

import android.content.*
import android.os.*
import java.io.Closeable

/** One local request; cancellation/field loss never retries through another engine. */
class LocalWriterClient(private val context: Context) : Closeable {
    data class Result(val text: String, val error: String, val elapsedMs: Long = 0, val pssKb: Long = 0, val internetGranted: Boolean = false, val peakRssKb: Long = 0)
    private val main = Handler(Looper.getMainLooper())
    private var endpoint: Messenger? = null
    private var bound = false
    private var finished = false
    private var callback: ((Result) -> Unit)? = null
    private var prompt = ""
    private var budget = 128
    private val timeout = Runnable { complete(Result("", "Local writing timed out. Original text retained.")) }
    private val replies = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == LocalWriterService.RESULT) complete(Result(msg.data.getString("text").orEmpty(),
                msg.data.getString("error").orEmpty(), msg.data.getLong("elapsed"), msg.data.getLong("pssKb"), msg.data.getBoolean("internet"), msg.data.getLong("peakRssKb")))
        }
    })
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (finished) return
            endpoint = Messenger(binder)
            try {
                LocalModelStore.open(context).use { fd ->
                    endpoint!!.send(Message.obtain(null, LocalWriterService.GENERATE).apply {
                        replyTo = replies
                        data = Bundle().apply { putParcelable("model", fd); putByteArray("prompt", prompt.toByteArray(Charsets.UTF_8)); putInt("budget", budget) }
                    })
                }
                prompt = ""
            } catch (error: Exception) { complete(Result("", error.message ?: "Local model unavailable.")) }
        }
        override fun onServiceDisconnected(name: ComponentName) { complete(Result("", "Local runtime stopped. Original text retained.")) }
        override fun onBindingDied(name: ComponentName) { complete(Result("", "Local runtime was closed. Try again.")) }
        override fun onNullBinding(name: ComponentName) { complete(Result("", "Local runtime unavailable.")) }
    }
    fun start(prompt: String, budget: Int = 128, callback: (Result) -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        check(!bound && this.callback == null && !finished)
        this.callback = callback; this.prompt = prompt; this.budget = budget
        val problem = LocalModelStore.hardwareIssue(context)
        if (problem != null) { complete(Result("", problem)); return }
        if (!LocalModelStore.ready(context)) { complete(Result("", "Install/verify the optional model in Local writing settings.")); return }
        try {
            bound = context.bindService(Intent(context, LocalWriterService::class.java), connection, Context.BIND_AUTO_CREATE)
            if (!bound) complete(Result("", "Android could not start the local writing service."))
            else main.postDelayed(timeout, 210_000)
        } catch (_: Exception) { complete(Result("", "Local writing service unavailable on this device.")) }
    }
    private fun complete(result: Result) {
        if (finished) return
        val done = callback
        close()
        done?.invoke(result)
    }
    override fun close() {
        if (finished) return
        finished = true; prompt = ""; callback = null
        main.removeCallbacks(timeout)
        try { endpoint?.send(Message.obtain(null, LocalWriterService.CANCEL)) } catch (_: Exception) {}
        endpoint = null
        if (bound) { bound = false; try { context.unbindService(connection) } catch (_: Exception) {} }
    }
}
