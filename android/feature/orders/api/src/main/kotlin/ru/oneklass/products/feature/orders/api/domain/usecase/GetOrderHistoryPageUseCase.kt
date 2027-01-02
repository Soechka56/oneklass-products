package ru.oneklass.products.feature.orders.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository

/** Загружает страницу истории заказов текущего покупателя с курсорной пагинацией. */
interface GetOrderHistoryPageUseCase {
    /** Возвращает страницу заказов, видимых в области доступа [origin]. */
    suspend operator fun invoke(
        origin: AccessScope,
        first: Int = OrderRepository.DEFAULT_PAGE_SIZE,
        afterCursor: String? = null
    ): Result<OrderHistoryPage>
}
