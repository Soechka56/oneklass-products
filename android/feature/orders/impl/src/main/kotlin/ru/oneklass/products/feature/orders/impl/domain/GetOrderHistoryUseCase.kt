package ru.oneklass.products.feature.orders.impl.domain

import ru.oneklass.products.core.common.SessionReader
import ru.oneklass.products.core.common.runForCustomer
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.OrderReader
import ru.oneklass.products.feature.orders.api.OrderSummary

internal class GetOrderHistoryUseCase(private val session: SessionReader, private val orders: OrderReader) {
    suspend operator fun invoke(origin: AccessScope): Result<List<OrderSummary>> = session.runForCustomer(origin) {
        orders.history().map { it.toList() }
    }.mapCatching { history ->
        if (history.any { !it.isVisibleTo(origin) }) {
            throw SecurityException("Unexpected order owner")
        }
        history
    }
}
