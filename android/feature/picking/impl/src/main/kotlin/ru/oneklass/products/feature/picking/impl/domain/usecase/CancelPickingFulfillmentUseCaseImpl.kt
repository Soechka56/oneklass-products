package ru.oneklass.products.feature.picking.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.CancelPickingFulfillmentUseCase

internal class CancelPickingFulfillmentUseCaseImpl(
    private val session: SessionReader,
    private val repository: PickingRepository
) : CancelPickingFulfillmentUseCase {

    override suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        fulfillmentId: String,
        warehouseId: String
    ): Result<PickingOrderDetails> {
        currentCoroutineContext().ensureActive()
        val preflightFailure = when {
            fulfillmentId.isBlank() -> IllegalArgumentException("Fulfillment ID must not be blank")
            warehouseId.isBlank() -> IllegalArgumentException("Warehouse ID must not be blank")
            origin.role != UserRole.EMPLOYEE || !origin.canManageStore(storeId) || !session.isCurrent(origin) ->
                PickingAccessDeniedException("Employee session required for channel ${storeId.value}")
            else -> null
        }
        if (preflightFailure != null) return Result.failure(preflightFailure)

        val result = repository.cancelFulfillment(
            storeId = storeId,
            fulfillmentId = fulfillmentId,
            warehouseId = warehouseId
        )
        currentCoroutineContext().ensureActive()
        val error = result.exceptionOrNull()
        if (error is CancellationException) throw error
        if (!session.isCurrent(origin)) {
            throw CancellationException("Employee session changed")
        }

        return result.mapCatching { details ->
            val invalidOrder = !details.summary.belongsToStore(storeId) ||
                details.capabilities.isServerWarehouseIsolationEnforced
            if (invalidOrder) {
                throw PickingAccessDeniedException(
                    "Cancelled fulfillment $fulfillmentId belongs to an inaccessible channel"
                )
            }
            details
        }
    }
}
