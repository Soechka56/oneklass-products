package ru.oneklass.products.feature.orders.impl.domain.usecase

import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.common.session.runForCustomer
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.repository.OrderReader
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderUseCase

internal class GetOrderUseCaseImpl(private val session: SessionReader, private val orders: OrderReader) :
    GetOrderUseCase {
    override suspend operator fun invoke(origin: AccessScope, orderId: String): Result<OrderSummary> {
        if (orderId.isBlank()) return Result.failure(IllegalArgumentException("Order ID required"))

        return session.runForCustomer(origin) { orders.order(orderId) }.mapCatching { order ->
            if (order.orderId != orderId || !order.isVisibleTo(origin)) {
                throw SecurityException("Order unavailable")
            }
            order
        }
    }
}
