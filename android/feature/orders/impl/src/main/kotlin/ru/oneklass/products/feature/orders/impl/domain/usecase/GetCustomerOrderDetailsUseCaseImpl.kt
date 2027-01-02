package ru.oneklass.products.feature.orders.impl.domain.usecase

import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.common.session.runForCustomer
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderAccessDeniedException
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.usecase.GetCustomerOrderDetailsUseCase

internal class GetCustomerOrderDetailsUseCaseImpl(
    private val session: SessionReader,
    private val orders: OrderRepository
) : GetCustomerOrderDetailsUseCase {
    override suspend operator fun invoke(origin: AccessScope, orderId: String): Result<CustomerOrderDetails> {
        if (orderId.isBlank()) {
            return Result.failure(IllegalArgumentException("Order ID required"))
        }

        return session.runForCustomer(origin) {
            orders.orderDetails(orderId)
        }.mapCatching { details ->
            if (details.summary.orderId != orderId || !details.summary.isVisibleTo(origin)) {
                throw OrderAccessDeniedException("Order unavailable")
            }
            details.copy(lines = details.lines.toList())
        }
    }
}
