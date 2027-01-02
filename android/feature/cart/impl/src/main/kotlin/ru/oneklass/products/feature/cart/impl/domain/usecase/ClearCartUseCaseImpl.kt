package ru.oneklass.products.feature.cart.impl.domain.usecase

import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.common.session.runForCustomer
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.repository.CartRepository
import ru.oneklass.products.feature.cart.api.domain.usecase.ClearCartUseCase

internal class ClearCartUseCaseImpl(private val session: SessionReader, private val cart: CartRepository) :
    ClearCartUseCase {
    private val pending = mutableSetOf<AccessScope>()

    override suspend operator fun invoke(origin: AccessScope): Result<CartSnapshot> {
        if (origin.activeStoreId == null) return Result.failure(IllegalStateException("Select a store"))

        return session.runForCustomer(origin) { submit(origin) }
    }

    private suspend fun submit(origin: AccessScope): Result<CartSnapshot> {
        if (!synchronized(pending) { pending.add(origin) }) return Result.failure(CartUpdateInProgress())

        return try {
            cart.clearCart()
        } finally {
            synchronized(pending) { pending.remove(origin) }
        }
    }
}
