package ru.oneklass.products.feature.cart.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationPreparation
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationRequest

/**
 * Валидирует состояние оформления заказа до передачи в обработчик финализации:
 * проверяет сессию, состав, изменения цены и наличия, получателя, способ получения и доступность оплаты.
 */
interface PrepareCheckoutConfirmationUseCase {
    /** Возвращает готовый пакет подтверждения либо список блокирующих причин для сессии [origin]. */
    suspend operator fun invoke(
        origin: AccessScope?,
        request: CheckoutConfirmationRequest
    ): CheckoutConfirmationPreparation
}
