package ru.oneklass.products.feature.picking.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails

/** Одобряет серверную отгрузку Saleor (`orderFulfillmentApprove`) в разрешённом канале сотрудника. */
interface ApprovePickingFulfillmentUseCase {
    /** Подтверждает отгрузку [fulfillmentId] в канале [storeId] для области доступа [origin]. */
    suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        fulfillmentId: String,
        notifyCustomer: Boolean = true
    ): Result<PickingOrderDetails>
}
