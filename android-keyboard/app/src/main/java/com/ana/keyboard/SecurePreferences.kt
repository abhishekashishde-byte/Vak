package com.ana.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keystore-backed private preferences. Only ciphertext reaches SharedPreferences.
 * Migration commits and verifies the encrypted destination before deleting legacy values.
 * A locked or corrupt store pauses personal memory; it never falls back to plaintext.
 */
class SecurePreferences private constructor(
    context: Context,
    private val name: String,
    legacyName: String,
    legacyKeys: Set<String>?
) : SharedPreferences {
    private val disk = context.getSharedPreferences(name + "_secure_v1", Context.MODE_PRIVATE)
    private val values = mutableMapOf<String, Any>()
    private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()
    private var cipher: PrivateDataCipher? = null
    @Volatile private var usable = false
    @Volatile private var initializing = true
    val available: Boolean get() = usable && !initializing

    init { io.execute { initialize(context, legacyName, legacyKeys) } }

    private fun initialize(context: Context, legacyName: String, legacyKeys: Set<String>?) {
        try {
            val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = keystore.getKey(KEY_ALIAS, null) as? SecretKey
            // Never replace a missing key when encrypted data already exists.
            val key = existing ?: if (disk.all.isNotEmpty()) {
                error("Private-data key unavailable")
            } else {
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                    init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(256)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true)
                        .build())
                    generateKey()
                }
            }
            cipher = PrivateDataCipher(key)
            disk.all.forEach { (keyName, raw) ->
                require(raw is String) { "Invalid private-data entry" }
                values[keyName] = decode(cipher!!.decrypt(raw, "$name:$keyName"))
            }
            usable = true
            val legacy = context.getSharedPreferences(legacyName, Context.MODE_PRIVATE)
            val old = legacy.all.filter { (keyName, _) -> legacyKeys == null || keyName in legacyKeys }
            if (old.isNotEmpty()) {
                val destination = edit()
                old.forEach { (keyName, value) ->
                    if (!values.containsKey(keyName) && value != null) destination.putValue(keyName, value)
                }
                check(destination.commit()) { "Private-data migration could not be committed" }
                // Verify the exact bytes persisted before clearing any legacy source.
                old.keys.forEach { keyName ->
                    val encrypted = disk.getString(keyName, null) ?: error("Migration destination missing")
                    check(decode(cipher!!.decrypt(encrypted, "$name:$keyName")) == values[keyName])
                }
                check(legacy.edit().also { editor -> old.keys.forEach { editor.remove(it) } }.commit())
            }
        } catch (_: Exception) {
            synchronized(this) { usable = false; values.clear() }
            // Original files and Keystore entries are deliberately retained for recovery.
        } finally {
            initializing = false
            stateChanged()
        }
    }

    @Synchronized override fun getAll(): MutableMap<String, *> = if (available) {
        values.mapValues { (_, value) -> if (value is Set<*>) value.toSet() else value }.toMutableMap()
    } else mutableMapOf<String, Any>()
    @Synchronized override fun getString(key: String?, defValue: String?): String? = if (available) values[key] as? String ?: defValue else defValue
    @Synchronized override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        if (available) (values[key] as? Set<*>)?.filterIsInstance<String>()?.toMutableSet() ?: defValues?.toMutableSet() else defValues?.toMutableSet()
    @Synchronized override fun getInt(key: String?, defValue: Int): Int = if (available) (values[key] as? Number)?.toInt() ?: defValue else defValue
    @Synchronized override fun getLong(key: String?, defValue: Long): Long = if (available) (values[key] as? Number)?.toLong() ?: defValue else defValue
    @Synchronized override fun getFloat(key: String?, defValue: Float): Float = if (available) (values[key] as? Number)?.toFloat() ?: defValue else defValue
    @Synchronized override fun getBoolean(key: String?, defValue: Boolean): Boolean = if (available) values[key] as? Boolean ?: defValue else defValue
    @Synchronized override fun contains(key: String?): Boolean = available && values.containsKey(key)
    override fun edit(): SharedPreferences.Editor = Editor()
    @Synchronized override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners.add(listener)
    }
    @Synchronized override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        listeners.remove(listener)
    }

    private inner class Editor : SharedPreferences.Editor {
        private val changes = mutableMapOf<String, Any?>()
        private var clear = false
        override fun putString(key: String?, value: String?) = change(key, value)
        override fun putStringSet(key: String?, values: MutableSet<String>?) = change(key, values?.toSet())
        override fun putInt(key: String?, value: Int) = change(key, value)
        override fun putLong(key: String?, value: Long) = change(key, value)
        override fun putFloat(key: String?, value: Float) = change(key, value)
        override fun putBoolean(key: String?, value: Boolean) = change(key, value)
        override fun remove(key: String?) = change(key, null)
        override fun clear(): SharedPreferences.Editor { clear = true; return this }
        private fun change(key: String?, value: Any?): SharedPreferences.Editor {
            if (key != null) changes[key] = value
            return this
        }
        override fun commit(): Boolean = write(true)
        override fun apply() { write(false) }

        private fun write(synchronous: Boolean): Boolean {
            val snapshot = changes.toMap()
            val clearAll = clear
            val operation: () -> Boolean = {
                try {
                    val editor = disk.edit()
                    if (clearAll) editor.clear()
                    snapshot.forEach { (key, value) ->
                        if (value == null) editor.remove(key)
                        else editor.putString(key, cipher!!.encrypt(encode(value), "$name:$key"))
                    }
                    check(editor.commit()) { "Encrypted storage write failed" }
                    true
                } catch (_: Exception) {
                    synchronized(this@SecurePreferences) { usable = false; values.clear() }
                    stateChanged()
                    false
                }
            }
            val future = synchronized(this@SecurePreferences) {
                if (!usable || (initializing && Thread.currentThread() !== ioThread)) return false
                if (clearAll) values.clear()
                snapshot.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                // Enqueue while holding the cache lock to preserve cross-thread write order.
                if (Thread.currentThread() === ioThread) null else io.submit<Boolean> { operation() }
            }
            val result = if (future == null) operation() else if (synchronous) {
                try { future.get() } catch (_: Exception) { false }
            } else true
            val subscribers = synchronized(this@SecurePreferences) { listeners.toList() }
            subscribers.forEach { listener ->
                snapshot.keys.forEach { listener.onSharedPreferenceChanged(this@SecurePreferences, it) }
            }
            return result
        }
    }

    companion object {
        private const val KEY_ALIAS = "ana_private_data_aes_gcm_v1"
        private val instances = mutableMapOf<String, SecurePreferences>()
        @Volatile private var ioThread: Thread? = null
        private val io = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "AnaPrivateData").also { ioThread = it }
        }
        private val stateListeners = CopyOnWriteArraySet<() -> Unit>()
        fun addStateListener(listener: () -> Unit) { stateListeners.add(listener) }
        fun removeStateListener(listener: () -> Unit) { stateListeners.remove(listener) }
        fun runAfterInitialization(work: () -> Unit) { io.execute { work(); stateChanged() } }
        private fun stateChanged() { stateListeners.forEach { it() } }

        @Synchronized fun open(context: Context, name: String, legacyName: String = name, legacyKeys: Set<String>? = null): SecurePreferences =
            instances.getOrPut(context.applicationContext.packageName + ":" + name) {
                SecurePreferences(context.applicationContext, name, legacyName, legacyKeys)
            }

        private fun encode(value: Any): String {
            val type = when (value) {
                is String -> "string"; is Set<*> -> "set"; is Boolean -> "boolean"
                is Int -> "int"; is Long -> "long"; is Float -> "float"
                else -> error("Unsupported private preference type")
            }
            return JSONObject().put("type", type).put("value", if (value is Set<*>) JSONArray(value.toList()) else value).toString()
        }

        private fun decode(raw: String): Any {
            val json = JSONObject(raw)
            return when (json.getString("type")) {
                "string" -> json.getString("value")
                "set" -> json.getJSONArray("value").let { array -> (0 until array.length()).map { array.getString(it) }.toSet() }
                "boolean" -> json.getBoolean("value")
                "int" -> json.getInt("value")
                "long" -> json.getLong("value")
                "float" -> json.getDouble("value").toFloat()
                else -> error("Invalid private preference type")
            }
        }

        private fun SharedPreferences.Editor.putValue(key: String, value: Any) {
            when (value) {
                is String -> putString(key, value)
                is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                else -> error("Unsupported legacy preference type")
            }
        }
    }
}
