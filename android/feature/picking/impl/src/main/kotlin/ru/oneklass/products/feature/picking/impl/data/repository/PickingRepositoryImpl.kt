package ru.oneklass.products.feature.picking.impl.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingFulfillRequest
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.model.PickingUnavailableException
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.impl.data.api.SaleorPickingMutations
import ru.oneklass.products.feature.picking.impl.data.api.SaleorPickingQuery
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderErrorDto
import ru.oneklass.products.feature.picking.impl.data.mapper.SaleorPickingMapper

internal class PickingRepositoryImpl(
    private val session: SessionReader,
    private val client: SaleorGraphQlClient,
    private val defaultPageSize: Int = PickingRepository.DEFAULT_PAGE_SIZE
) : PickingRepository {

    init {
        require(defaultPageSize > 0) { "defaultPageSize must be positive" }
    }

    private val cache = PickingSessionCache()

    override suspend fun loadQueue(storeId: StoreId, afterCursor: String?): Result<PickingQueuePage> =
        executeAuthorized(storeId) { origin ->
            fetchQueuePage(origin = origin, storeId = storeId, afterCursor = afterCursor)
        }

    override suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails> {
        if (orderId.isBlank()) {
            return Result.failure(IllegalArgumentException("Order ID must not be blank"))
        }
        return executeAuthorized(storeId) { origin ->
            executeOrderOperation(
                origin = origin,
                storeId = storeId,
                operation = SaleorPickingQuery.pickingOrderDetails(orderId = orderId),
                expectedOrderId = orderId,
                invalidateQueue = false,
                extractOrder = { it.order },
                extractErrors = { emptyList() }
            )
        }
    }

    override suspend fun fulfillOrder(storeId: StoreId, request: PickingFulfillRequest): Result<PickingOrderDetails> =
        executeAuthorized(storeId) { origin ->
            executeOrderOperation(
                origin = origin,
                storeId = storeId,
                operation = SaleorPickingMutations.orderFulfill(request),
                expectedOrderId = request.orderId,
                invalidateQueue = true,
                extractOrder = { it.orderFulfill?.order },
                extractErrors = { it.orderFulfill?.errors }
            )
        }

    override suspend fun approveFulfillment(
        storeId: StoreId,
        fulfillmentId: String,
        notifyCustomer: Boolean
    ): Result<PickingOrderDetails> {
        if (fulfillmentId.isBlank()) {
            return Result.failure(IllegalArgumentException("Fulfillment ID must not be blank"))
        }
        return executeAuthorized(storeId) { origin ->
            executeOrderOperation(
                origin = origin,
                storeId = storeId,
                operation = SaleorPickingMutations.approveFulfillment(
                    fulfillmentId = fulfillmentId,
                    notifyCustomer = notifyCustomer
                ),
                expectedOrderId = null,
                invalidateQueue = true,
                extractOrder = { it.orderFulfillmentApprove?.order },
                extractErrors = { it.orderFulfillmentApprove?.errors }
            )
        }
    }

    override suspend fun cancelFulfillment(
        storeId: StoreId,
        fulfillmentId: String,
        warehouseId: String
    ): Result<PickingOrderDetails> {
        if (fulfillmentId.isBlank() || warehouseId.isBlank()) {
            return Result.failure(IllegalArgumentException("Fulfillment ID and warehouse ID must not be blank"))
        }
        return executeAuthorized(storeId) { origin ->
            executeOrderOperation(
                origin = origin,
                storeId = storeId,
                operation = SaleorPickingMutations.cancelFulfillment(
                    fulfillmentId = fulfillmentId,
                    warehouseId = warehouseId
                ),
                expectedOrderId = null,
                invalidateQueue = true,
                extractOrder = { it.orderFulfillmentCancel?.order },
                extractErrors = { it.orderFulfillmentCancel?.errors }
            )
        }
    }

    override suspend fun updateFulfillmentTracking(
        storeId: StoreId,
        fulfillmentId: String,
        trackingNumber: String,
        notifyCustomer: Boolean
    ): Result<PickingOrderDetails> {
        val trimmedTracking = trackingNumber.trim()
        if (fulfillmentId.isBlank() || trimmedTracking.isEmpty()) {
            return Result.failure(IllegalArgumentException("Fulfillment ID and tracking number must not be blank"))
        }
        return executeAuthorized(storeId) { origin ->
            executeOrderOperation(
                origin = origin,
                storeId = storeId,
                operation = SaleorPickingMutations.updateTracking(
                    fulfillmentId = fulfillmentId,
                    trackingNumber = trimmedTracking,
                    notifyCustomer = notifyCustomer
                ),
                expectedOrderId = null,
                invalidateQueue = true,
                extractOrder = { it.orderFulfillmentUpdateTracking?.order },
                extractErrors = { it.orderFulfillmentUpdateTracking?.errors }
            )
        }
    }

    override suspend fun clearLocalSession() {
        cache.clear()
    }

    private suspend fun <R> executeAuthorized(storeId: StoreId, block: suspend (AccessScope) -> Result<R>): Result<R> {
        currentCoroutineContext().ensureActive()
        val origin = requireAuthorizedEmployee(storeId)
        return if (origin == null) {
            clearLocalSession()
            Result.failure(PickingAccessDeniedException("Employee access required for channel ${storeId.value}"))
        } else {
            cache.evictIfSessionChanged(origin)
            block(origin)
        }
    }

    private suspend fun fetchQueuePage(
        origin: AccessScope,
        storeId: StoreId,
        afterCursor: String?
    ): Result<PickingQueuePage> {
        val operation = SaleorPickingQuery.pickingQueuePage(
            channelSlug = storeId.value,
            first = defaultPageSize,
            afterCursor = afterCursor
        )
        return when (val response = client.execute(operation)) {
            is SaleorResult.Failure -> mapFailureAndCleanup(origin, storeId, response.error)
            is SaleorResult.Success -> {
                ensureSessionStillAuthorized(origin, storeId)
                try {
                    val page = SaleorPickingMapper.mapQueuePage(
                        response = response.data,
                        expectedStoreId = storeId,
                        afterCursor = afterCursor
                    )
                    cache.putQueuePage(origin, storeId, afterCursor, page) { session.isCurrent(origin) }
                    Result.success(page)
                } catch (denied: PickingAccessDeniedException) {
                    clearLocalSession()
                    Result.failure(denied)
                } catch (unavailable: PickingUnavailableException) {
                    Result.failure(unavailable)
                }
            }
        }
    }

    private suspend fun <T> executeOrderOperation(
        origin: AccessScope,
        storeId: StoreId,
        operation: SaleorOperation<T>,
        expectedOrderId: String?,
        invalidateQueue: Boolean,
        extractOrder: (T) -> SaleorPickingOrderDto?,
        extractErrors: (T) -> List<SaleorPickingOrderErrorDto?>?
    ): Result<PickingOrderDetails> = when (val response = client.execute(operation)) {
        is SaleorResult.Failure -> mapFailureAndCleanup(origin, storeId, response.error)
        is SaleorResult.Success -> {
            ensureSessionStillAuthorized(origin, storeId)
            val mutationError = SaleorPickingMapper.mapMutationErrors(extractErrors(response.data))
            if (mutationError != null) {
                if (mutationError is PickingAccessDeniedException) clearLocalSession()
                Result.failure(mutationError)
            } else {
                val orderDto = extractOrder(response.data)
                if (orderDto == null) {
                    Result.failure(PickingUnavailableException("Order not found or unavailable"))
                } else {
                    mapAndCacheOrder(origin, storeId, orderDto, expectedOrderId, invalidateQueue)
                }
            }
        }
    }

    private suspend fun mapAndCacheOrder(
        origin: AccessScope,
        storeId: StoreId,
        orderDto: SaleorPickingOrderDto,
        expectedOrderId: String?,
        invalidateQueue: Boolean
    ): Result<PickingOrderDetails> = try {
        val details = SaleorPickingMapper.mapOrderDetails(
            dto = orderDto,
            expectedStoreId = storeId,
            expectedOrderId = expectedOrderId
        )
        cache.putOrderDetails(
            origin = origin,
            storeId = storeId,
            details = details,
            invalidateStoreQueue = invalidateQueue
        ) { session.isCurrent(origin) }
        Result.success(details)
    } catch (denied: PickingAccessDeniedException) {
        clearLocalSession()
        Result.failure(denied)
    } catch (unavailable: PickingUnavailableException) {
        Result.failure(unavailable)
    }

    private suspend fun <R> mapFailureAndCleanup(
        origin: AccessScope,
        storeId: StoreId,
        networkError: SaleorNetworkError
    ): Result<R> {
        ensureSessionStillAuthorized(origin, storeId)
        val mapped = SaleorPickingMapper.mapNetworkError(networkError)
        if (mapped is PickingAccessDeniedException) clearLocalSession()
        return Result.failure(mapped)
    }

    private fun requireAuthorizedEmployee(storeId: StoreId): AccessScope? = session.access.value?.takeIf { scope ->
        scope.role == UserRole.EMPLOYEE && scope.canManageStore(storeId)
    }

    private suspend fun ensureSessionStillAuthorized(origin: AccessScope, storeId: StoreId) {
        currentCoroutineContext().ensureActive()
        if (!session.isCurrent(origin) || !origin.canManageStore(storeId)) {
            clearLocalSession()
            throw CancellationException("Employee session changed")
        }
    }
}
