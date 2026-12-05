package com.ana.keyboard

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Authenticated values are bound to their store and key; moving ciphertext is rejected. */
internal class PrivateDataCipher(private val key: SecretKey) {
    fun encrypt(value: String, associatedData: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(associatedData.toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        return "v1:" + encoder.encodeToString(cipher.iv) + ":" + encoder.encodeToString(encrypted)
    }

    fun decrypt(value: String, associatedData: String): String {
        val parts = value.split(':')
        require(parts.size == 3 && parts[0] == "v1") { "Unsupported private-data format" }
        val decoder = Base64.getDecoder()
        val iv = decoder.decode(parts[1])
        require(iv.size == 12) { "Invalid private-data nonce" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(associatedData.toByteArray(Charsets.UTF_8))
        return String(cipher.doFinal(decoder.decode(parts[2])), Charsets.UTF_8)
    }
}
