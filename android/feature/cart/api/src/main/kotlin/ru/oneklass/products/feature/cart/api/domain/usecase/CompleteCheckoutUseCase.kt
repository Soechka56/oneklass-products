package ru.oneklass.products.feature.cart.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationResult
import ru.oneklass.products.feature.cart.api.domain.model.PreparedCheckoutConfirmation

/**
 * Завершает провалидированный черновик заказа (`checkoutComplete`) для активной сессии покупателя
 * с проверкой готовности оплаты, защитой от дублей и очисткой корзины только после подтверждения заказа.
 */
interface CompleteCheckoutUseCase {
    /** Выполняет серверное завершение заказа для сессии [origin] и подготовленного пакета [confirmation]. */
    suspend operator fun invoke(
        origin: AccessScope,
        confirmation: PreparedCheckoutConfirmation
    ): CheckoutConfirmationResult
}
