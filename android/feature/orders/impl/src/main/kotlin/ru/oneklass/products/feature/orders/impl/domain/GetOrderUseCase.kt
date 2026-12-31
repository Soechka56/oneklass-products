package ru.oneklass.products.feature.orders.impl.domain

import ru.oneklass.products.core.common.SessionReader
import ru.oneklass.products.core.common.runForCustomer
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.OrderReader
import ru.oneklass.products.feature.orders.api.OrderSummary

internal class GetOrderUseCase(private val session: SessionReader, private val orders: OrderReader) {
    suspend operator fun invoke(origin: AccessScope, orderId: String): Result<OrderSummary> {
        if (orderId.isBlank()) return Result.failure(IllegalArgumentException("Order ID required"))

        return session.runForCustomer(origin) { orders.order(orderId) }.mapCatching { order ->
            if (order.orderId != orderId || !order.isVisibleTo(origin)) {
                throw SecurityException("Order unavailable")
            }
            order
        }
    }
}
