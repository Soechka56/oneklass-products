package ru.oneklass.products.feature.cart.impl.data.repository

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
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.network.security.AesGcmCryptoBox
import ru.oneklass.products.core.network.security.AndroidKeyStoreSecretKeyProvider
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey

private const val CHECKOUT_KEY_ALIAS: String = "oneklass_checkout_id_key_v1"
private const val CHECKOUT_FILE_NAME: String = "oneklass_checkout_ids.enc"
private const val REDACTED_CHECKOUT_VALUES: String = "[REDACTED]"

@Serializable
private data class PersistedCheckoutEntryDto(
    val userId: String,
    val storeId: String,
    val channelSlug: String,
    val checkoutId: String
)

@Serializable
private data class PersistedCheckoutMapDto(val entries: List<PersistedCheckoutEntryDto> = emptyList())

/**
 * Постоянное зашифрованное хранилище приватных `checkoutId` на базе `AndroidKeyStore` + `AES-256-GCM`.
 * Хранит шифротекст в `noBackupFilesDir`, изолирует записи по `(userId, storeId, channelSlug)`
 * и безопасно удаляет повреждённый файл (fail-closed).
 */
class EncryptedCheckoutIdStoreImpl(private val storageFile: File, private val cryptoBox: AesGcmCryptoBox) :
    CheckoutIdStore {

    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    override suspend fun read(scope: CartScopeKey): String? = mutex.withLock {
        readEntriesLocked()[scope]
    }

    override suspend fun write(scope: CartScopeKey, checkoutId: String) {
        val normalized = checkoutId.trim()
        require(normalized.isNotEmpty()) { "checkoutId must not be blank" }
        mutex.withLock {
            val entries = readEntriesLocked()
            entries[scope] = normalized
            persistEntriesLocked(entries)
        }
    }

    override suspend fun remove(scope: CartScopeKey) {
        mutex.withLock {
            val entries = readEntriesLocked()
            if (entries.remove(scope) != null) {
                persistEntriesLocked(entries)
            }
        }
    }

    override suspend fun clearUser(userId: UserId) {
        mutex.withLock {
            val entries = readEntriesLocked()
            if (entries.keys.removeAll { it.userId == userId }) {
                persistEntriesLocked(entries)
            }
        }
    }

    override suspend fun clearAll() {
        mutex.withLock {
            deleteQuietly(storageFile)
        }
    }

    override fun toString(): String = "EncryptedCheckoutIdStoreImpl(values=$REDACTED_CHECKOUT_VALUES)"

    private fun readEntriesLocked(): LinkedHashMap<CartScopeKey, String> {
        if (!storageFile.isFile) return LinkedHashMap()
        return try {
            val plaintext = cryptoBox.decrypt(storageFile.readBytes()).decodeToString()
            val dto = json.decodeFromString(PersistedCheckoutMapDto.serializer(), plaintext)
            decodeEntries(dto)
        } catch (_: GeneralSecurityException) {
            deleteQuietly(storageFile)
            LinkedHashMap()
        } catch (_: IOException) {
            deleteQuietly(storageFile)
            LinkedHashMap()
        } catch (_: SerializationException) {
            deleteQuietly(storageFile)
            LinkedHashMap()
        } catch (_: IllegalArgumentException) {
            deleteQuietly(storageFile)
            LinkedHashMap()
        }
    }

    private fun decodeEntries(dto: PersistedCheckoutMapDto): LinkedHashMap<CartScopeKey, String> {
        val result = LinkedHashMap<CartScopeKey, String>(dto.entries.size)
        for (entry in dto.entries) {
            val scope = CartScopeKey(
                userId = UserId(entry.userId),
                storeId = StoreId(entry.storeId),
                channelSlug = entry.channelSlug
            )
            val id = entry.checkoutId.trim()
            if (id.isNotEmpty()) {
                result[scope] = id
            }
        }
        return result
    }

    private fun persistEntriesLocked(entries: Map<CartScopeKey, String>) {
        if (entries.isEmpty()) {
            deleteQuietly(storageFile)
            return
        }
        val dto = PersistedCheckoutMapDto(
            entries = entries.map { (scope, checkoutId) ->
                PersistedCheckoutEntryDto(
                    userId = scope.userId.value,
                    storeId = scope.storeId.value,
                    channelSlug = scope.channelSlug,
                    checkoutId = checkoutId
                )
            }
        )
        val plaintext = json.encodeToString(PersistedCheckoutMapDto.serializer(), dto).encodeToByteArray()
        val encrypted = cryptoBox.encrypt(plaintext)
        storageFile.parentFile?.mkdirs()
        val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
        tempFile.writeBytes(encrypted)
        if (!tempFile.renameTo(storageFile)) {
            storageFile.writeBytes(encrypted)
            deleteQuietly(tempFile)
        }
    }

    private fun deleteQuietly(file: File) {
        if (file.exists()) {
            file.delete()
        }
    }
}

/** Создаёт зашифрованное хранилище `checkoutId` в `noBackupFilesDir` поверх `AndroidKeyStore`. */
fun createAndroidEncryptedCheckoutIdStore(context: Context): CheckoutIdStore {
    val file = File(context.applicationContext.noBackupFilesDir, CHECKOUT_FILE_NAME)
    val cryptoBox = AesGcmCryptoBox(AndroidKeyStoreSecretKeyProvider(CHECKOUT_KEY_ALIAS))
    return EncryptedCheckoutIdStoreImpl(storageFile = file, cryptoBox = cryptoBox)
}
