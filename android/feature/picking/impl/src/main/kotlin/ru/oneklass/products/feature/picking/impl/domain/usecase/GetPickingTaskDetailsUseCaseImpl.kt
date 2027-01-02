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
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingTaskDetailsUseCase

internal class GetPickingTaskDetailsUseCaseImpl(
    private val session: SessionReader,
    private val repository: PickingRepository
) : GetPickingTaskDetailsUseCase {

    override suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        orderId: String
    ): Result<PickingOrderDetails> {
        currentCoroutineContext().ensureActive()
        val preflightFailure = when {
            orderId.isBlank() -> IllegalArgumentException("Order ID must not be blank")
            origin.role != UserRole.EMPLOYEE || !origin.canManageStore(storeId) || !session.isCurrent(origin) ->
                PickingAccessDeniedException("Employee session required for channel ${storeId.value}")
            else -> null
        }
        if (preflightFailure != null) return Result.failure(preflightFailure)

        val result = repository.loadOrderDetails(storeId = storeId, orderId = orderId)
        currentCoroutineContext().ensureActive()
        val error = result.exceptionOrNull()
        if (error is CancellationException) throw error
        if (!session.isCurrent(origin)) {
            throw CancellationException("Employee session changed")
        }

        return result.mapCatching { details ->
            val invalidOrder = details.orderId != orderId ||
                !details.summary.belongsToStore(storeId) ||
                details.capabilities.isServerWarehouseIsolationEnforced
            if (invalidOrder) {
                throw PickingAccessDeniedException("Order $orderId is not accessible in channel ${storeId.value}")
            }
            details
        }
    }
}
