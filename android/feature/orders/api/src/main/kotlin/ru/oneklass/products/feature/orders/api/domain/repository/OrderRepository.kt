package ru.oneklass.products.feature.orders.api.domain.repository

import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.model.OrderUnsupportedActionException

/**
 * Расширенный репозиторий чтения заказов текущего покупателя поверх [OrderReader].
 * Обеспечивает курсорную пагинацию истории, подробные детали заказа и очистку изолированного кэша.
 */
interface OrderRepository : OrderReader {
    /** Загружает одну страницу истории заказов текущего покупателя с курсором [afterCursor]. */
    suspend fun historyPage(first: Int = DEFAULT_PAGE_SIZE, afterCursor: String? = null): Result<OrderHistoryPage>

    /** Загружает подробный состав, оплату, сборку и доставку заказа по серверному [orderId]. */
    suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails>

    /** Подтверждает пересчитанный состав заказа при недоборе (P2), если поддерживается сервером. */
    suspend fun acceptShortageProposal(orderId: String): Result<CustomerOrderDetails> = Result.failure(
        OrderUnsupportedActionException(
            message = "Server does not support accepting shortage proposal",
            actionCode = "SHORTAGE_ACCEPT_UNSUPPORTED"
        )
    )

    /** Отменяет заказ покупателя, если операция поддерживается сервером. */
    suspend fun cancelOrder(orderId: String): Result<CustomerOrderDetails> = Result.failure(
        OrderUnsupportedActionException(
            message = "Server does not support customer order cancellation",
            actionCode = "ORDER_CANCEL_UNSUPPORTED"
        )
    )

    /** Очищает локальный изолированный кэш заказов. */
    suspend fun clearCache()

    companion object {
        const val DEFAULT_PAGE_SIZE: Int = 20
    }
}
