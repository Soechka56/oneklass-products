package ru.oneklass.products.core.network.session

import android.content.Context
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.network.security.AesGcmCryptoBox
import ru.oneklass.products.core.network.security.AndroidKeyStoreSecretKeyProvider

private const val SESSION_KEY_ALIAS: String = "oneklass_session_tokens_key_v1"
private const val SESSION_FILE_NAME: String = "oneklass_session_tokens.enc"
private const val REDACTED_STORAGE_VALUE: String = "[REDACTED]"

@Serializable
private data class PersistedSessionTokensDto(
    val accessToken: String,
    val refreshToken: String? = null,
    val csrfToken: String? = null,
    val activeStoreId: String? = null
)

/**
 * Постоянное зашифрованное хранилище токенов сессии на базе `AndroidKeyStore` + `AES-256-GCM`.
 * Хранит шифротекст в приватном файле приложения (`noBackupFilesDir`), не попадающем в Auto Backup.
 * При повреждении данных или сбросе ключа Keystore безопасно удаляет файл (fail-closed).
 */
class EncryptedSessionTokenStorageImpl(private val storageFile: File, private val cryptoBox: AesGcmCryptoBox) :
    SessionTokenStorage {

    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    override val isPersistent: Boolean = true

    override suspend fun read(): StoredSessionTokens? = mutex.withLock {
        if (!storageFile.isFile) {
            null
        } else {
            decryptOrWipe()
        }
    }

    override suspend fun write(tokens: StoredSessionTokens) {
        mutex.withLock {
            val dto = PersistedSessionTokensDto(
                accessToken = tokens.accessToken,
                refreshToken = tokens.refreshToken,
                csrfToken = tokens.csrfToken,
                activeStoreId = tokens.activeStoreId?.value
            )
            val plaintext = json.encodeToString(PersistedSessionTokensDto.serializer(), dto).encodeToByteArray()
            val encrypted = cryptoBox.encrypt(plaintext)
            writeAtomically(encrypted)
        }
    }

    override suspend fun clear() {
        mutex.withLock {
            deleteQuietly(storageFile)
        }
    }

    override fun toString(): String =
        "EncryptedSessionTokenStorageImpl(persistent=$isPersistent, values=$REDACTED_STORAGE_VALUE)"

    private fun decryptOrWipe(): StoredSessionTokens? = try {
        val raw = storageFile.readBytes()
        val plaintext = cryptoBox.decrypt(raw).decodeToString()
        val dto = json.decodeFromString(PersistedSessionTokensDto.serializer(), plaintext)
        StoredSessionTokens(
            accessToken = dto.accessToken,
            refreshToken = dto.refreshToken,
            csrfToken = dto.csrfToken,
            activeStoreId = dto.activeStoreId?.takeIf { it.isNotBlank() }?.let(::StoreId)
        )
    } catch (_: GeneralSecurityException) {
        deleteQuietly(storageFile)
        null
    } catch (_: IOException) {
        deleteQuietly(storageFile)
        null
    } catch (_: SerializationException) {
        deleteQuietly(storageFile)
        null
    } catch (_: IllegalArgumentException) {
        deleteQuietly(storageFile)
        null
    }

    private fun writeAtomically(bytes: ByteArray) {
        storageFile.parentFile?.mkdirs()
        val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
        tempFile.writeBytes(bytes)
        if (!tempFile.renameTo(storageFile)) {
            storageFile.writeBytes(bytes)
            deleteQuietly(tempFile)
        }
    }

    private fun deleteQuietly(file: File) {
        if (file.exists()) {
            file.delete()
        }
    }
}

/** Создаёт зашифрованное хранилище токенов в `noBackupFilesDir` поверх `AndroidKeyStore`. */
fun createAndroidEncryptedSessionTokenStorage(context: Context): SessionTokenStorage {
    val file = File(context.applicationContext.noBackupFilesDir, SESSION_FILE_NAME)
    val cryptoBox = AesGcmCryptoBox(AndroidKeyStoreSecretKeyProvider(SESSION_KEY_ALIAS))
    return EncryptedSessionTokenStorageImpl(storageFile = file, cryptoBox = cryptoBox)
}
