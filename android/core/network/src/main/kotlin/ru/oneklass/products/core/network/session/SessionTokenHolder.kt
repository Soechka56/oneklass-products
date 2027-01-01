package ru.oneklass.products.core.network.session

import java.util.concurrent.atomic.AtomicReference
import ru.oneklass.products.core.network.client.SaleorTokenProvider

private const val REDACTED_TOKEN: String = "[REDACTED]"

/**
 * Потокобезопасный держатель текущего access-токена для [SaleorTokenProvider].
 * Разрывает циклическую зависимость Koin между `SaleorGraphQlClient`, `SaleorAuthApi` и `SessionStoreImpl`.
 */
class SessionTokenHolder : SaleorTokenProvider {
    private val currentToken = AtomicReference<String?>(null)

    override suspend fun accessToken(): String? = currentToken.get()

    internal fun snapshot(): String? = currentToken.get()

    internal fun update(token: String?) {
        val normalized = token?.trim()?.takeIf { it.isNotEmpty() }
        currentToken.set(normalized)
    }

    internal fun clear() {
        currentToken.set(null)
    }

    override fun toString(): String =
        "SessionTokenHolder(hasToken=${currentToken.get() != null}, token=$REDACTED_TOKEN)"
}
