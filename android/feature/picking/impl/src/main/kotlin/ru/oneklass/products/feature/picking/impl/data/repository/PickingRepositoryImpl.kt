package ru.oneklass.products.feature.picking.impl.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingOrderDetails
import ru.oneklass.products.feature.picking.api.domain.model.PickingQueuePage
import ru.oneklass.products.feature.picking.api.domain.model.PickingUnavailableException
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.impl.data.api.SaleorPickingQuery
import ru.oneklass.products.feature.picking.impl.data.mapper.SaleorPickingMapper

internal class PickingRepositoryImpl(
    private val session: SessionReader,
    private val client: SaleorGraphQlClient,
    private val defaultPageSize: Int = PickingRepository.DEFAULT_PAGE_SIZE
) : PickingRepository {

    init {
        require(defaultPageSize > 0) { "defaultPageSize must be positive" }
    }

    private data class CacheOwnerKey(val userId: UserId, val generation: SessionGeneration, val activeStoreId: StoreId?)

    private val cacheMutex = Mutex()
    private var cacheOwner: CacheOwnerKey? = null
    private val cachedQueuePages = LinkedHashMap<Pair<StoreId, String?>, PickingQueuePage>()
    private val cachedOrderDetails = LinkedHashMap<Pair<StoreId, String>, PickingOrderDetails>()

    override suspend fun loadQueue(storeId: StoreId, afterCursor: String?): Result<PickingQueuePage> {
        currentCoroutineContext().ensureActive()
        val origin = requireAuthorizedEmployee(storeId)
        return if (origin == null) {
            clearLocalSession()
            Result.failure(PickingAccessDeniedException("Employee access required for channel ${storeId.value}"))
        } else {
            evictIfSessionChanged(origin)
            fetchQueuePage(origin = origin, storeId = storeId, afterCursor = afterCursor)
        }
    }

    override suspend fun loadOrderDetails(storeId: StoreId, orderId: String): Result<PickingOrderDetails> {
        currentCoroutineContext().ensureActive()
        if (orderId.isBlank()) {
            return Result.failure(IllegalArgumentException("Order ID must not be blank"))
        }
        val origin = requireAuthorizedEmployee(storeId)
        return if (origin == null) {
            clearLocalSession()
            Result.failure(PickingAccessDeniedException("Employee access required for channel ${storeId.value}"))
        } else {
            evictIfSessionChanged(origin)
            fetchOrderDetails(origin = origin, storeId = storeId, orderId = orderId)
        }
    }

    override suspend fun clearLocalSession() {
        cacheMutex.withLock {
            cacheOwner = null
            cachedQueuePages.clear()
            cachedOrderDetails.clear()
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
            is SaleorResult.Failure -> {
                ensureSessionStillAuthorized(origin, storeId)
                val error = SaleorPickingMapper.mapNetworkError(response.error)
                if (error is PickingAccessDeniedException) clearLocalSession()
                Result.failure(error)
            }
            is SaleorResult.Success -> {
                ensureSessionStillAuthorized(origin, storeId)
                try {
                    val page = SaleorPickingMapper.mapQueuePage(
                        response = response.data,
                        expectedStoreId = storeId,
                        afterCursor = afterCursor
                    )
                    cacheQueuePage(origin = origin, storeId = storeId, afterCursor = afterCursor, page = page)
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

    private suspend fun fetchOrderDetails(
        origin: AccessScope,
        storeId: StoreId,
        orderId: String
    ): Result<PickingOrderDetails> {
        val operation = SaleorPickingQuery.pickingOrderDetails(orderId = orderId)
        return when (val response = client.execute(operation)) {
            is SaleorResult.Failure -> {
                ensureSessionStillAuthorized(origin, storeId)
                val error = SaleorPickingMapper.mapNetworkError(response.error)
                if (error is PickingAccessDeniedException) clearLocalSession()
                Result.failure(error)
            }
            is SaleorResult.Success -> {
                ensureSessionStillAuthorized(origin, storeId)
                val orderDto = response.data.order
                if (orderDto == null) {
                    Result.failure(PickingUnavailableException("Order not found or unavailable"))
                } else {
                    try {
                        val details = SaleorPickingMapper.mapOrderDetails(
                            dto = orderDto,
                            expectedStoreId = storeId,
                            expectedOrderId = orderId
                        )
                        cacheOrderDetails(origin = origin, storeId = storeId, details = details)
                        Result.success(details)
                    } catch (denied: PickingAccessDeniedException) {
                        clearLocalSession()
                        Result.failure(denied)
                    } catch (unavailable: PickingUnavailableException) {
                        Result.failure(unavailable)
                    }
                }
            }
        }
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

    private suspend fun evictIfSessionChanged(origin: AccessScope) {
        val key = CacheOwnerKey(origin.userId, origin.generation, origin.activeStoreId)
        cacheMutex.withLock {
            if (cacheOwner != null && cacheOwner != key) {
                cachedQueuePages.clear()
                cachedOrderDetails.clear()
            }
            cacheOwner = key
        }
    }

    private suspend fun cacheQueuePage(
        origin: AccessScope,
        storeId: StoreId,
        afterCursor: String?,
        page: PickingQueuePage
    ) {
        ensureSessionStillAuthorized(origin, storeId)
        val key = CacheOwnerKey(origin.userId, origin.generation, origin.activeStoreId)
        cacheMutex.withLock {
            if (!session.isCurrent(origin)) {
                throw CancellationException("Employee session changed")
            }
            cacheOwner = key
            cachedQueuePages[storeId to afterCursor] = page
        }
    }

    private suspend fun cacheOrderDetails(origin: AccessScope, storeId: StoreId, details: PickingOrderDetails) {
        ensureSessionStillAuthorized(origin, storeId)
        val key = CacheOwnerKey(origin.userId, origin.generation, origin.activeStoreId)
        cacheMutex.withLock {
            if (!session.isCurrent(origin)) {
                throw CancellationException("Employee session changed")
            }
            cacheOwner = key
            cachedOrderDetails[storeId to details.orderId] = details
        }
    }
}
