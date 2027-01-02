package ru.oneklass.products.feature.picking.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails

/** Отменяет серверную отгрузку Saleor (`orderFulfillmentCancel`) с возвратом остатка на склад. */
interface CancelPickingFulfillmentUseCase {
    /** Отменяет отгрузку [fulfillmentId] на склад [warehouseId] в канале [storeId] для области [origin]. */
    suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        fulfillmentId: String,
        warehouseId: String
    ): Result<PickingOrderDetails>
}
