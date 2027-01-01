package ru.oneklass.products.feature.cart.impl.data.repository

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey

private const val REDACTED_CHECKOUT_ID: String = "[REDACTED]"

/**
 * Приватное хранилище `checkoutId`, изолированное по [CartScopeKey] (пользователь, магазин, канал).
 * `checkoutId` является capability-токеном в Saleor и не должен попадать в логи или публичный UI.
 */
interface CheckoutIdStore {
    suspend fun read(scope: CartScopeKey): String?

    suspend fun write(scope: CartScopeKey, checkoutId: String)

    suspend fun remove(scope: CartScopeKey)

    suspend fun clearUser(userId: UserId)

    suspend fun clearAll()
}

/**
 * Потокобезопасное хранилище `checkoutId` в памяти процесса с маскировкой [toString].
 */
class InMemoryCheckoutIdStore : CheckoutIdStore {
    private val mutex = Mutex()
    private val entries = LinkedHashMap<CartScopeKey, String>()

    override suspend fun read(scope: CartScopeKey): String? = mutex.withLock { entries[scope] }

    override suspend fun write(scope: CartScopeKey, checkoutId: String) {
        val normalized = checkoutId.trim()
        require(normalized.isNotEmpty()) { "checkoutId must not be blank" }
        mutex.withLock {
            entries[scope] = normalized
        }
    }

    override suspend fun remove(scope: CartScopeKey) {
        mutex.withLock {
            entries.remove(scope)
        }
    }

    override suspend fun clearUser(userId: UserId) {
        mutex.withLock {
            entries.keys.removeAll { it.userId == userId }
        }
    }

    override suspend fun clearAll() {
        mutex.withLock {
            entries.clear()
        }
    }

    override fun toString(): String = "InMemoryCheckoutIdStore(entries=${entries.size}, values=$REDACTED_CHECKOUT_ID)"
}

/** Сопоставляет выбранный магазин [StoreId] с каналом Saleor (`channelSlug`). */
fun interface CartChannelResolver {
    fun resolveChannelSlug(storeId: StoreId): String
}

/**
 * Базовое сопоставление магазина и канала Saleor.
 * Поддерживает явную карту каналов для мультиканальной изоляции и `default-channel` по умолчанию.
 */
class DefaultCartChannelResolver(
    private val channelByStoreId: Map<StoreId, String> = emptyMap(),
    private val defaultChannelSlug: String = DEFAULT_CHANNEL_SLUG
) : CartChannelResolver {
    init {
        require(defaultChannelSlug.isNotBlank()) { "Default channel slug must not be blank" }
    }

    override fun resolveChannelSlug(storeId: StoreId): String =
        channelByStoreId[storeId]?.takeIf { it.isNotBlank() } ?: defaultChannelSlug

    companion object {
        const val DEFAULT_CHANNEL_SLUG: String = "default-channel"
    }
}
