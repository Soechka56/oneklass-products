package ru.oneklass.products.feature.orders.api.domain.repository

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

/** Краткое представление заказа для покупателя. Не содержит адреса или кода получения. */
data class OrderSummary(
    val orderId: String,
    val ownerId: UserId,
    val storeId: StoreId,
    val fulfillment: FulfillmentType,
    val status: OrderStatus,
    val total: Money
) {
    init {
        require(orderId.isNotBlank()) { "Order ID must not be blank" }
    }

    /** Проверка перед отображением полученного с сервера заказа покупателя. */
    fun isVisibleTo(scope: AccessScope?): Boolean = scope?.role == UserRole.CUSTOMER && scope.ownsUserData(ownerId)

    /** Для доставки код не запрашивается. Выдачу кода для самовывоза подтверждает сервер. */
    fun canRequestPickupCode(scope: AccessScope?): Boolean =
        isVisibleTo(scope) && fulfillment == FulfillmentType.PICKUP && status.allowsPickupCodeDisplay
}

/** Чтение своих заказов. Владелец определяется по текущей серверной сессии. */
interface OrderReader {
    /** Возвращает историю текущего покупателя. */
    suspend fun history(): Result<List<OrderSummary>>

    /** Проверяет доступ на сервере и возвращает актуальную сводку по идентификатору заказа. */
    suspend fun order(orderId: String): Result<OrderSummary>
}
