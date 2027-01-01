package ru.oneklass.products.feature.cart.impl.domain

import ru.oneklass.products.core.common.SessionReader
import ru.oneklass.products.core.common.runForCustomer
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.CartActions
import ru.oneklass.products.feature.cart.api.CartQuantity

internal class CartUpdateInProgress : IllegalStateException("Cart update in progress")

internal class SetCartQuantityUseCase(private val session: SessionReader, private val cart: CartActions) {
    private data class Pending(val origin: AccessScope, val variantId: String)

    private val pending = mutableSetOf<Pending>()

    suspend operator fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity> {
        if (origin.activeStoreId == null) return Result.failure(IllegalStateException("Select a store"))

        return session.runForCustomer(origin) { submit(origin, target) }.mapCatching { confirmed ->
            check(confirmed.variantId == target.variantId) { "Unexpected cart variant" }
            confirmed
        }
    }

    private suspend fun submit(origin: AccessScope, target: CartQuantity): Result<CartQuantity> {
        val key = Pending(origin, target.variantId)
        if (!synchronized(pending) { pending.add(key) }) return Result.failure(CartUpdateInProgress())

        return try {
            cart.setQuantity(target)
        } finally {
            synchronized(pending) { pending.remove(key) }
        }
    }
}
