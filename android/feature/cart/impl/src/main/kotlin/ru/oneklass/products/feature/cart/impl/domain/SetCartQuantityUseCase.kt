package ru.oneklass.products.feature.cart.impl.domain

import ru.oneklass.products.core.common.SessionReader
import ru.oneklass.products.core.common.runForCustomer
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.CartActions
import ru.oneklass.products.feature.cart.api.CartQuantity

internal class SetCartQuantityUseCase(private val session: SessionReader, private val cart: CartActions) {
    suspend operator fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity> {
        if (origin.activeStoreId == null) return Result.failure(IllegalStateException("Select a store"))

        return session.runForCustomer(origin) { cart.setQuantity(target) }.mapCatching { confirmed ->
            check(confirmed.variantId == target.variantId) { "Unexpected cart variant" }
            confirmed
        }
    }
}
