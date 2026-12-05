package com.ana.keyboard

import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean

/** Keeps the status truthful for the whole operation, including requests lasting >3 seconds. */
object CloudActivity {
    private val ai = AtomicInteger()
    private val sync = AtomicInteger()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    val aiActive: Boolean get() = ai.get() > 0
    val syncActive: Boolean get() = sync.get() > 0
    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }
    fun beginAi() { ai.incrementAndGet(); changed() }
    fun endAi() { ai.decrementAndGet(); changed() }
    fun beginSync() { sync.incrementAndGet(); changed() }
    fun endSync() { sync.decrementAndGet(); changed() }
    private fun changed() { listeners.forEach { listener -> runCatching { listener() } } }
}

/** A queued request must release its status even if service shutdown cancels it. */
internal class CloudRequest(private val work: () -> Unit) : Runnable {
    private val finished = AtomicBoolean(false)
    init { CloudActivity.beginAi() }
    override fun run() { try { work() } finally { finish() } }
    fun finish() { if (finished.compareAndSet(false, true)) CloudActivity.endAi() }
}
