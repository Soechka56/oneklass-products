package ru.oneklass.products.feature.orders.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary

/** Загружает историю заказов текущего покупателя. */
interface GetOrderHistoryUseCase {
    /** Возвращает заказы, видимые в области доступа [origin]. */
    suspend operator fun invoke(origin: AccessScope): Result<List<OrderSummary>>
}
