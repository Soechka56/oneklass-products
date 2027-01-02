package ru.oneklass.products.feature.picking.api.domain.usecase

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails

/** Выполняет серверную отгрузку заказа (`orderFulfill`) в разрешённом канале сотрудника. */
interface FulfillPickingOrderUseCase {
    /**
     * Подтверждает отгрузку по запросу [request] в канале [storeId] для области доступа [origin].
     * При передаче [expectedRemainingByLineId] дополнительно блокирует отгрузку сверх остатка к сборке.
     */
    suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        request: PickingFulfillRequest,
        expectedRemainingByLineId: Map<String, Int>? = null
    ): Result<PickingOrderDetails>
}
