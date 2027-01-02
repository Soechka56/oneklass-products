package ru.oneklass.products.feature.orders.impl.domain.usecase

import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.common.session.runForCustomer
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.model.OrderAccessDeniedException
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.usecase.GetOrderHistoryPageUseCase

internal class GetOrderHistoryPageUseCaseImpl(private val session: SessionReader, private val orders: OrderRepository) :
    GetOrderHistoryPageUseCase {
    override suspend operator fun invoke(
        origin: AccessScope,
        first: Int,
        afterCursor: String?
    ): Result<OrderHistoryPage> {
        if (first <= 0) {
            return Result.failure(IllegalArgumentException("Page size must be positive"))
        }

        return session.runForCustomer(origin) {
            orders.historyPage(first = first, afterCursor = afterCursor)
        }.mapCatching { page ->
            val items = page.items.toList()
            if (items.any { !it.isVisibleTo(origin) }) {
                throw OrderAccessDeniedException("Unexpected order owner")
            }
            val visibleIds = items.mapTo(HashSet(items.size)) { it.orderId }
            val filteredMeta = page.metadataByOrderId.filterKeys { it in visibleIds }
            page.copy(
                items = items,
                metadataByOrderId = filteredMeta
            )
        }
    }
}
