package ru.oneklass.products.feature.cart.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot

/** Очищает корзину покупателя в рамках зафиксированной сессии с защитой от повторных вызовов. */
interface ClearCartUseCase {
    /** Удаляет все позиции активной корзины для сессии [origin] и возвращает подтверждённый снимок. */
    suspend operator fun invoke(origin: AccessScope): Result<CartSnapshot>
}
