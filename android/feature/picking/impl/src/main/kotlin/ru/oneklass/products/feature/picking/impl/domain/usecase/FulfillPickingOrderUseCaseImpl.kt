package ru.oneklass.products.feature.picking.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.api.domain.usecase.FulfillPickingOrderUseCase

internal class FulfillPickingOrderUseCaseImpl(
    private val session: SessionReader,
    private val repository: PickingRepository
) : FulfillPickingOrderUseCase {

    override suspend operator fun invoke(
        origin: AccessScope,
        storeId: StoreId,
        request: PickingFulfillRequest,
        expectedRemainingByLineId: Map<String, Int>?
    ): Result<PickingOrderDetails> {
        currentCoroutineContext().ensureActive()
        val preflightError = validatePreflight(origin, storeId, request, expectedRemainingByLineId)
        if (preflightError != null) return Result.failure(preflightError)

        val result = repository.fulfillOrder(storeId = storeId, request = request)
        currentCoroutineContext().ensureActive()
        val error = result.exceptionOrNull()
        if (error is CancellationException) throw error
        if (!session.isCurrent(origin)) {
            throw CancellationException("Employee session changed")
        }

        return result.mapCatching { details ->
            val invalidOrder = details.orderId != request.orderId ||
                !details.summary.belongsToStore(storeId) ||
                details.capabilities.isServerWarehouseIsolationEnforced
            if (invalidOrder) {
                throw PickingAccessDeniedException(
                    "Order ${request.orderId} is not accessible in channel ${storeId.value}"
                )
            }
            details
        }
    }

    private fun validatePreflight(
        origin: AccessScope,
        storeId: StoreId,
        request: PickingFulfillRequest,
        expectedRemainingByLineId: Map<String, Int>?
    ): Throwable? {
        val authorized = origin.role == UserRole.EMPLOYEE &&
            origin.canManageStore(storeId) &&
            session.isCurrent(origin)
        return when {
            !authorized -> PickingAccessDeniedException("Employee session required for channel ${storeId.value}")
            request.trackingNumber?.isBlank() == true ->
                IllegalArgumentException("Tracking number must not be blank when provided")
            else -> validateQuantities(request, expectedRemainingByLineId)
        }
    }

    private fun validateQuantities(
        request: PickingFulfillRequest,
        expectedRemainingByLineId: Map<String, Int>?
    ): Throwable? {
        val requestedByLine = LinkedHashMap<String, Int>(request.lines.size)
        var failure: Throwable? = null
        for (line in request.lines) {
            val lineSum = line.stocks.sumOf { it.quantity }
            if (lineSum <= 0 && failure == null) {
                failure = IllegalArgumentException("Fulfill quantity for line ${line.orderLineId} must be positive")
            }
            requestedByLine[line.orderLineId] = (requestedByLine[line.orderLineId] ?: 0) + lineSum
        }
        if (failure == null && expectedRemainingByLineId != null) {
            failure = requestedByLine.entries.firstNotNullOfOrNull { (lineId, requestedQty) ->
                val allowed = expectedRemainingByLineId[lineId]
                when {
                    allowed == null -> IllegalArgumentException("Order line $lineId is not present in order")
                    allowed <= 0 || requestedQty > allowed -> IllegalArgumentException(
                        "Cannot fulfill $requestedQty for line $lineId when quantityToFulfill is $allowed"
                    )
                    else -> null
                }
            }
        }
        return failure
    }
}
