package com.ana.keyboard

import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

class PrivateDataCipherTest {
    private fun cipher() = PrivateDataCipher(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())

    @Test fun personalValuesRoundTripWithoutPlaintext() {
        val cipher = cipher()
        val source = "abi@example.com; Hauptstraße 42; ₹500"
        val encrypted = cipher.encrypt(source, "learning:saved_emails")
        assertFalse(encrypted.contains("abi@example.com"))
        assertEquals(source, cipher.decrypt(encrypted, "learning:saved_emails"))
    }

    @Test fun equalValuesGetDifferentNonces() {
        val cipher = cipher()
        assertNotEquals(cipher.encrypt("secret", "store:key"), cipher.encrypt("secret", "store:key"))
    }

    @Test fun movingCiphertextToAnotherFieldIsRejected() {
        val cipher = cipher()
        val encrypted = cipher.encrypt("secret", "learning:email")
        assertTrue(runCatching { cipher.decrypt(encrypted, "clipboard:email") }.isFailure)
    }

    @Test fun tamperingAndWrongKeysAreRejected() {
        val cipher = cipher()
        val encrypted = cipher.encrypt("secret", "store:key")
        val parts = encrypted.split(':').toMutableList()
        parts[2] = (if (parts[2][0] == 'A') "B" else "A") + parts[2].drop(1)
        assertTrue(runCatching { cipher.decrypt(parts.joinToString(":"), "store:key") }.isFailure)
        assertTrue(runCatching { cipher().decrypt(encrypted, "store:key") }.isFailure)
    }

    @Test fun unknownFormatsAreRejected() {
        assertTrue(runCatching { cipher().decrypt("plaintext", "store:key") }.isFailure)
        assertTrue(runCatching { cipher().decrypt("v2:a:b", "store:key") }.isFailure)
    }
}
