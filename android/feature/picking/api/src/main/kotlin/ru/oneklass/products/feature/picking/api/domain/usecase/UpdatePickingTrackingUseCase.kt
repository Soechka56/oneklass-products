package ru.oneklass.products.feature.picking.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails

/** Обновляет трек-номер серверной отгрузки Saleor (`orderFulfillmentUpdateTracking`). */
interface UpdatePickingTrackingUseCase {
    /** Сохраняет [trackingNumber] для отгрузки [fulfillmentId] в канале [storeId] для области [origin]. */
    suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        fulfillmentId: String,
        trackingNumber: String,
        notifyCustomer: Boolean = true
    ): Result<PickingOrderDetails>
}
