package ru.oneklass.products.feature.orders.impl.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.OrderAccessDeniedException
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryPage
import ru.oneklass.products.feature.orders.api.domain.model.OrderUnavailableException
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.impl.data.api.SaleorOrdersQuery
import ru.oneklass.products.feature.orders.impl.data.mapper.SaleorOrderMapper

internal data class OrderCacheSnapshot(val detailOrderIds: Set<String>, val historyOrderIds: List<String>)

/**
 * Реализация чтения заказов текущего покупателя через Saleor GraphQL API.
 *
 * Гарантирует:
 * - изоляцию кэша строго по `(userId, generation)` с мгновенной очисткой при смене аккаунта и отказе доступа;
 * - проверку владельца и идентификатора заказа до публикации данных;
 * - курсорную пагинацию без дубликатов и защиту от циклов курсора.
 */
class OrderRepositoryImpl(
    private val session: SessionReader,
    private val client: SaleorGraphQlClient,
    private val defaultPageSize: Int = OrderRepository.DEFAULT_PAGE_SIZE,
    private val maxHistoryPages: Int = DEFAULT_MAX_HISTORY_PAGES
) : OrderRepository {

    init {
        require(defaultPageSize > 0) { "defaultPageSize must be positive" }
        require(maxHistoryPages > 0) { "maxHistoryPages must be positive" }
    }

    private data class CacheOwnerKey(val userId: UserId, val generation: SessionGeneration)

    private val cacheMutex = Mutex()
    private var cacheOwner: CacheOwnerKey? = null
    private val cachedDetailsById = LinkedHashMap<String, CustomerOrderDetails>()
    private var cachedHistory: List<OrderSummary>? = null

    override suspend fun history(): Result<List<OrderSummary>> {
        currentCoroutineContext().ensureActive()
        val origin = requireCustomerScope()
        return if (origin == null) {
            clearCache()
            Result.failure(OrderAccessDeniedException("Customer session required"))
        } else {
            evictIfSessionOwnerChanged(origin)
            loadAllHistoryPages(origin)
        }
    }

    private suspend fun loadAllHistoryPages(origin: AccessScope): Result<List<OrderSummary>> {
        val accumulated = LinkedHashMap<String, OrderSummary>()
        val seenCursors = HashSet<String>()
        var cursor: String? = null
        var pagesFetched = 0
        var failure: Throwable? = null

        while (pagesFetched < maxHistoryPages && failure == null) {
            val pageResult = fetchSinglePage(origin, defaultPageSize, cursor)
            val page = pageResult.getOrNull()
            if (page == null) {
                failure = pageResult.exceptionOrNull()
            } else {
                for (summary in page.items) {
                    accumulated.putIfAbsent(summary.orderId, summary)
                }
                pagesFetched++
                val next = page.nextCursor
                if (!page.hasNextPage || next == null || !seenCursors.add(next)) {
                    break
                }
                cursor = next
            }
        }

        val failed = failure
        return if (failed != null) {
            Result.failure(failed)
        } else {
            val ordered = accumulated.values.toList()
            cacheHistoryForOrigin(origin, ordered)
            Result.success(ordered)
        }
    }

    override suspend fun historyPage(first: Int, afterCursor: String?): Result<OrderHistoryPage> {
        currentCoroutineContext().ensureActive()
        val origin = requireCustomerScope()
        return when {
            first <= 0 -> Result.failure(IllegalArgumentException("Page size must be positive"))
            origin == null -> {
                clearCache()
                Result.failure(OrderAccessDeniedException("Customer session required"))
            }
            else -> {
                evictIfSessionOwnerChanged(origin)
                fetchSinglePage(origin, first, afterCursor)
            }
        }
    }

    override suspend fun order(orderId: String): Result<OrderSummary> =
        orderDetails(orderId).map(CustomerOrderDetails::summary)

    override suspend fun orderDetails(orderId: String): Result<CustomerOrderDetails> {
        currentCoroutineContext().ensureActive()
        val origin = requireCustomerScope()
        return when {
            orderId.isBlank() -> Result.failure(IllegalArgumentException("Order ID required"))
            origin == null -> {
                clearCache()
                Result.failure(OrderAccessDeniedException("Customer session required"))
            }
            else -> {
                evictIfSessionOwnerChanged(origin)
                fetchOrderDetails(origin, orderId)
            }
        }
    }

    override suspend fun clearCache() {
        cacheMutex.withLock {
            cacheOwner = null
            cachedHistory = null
            cachedDetailsById.clear()
        }
    }

    internal suspend fun cacheSnapshot(): OrderCacheSnapshot = cacheMutex.withLock {
        OrderCacheSnapshot(
            detailOrderIds = cachedDetailsById.keys.toSet(),
            historyOrderIds = cachedHistory.orEmpty().map(OrderSummary::orderId)
        )
    }

    private suspend fun fetchSinglePage(
        origin: AccessScope,
        first: Int,
        afterCursor: String?
    ): Result<OrderHistoryPage> {
        val operation = SaleorOrdersQuery.customerOrdersPage(first = first, afterCursor = afterCursor)
        return when (val response = client.execute(operation)) {
            is SaleorResult.Failure -> {
                ensureSessionCurrent(origin)
                val error = SaleorOrderMapper.mapNetworkError(response.error)
                if (error is OrderAccessDeniedException) clearCache()
                Result.failure(error)
            }
            is SaleorResult.Success -> {
                ensureSessionCurrent(origin)
                try {
                    val page = SaleorOrderMapper.mapHistoryPage(
                        response = response.data,
                        expectedOwnerId = origin.userId,
                        afterCursor = afterCursor
                    )
                    if (afterCursor == null) {
                        cacheHistoryForOrigin(origin, page.items)
                    } else {
                        ensureSessionCurrent(origin)
                    }
                    Result.success(page)
                } catch (denied: OrderAccessDeniedException) {
                    clearCache()
                    Result.failure(denied)
                } catch (unavailable: OrderUnavailableException) {
                    Result.failure(unavailable)
                }
            }
        }
    }

    private suspend fun fetchOrderDetails(origin: AccessScope, orderId: String): Result<CustomerOrderDetails> {
        val operation = SaleorOrdersQuery.customerOrderDetails(orderId)
        return when (val response = client.execute(operation)) {
            is SaleorResult.Failure -> {
                ensureSessionCurrent(origin)
                val error = SaleorOrderMapper.mapNetworkError(response.error)
                if (error is OrderAccessDeniedException) clearCache()
                Result.failure(error)
            }
            is SaleorResult.Success -> {
                ensureSessionCurrent(origin)
                val orderDto = response.data.order
                if (orderDto == null) {
                    Result.failure(OrderUnavailableException("Order not found or unavailable"))
                } else {
                    try {
                        val details = SaleorOrderMapper.mapOrderDetails(
                            dto = orderDto,
                            expectedOrderId = orderId,
                            expectedOwnerId = origin.userId
                        )
                        cacheDetailsForOrigin(origin, details)
                        Result.success(details)
                    } catch (denied: OrderAccessDeniedException) {
                        clearCache()
                        Result.failure(denied)
                    } catch (unavailable: OrderUnavailableException) {
                        Result.failure(unavailable)
                    }
                }
            }
        }
    }

    private suspend fun evictIfSessionOwnerChanged(origin: AccessScope) {
        val key = CacheOwnerKey(origin.userId, origin.generation)
        cacheMutex.withLock {
            if (cacheOwner != null && cacheOwner != key) {
                cachedHistory = null
                cachedDetailsById.clear()
            }
            cacheOwner = key
        }
    }

    private suspend fun cacheHistoryForOrigin(origin: AccessScope, items: List<OrderSummary>) {
        ensureSessionCurrent(origin)
        val key = CacheOwnerKey(origin.userId, origin.generation)
        cacheMutex.withLock {
            ensureSessionCurrent(origin)
            cacheOwner = key
            cachedHistory = items
        }
    }

    private suspend fun cacheDetailsForOrigin(origin: AccessScope, details: CustomerOrderDetails) {
        ensureSessionCurrent(origin)
        val key = CacheOwnerKey(origin.userId, origin.generation)
        cacheMutex.withLock {
            ensureSessionCurrent(origin)
            cacheOwner = key
            cachedDetailsById[details.summary.orderId] = details
        }
    }

    private fun requireCustomerScope(): AccessScope? = session.access.value?.takeIf { it.role == UserRole.CUSTOMER }

    private fun ensureSessionCurrent(origin: AccessScope) {
        if (!session.isCurrent(origin)) {
            throw CancellationException("Customer session changed")
        }
    }

    companion object {
        private const val DEFAULT_MAX_HISTORY_PAGES: Int = 25
    }
}
