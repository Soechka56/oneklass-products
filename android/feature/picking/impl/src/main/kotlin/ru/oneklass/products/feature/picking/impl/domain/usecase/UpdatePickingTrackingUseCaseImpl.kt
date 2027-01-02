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
import ru.oneklass.products.feature.picking.api.domain.usecase.UpdatePickingTrackingUseCase

internal class UpdatePickingTrackingUseCaseImpl(
    private val session: SessionReader,
    private val repository: PickingRepository
) : UpdatePickingTrackingUseCase {

    override suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        fulfillmentId: String,
        trackingNumber: String,
        notifyCustomer: Boolean
    ): Result<PickingOrderDetails> {
        currentCoroutineContext().ensureActive()
        val trimmedTracking = trackingNumber.trim()
        val preflightFailure = when {
            fulfillmentId.isBlank() -> IllegalArgumentException("Fulfillment ID must not be blank")
            trimmedTracking.isEmpty() -> IllegalArgumentException("Tracking number must not be blank")
            origin.role != UserRole.EMPLOYEE || !origin.canManageStore(storeId) || !session.isCurrent(origin) ->
                PickingAccessDeniedException("Employee session required for channel ${storeId.value}")
            else -> null
        }
        if (preflightFailure != null) return Result.failure(preflightFailure)

        val result = repository.updateFulfillmentTracking(
            storeId = storeId,
            fulfillmentId = fulfillmentId,
            trackingNumber = trimmedTracking,
            notifyCustomer = notifyCustomer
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
                    "Updated tracking fulfillment $fulfillmentId belongs to an inaccessible channel"
                )
            }
            details
        }
    }
}
