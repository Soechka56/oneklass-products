package ru.oneklass.products.core.network.security

import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AesGcmCryptoBoxTest {

    @Test
    fun `when encrypting same plaintext twice then distinct ciphertexts decrypt back identically`() {
        val key = generateAes256Key()
        val box = AesGcmCryptoBox(SecretKeyProvider { key })
        val plaintext = """{"accessToken":"secret-jwt-value"}""".encodeToByteArray()

        val first = box.encrypt(plaintext)
        val second = box.encrypt(plaintext)

        assertFalse("Fresh IV must produce distinct ciphertexts", first.contentEquals(second))
        assertArrayEquals(plaintext, box.decrypt(first))
        assertArrayEquals(plaintext, box.decrypt(second))
    }

    @Test
    fun `when ciphertext or version is tampered or key mismatches then decryption fails closed`() {
        val keyA = generateAes256Key()
        val keyB = generateAes256Key()
        val boxA = AesGcmCryptoBox(SecretKeyProvider { keyA })
        val boxB = AesGcmCryptoBox(SecretKeyProvider { keyB })

        val encrypted = boxA.encrypt("private-secret-payload".encodeToByteArray())
        val tampered = encrypted.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 0xFF).toByte() }
        val wrongVersion = encrypted.copyOf().apply { this[0] = 2 }

        assertTrue(runCatching { boxA.decrypt(tampered) }.exceptionOrNull() is GeneralSecurityException)
        assertTrue(runCatching { boxA.decrypt(wrongVersion) }.exceptionOrNull() is GeneralSecurityException)
        assertTrue(runCatching { boxA.decrypt(ByteArray(8)) }.exceptionOrNull() is GeneralSecurityException)
        assertTrue(runCatching { boxB.decrypt(encrypted) }.exceptionOrNull() is GeneralSecurityException)
    }

    private fun generateAes256Key(): SecretKey = KeyGenerator.getInstance("AES").apply {
        init(256)
    }.generateKey()
}
