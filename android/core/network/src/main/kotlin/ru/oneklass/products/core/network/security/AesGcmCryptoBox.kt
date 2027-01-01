package ru.oneklass.products.core.network.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Источник симметричного ключа шифрования AES-256 для защищённого локального хранилища. */
fun interface SecretKeyProvider {
    fun getOrCreateKey(): SecretKey
}

/**
 * Поставщик ключей AES-256-GCM поверх аппаратного/системного `AndroidKeyStore` (API 26+).
 * Ключ не покидает Keystore и используется только для аутентифицированного шифрования без padding.
 */
class AndroidKeyStoreSecretKeyProvider(private val keyAlias: String) : SecretKeyProvider {
    init {
        require(keyAlias.isNotBlank()) { "Keystore alias must not be blank" }
    }

    override fun getOrCreateKey(): SecretKey = synchronized(LOCK) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        existing ?: generateKey()
    }

    private fun generateKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_SIZE_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE: String = "AndroidKeyStore"
        private const val KEY_SIZE_BITS: Int = 256
        private val LOCK = Any()
    }
}

/**
 * Аутентифицированное шифрование `AES/GCM/NoPadding` с уникальным 12-байтовым IV на каждую запись.
 * Формат буфера: `[1 байт версии][12 байт IV][шифротекст + 16 байт GCM-тега]`.
 */
class AesGcmCryptoBox(
    private val keyProvider: SecretKeyProvider,
    private val secureRandom: SecureRandom = SecureRandom()
) {
    fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val key = keyProvider.getOrCreateKey()
        // AndroidKeyStore сам генерирует IV при randomizedEncryptionRequired; для JVM задаём SecureRandom IV.
        val iv = initEncryptCipher(cipher, key)
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(HEADER_BYTES + iv.size + ciphertext.size).apply {
            this[0] = FORMAT_VERSION
            iv.copyInto(this, destinationOffset = HEADER_BYTES)
            ciphertext.copyInto(this, destinationOffset = HEADER_BYTES + iv.size)
        }
    }

    fun decrypt(payload: ByteArray): ByteArray {
        val minLength = HEADER_BYTES + IV_LENGTH_BYTES + TAG_LENGTH_BYTES
        if (payload.size < minLength || payload[0] != FORMAT_VERSION) {
            throw GeneralSecurityException("Corrupted or unsupported encrypted payload format")
        }
        val iv = payload.copyOfRange(HEADER_BYTES, HEADER_BYTES + IV_LENGTH_BYTES)
        val ciphertext = payload.copyOfRange(HEADER_BYTES + IV_LENGTH_BYTES, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun initEncryptCipher(cipher: Cipher, key: SecretKey): ByteArray {
        val generatedIv = ByteArray(IV_LENGTH_BYTES)
        secureRandom.nextBytes(generatedIv)
        return try {
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, generatedIv))
            cipher.iv ?: generatedIv
        } catch (_: GeneralSecurityException) {
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val keystoreIv = cipher.iv
            if (keystoreIv == null || keystoreIv.size != IV_LENGTH_BYTES) {
                throw GeneralSecurityException("Keystore did not provide valid 12-byte GCM IV")
            }
            keystoreIv
        }
    }

    companion object {
        private const val TRANSFORMATION: String = "AES/GCM/NoPadding"
        private const val FORMAT_VERSION: Byte = 1
        private const val HEADER_BYTES: Int = 1
        private const val IV_LENGTH_BYTES: Int = 12
        private const val TAG_LENGTH_BITS: Int = 128
        private const val TAG_LENGTH_BYTES: Int = 16
    }
}
