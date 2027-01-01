package ru.oneklass.products.feature.orders.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary

/** Загружает сводку одного заказа текущего покупателя. */
interface GetOrderUseCase {
    /** Возвращает заказ [orderId], если он доступен в области доступа [origin]. */
    suspend operator fun invoke(origin: AccessScope, orderId: String): Result<OrderSummary>
}
