package ru.oneklass.products.feature.cart.api.domain.repository

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutAddressInput
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutCompletionOutcome
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.PreparedCheckoutConfirmation

/**
 * Доменный контракт оформления и завершения заказа Saleor.
 *
 * Покрывает чтение точек самовывоза, расчёт тарифов доставки на сервере Saleor,
 * выбор способа получения/самовывоза, обновление комментария, честную проверку готовности оплаты,
 * серверное завершение заказа (`checkoutComplete`) и сверку результата (`UC-02`) через `Order.checkoutId`.
 */
interface CheckoutRepository {
    /** Загружает актуальное состояние черновика, доступные точки самовывоза, тарифы и статус оплаты. */
    suspend fun loadCheckoutFlow(): Result<CheckoutFlowState>

    /** Обновляет адрес доставки черновика и получает пересчитанные серверные тарифы `shippingMethods`. */
    suspend fun updateShippingAddress(address: CheckoutAddressInput): Result<CheckoutFlowState>

    /** Выбирает тариф доставки (`ShippingMethod.id`) или точку самовывоза (`Warehouse.id`). */
    suspend fun selectDeliveryMethod(deliveryMethodId: String?): Result<CheckoutFlowState>

    /** Сохраняет комментарий покупателя к черновику (`checkoutCustomerNoteUpdate`). */
    suspend fun updateCustomerNote(customerNote: String): Result<CheckoutFlowState>

    /**
     * Выполняет серверное завершение заказа (`checkoutComplete`) с защитой от дублей и очисткой корзины
     * только после подтверждения `Order.id`.
     */
    suspend fun completeCheckout(): Result<CheckoutCompletionOutcome> =
        Result.failure(UnsupportedOperationException("Checkout completion is not supported by this repository"))

    /**
     * Выполняет сверку `UC-02` после потери ответа: сначала ищет заказ по `Order.checkoutId` в `me.orders`,
     * затем при отсутствии заказа перечитывает черновик `checkout(id)`.
     */
    suspend fun verifySubmittedOrder(): Result<CheckoutOrderRecoveryResult>
}

/**
 * Обработчик финализации провалидированного заказа (`checkoutComplete`).
 */
fun interface CheckoutConfirmationHandler {
    /** Передаёт подготовленные данные заказа в обработчик финализации для сессии [origin]. */
    suspend fun confirm(origin: AccessScope, confirmation: PreparedCheckoutConfirmation): CheckoutConfirmationResult
}
