package ru.oneklass.products.feature.orders.api.domain.repository

import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage

/**
 * Расширенный репозиторий чтения заказов текущего покупателя поверх [OrderReader].
 * Обеспечивает курсорную пагинацию истории, подробные детали заказа и очистку изолированного кэша.
 */
interface OrderRepository : OrderReader {
    /** Загружает одну страницу истории заказов текущего покупателя с курсором [afterCursor]. */
    suspend fun historyPage(first: Int = DEFAULT_PAGE_SIZE, afterCursor: String? = null): Result<OrderHistoryPage>

    /** Загружает подробный состав, оплату, сборку и доставку заказа по серверному [orderId]. */
    suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails>

    /** Очищает локальный изолированный кэш заказов. */
    suspend fun clearCache()

    companion object {
        const val DEFAULT_PAGE_SIZE: Int = 20
    }
}
