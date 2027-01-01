package ru.oneklass.products.feature.cart.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.domain.repository.CartQuantity

/** Изменяет количество варианта товара в корзине покупателя с защитой от повторных записей. */
interface SetCartQuantityUseCase {
    /** Устанавливает целевое количество [target] для зафиксированной сессии [origin]. */
    suspend operator fun invoke(origin: AccessScope, target: CartQuantity): Result<CartQuantity>
}
