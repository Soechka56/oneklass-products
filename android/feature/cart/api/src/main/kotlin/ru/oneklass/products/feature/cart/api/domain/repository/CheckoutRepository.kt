package ru.oneklass.products.feature.cart.api.domain.repository

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutAddressInput
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.PreparedCheckoutConfirmation

/**
 * Доменный контракт доступной части оформления заказа Saleor (C3).
 *
 * Покрывает чтение точек самовывоза, расчёт тарифов доставки на сервере Saleor,
 * выбор способа получения/самовывоза, обновление комментария, честную проверку платёжных шлюзов
 * и сверку результата (`UC-02`) через `Order.checkoutId`.
 * Финализация заказа (`checkoutComplete`) и онлайн-оплата заблокированы до настройки шлюза на стенде.
 */
interface CheckoutRepository {
    /** Загружает актуальное состояние черновика, доступные точки самовывоза, тарифы и платёжные шлюзы. */
    suspend fun loadCheckoutFlow(): Result<CheckoutFlowState>

    /** Обновляет адрес доставки черновика и получает пересчитанные серверные тарифы `shippingMethods`. */
    suspend fun updateShippingAddress(address: CheckoutAddressInput): Result<CheckoutFlowState>

    /** Выбирает тариф доставки (`ShippingMethod.id`) или точку самовывоза (`Warehouse.id`). */
    suspend fun selectDeliveryMethod(deliveryMethodId: String?): Result<CheckoutFlowState>

    /** Сохраняет комментарий покупателя к черновику (`checkoutCustomerNoteUpdate`). */
    suspend fun updateCustomerNote(customerNote: String): Result<CheckoutFlowState>

    /**
     * Выполняет сверку `UC-02` после потери ответа: сначала ищет заказ по `Order.checkoutId` в `me.orders`,
     * затем при отсутствии заказа перечитывает черновик `checkout(id)`.
     */
    suspend fun verifySubmittedOrder(): Result<CheckoutOrderRecoveryResult>
}

/**
 * Точка расширения для финализации провалидированного заказа (`checkoutComplete` в волне 3).
 * Реализация по умолчанию в волне 2 не вызывает `checkoutComplete` и не создаёт заказ автоматически.
 */
fun interface CheckoutConfirmationHandler {
    /** Передаёт подготовленные данные заказа в обработчик финализации для сессии [origin]. */
    suspend fun confirm(origin: AccessScope, confirmation: PreparedCheckoutConfirmation): CheckoutConfirmationResult
}
