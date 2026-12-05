package com.ana.keyboard

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SecurePreferencesInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun ready() {
        val finished = CountDownLatch(1)
        SecurePreferences.runAfterInitialization { finished.countDown() }
        assertTrue("Private-data initialization timed out", finished.await(20, TimeUnit.SECONDS))
    }

    @Test fun migratesLegacyValuesThenRemovesOnlySelectedPlaintext() {
        val name = "migration_" + UUID.randomUUID().toString()
        val legacyName = name + "_legacy"
        val legacy = context.getSharedPreferences(legacyName, Context.MODE_PRIVATE)
        assertTrue(legacy.edit().putString("email", "abi@example.com").putString("theme", "dark").commit())
        val secure = SecurePreferences.open(context, name, legacyName, setOf("email"))
        ready()
        assertTrue(secure.available)
        assertEquals("abi@example.com", secure.getString("email", null))
        assertFalse(legacy.contains("email"))
        assertEquals("dark", legacy.getString("theme", null))
        val disk = context.getSharedPreferences(name + "_secure_v1", Context.MODE_PRIVATE)
        assertTrue(disk.getString("email", "")!!.startsWith("v1:"))
        assertFalse(disk.all.toString().contains("abi@example.com"))
        assertTrue(secure.edit().clear().commit())
        legacy.edit().clear().commit()
    }

    @Test fun chainedEditsAndTypedValuesStayEncrypted() {
        val name = "typed_" + UUID.randomUUID().toString()
        val secure = SecurePreferences.open(context, name)
        ready()
        assertTrue(secure.available)
        assertTrue(secure.edit().putBoolean("enabled", true).putString("email", "abi@example.com")
            .putStringSet("names", setOf("Abi", "Arz")).putLong("count", 123L).commit())
        assertTrue(secure.getBoolean("enabled", false))
        assertEquals(setOf("Abi", "Arz"), secure.getStringSet("names", null))
        assertEquals(123L, secure.getLong("count", 0))
        val disk = context.getSharedPreferences(name + "_secure_v1", Context.MODE_PRIVATE)
        assertTrue(disk.all.values.all { it is String && it.startsWith("v1:") })
        assertFalse(disk.all.toString().contains("abi@example.com"))
        assertTrue(secure.edit().clear().commit())
    }

    @Test fun corruptDestinationRetainsLegacyAndRejectsPlaintextFallback() {
        val name = "locked_" + UUID.randomUUID().toString()
        val legacy = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        assertTrue(legacy.edit().putString("email", "keep@example.com").commit())
        val disk = context.getSharedPreferences(name + "_secure_v1", Context.MODE_PRIVATE)
        assertTrue(disk.edit().putString("email", "corrupt ciphertext").commit())
        val secure = SecurePreferences.open(context, name)
        ready()
        assertFalse(secure.available)
        assertNull(secure.getString("email", null))
        assertFalse(secure.edit().putString("email", "new@example.com").commit())
        assertEquals("keep@example.com", legacy.getString("email", null))
        assertFalse(disk.all.toString().contains("new@example.com"))
        legacy.edit().clear().commit(); disk.edit().clear().commit()
    }
}
