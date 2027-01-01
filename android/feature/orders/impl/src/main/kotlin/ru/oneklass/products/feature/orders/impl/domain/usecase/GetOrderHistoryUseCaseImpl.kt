package ru.oneklass.products.feature.orders.impl.domain.usecase

import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.common.session.runForCustomer
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.repository.OrderReader
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderHistoryUseCase

internal class GetOrderHistoryUseCaseImpl(private val session: SessionReader, private val orders: OrderReader) :
    GetOrderHistoryUseCase {
    override suspend operator fun invoke(origin: AccessScope): Result<List<OrderSummary>> =
        session.runForCustomer(origin) {
            orders.history().map { it.toList() }
        }.mapCatching { history ->
            if (history.any { !it.isVisibleTo(origin) }) {
                throw SecurityException("Unexpected order owner")
            }
            history
        }
}
