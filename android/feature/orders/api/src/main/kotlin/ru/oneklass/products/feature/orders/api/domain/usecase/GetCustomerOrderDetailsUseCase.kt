package ru.oneklass.products.feature.orders.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails

/** Загружает полные детали одного заказа текущего покупателя. */
interface GetCustomerOrderDetailsUseCase {
    /** Возвращает детали заказа [orderId], если он доступен в области доступа [origin]. */
    suspend operator fun invoke(origin: AccessScope, orderId: String): Result<CustomerOrderDetails>
}
