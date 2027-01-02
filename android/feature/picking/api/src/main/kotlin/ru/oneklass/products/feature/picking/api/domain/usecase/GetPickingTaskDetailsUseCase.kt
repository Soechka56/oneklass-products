package ru.oneklass.products.feature.picking.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails

/** Загружает карточку задания на сборку заказа в разрешённом канале сотрудника. */
interface GetPickingTaskDetailsUseCase {
    /** Возвращает детали заказа [orderId] в канале [storeId] для области доступа [origin]. */
    suspend operator fun invoke(origin: AccessScope, storeId: StoreId, orderId: String): Result<PickingOrderDetails>
}
