package ru.oneklass.products.feature.stock.impl.data.repository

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
import ru.oneklass.products.feature.stock.api.domain.model.StockAccessDeniedException
import ru.oneklass.products.feature.stock.api.domain.model.StockInventoryPage
import ru.oneklass.products.feature.stock.api.domain.model.StockPosition
import ru.oneklass.products.feature.stock.api.domain.model.StockUnavailableException
import ru.oneklass.products.feature.stock.api.domain.repository.StockRepository
import ru.oneklass.products.feature.stock.impl.data.api.SaleorStockQuery
import ru.oneklass.products.feature.stock.impl.data.mapper.SaleorStockMapper

internal class StockRepositoryImpl(
    private val session: SessionReader,
    private val client: SaleorGraphQlClient,
    private val defaultPageSize: Int = StockRepository.DEFAULT_PAGE_SIZE,
    private val maxPositionLookupPages: Int = DEFAULT_MAX_POSITION_LOOKUP_PAGES
) : StockRepository {

    init {
        require(defaultPageSize > 0) { "defaultPageSize must be positive" }
        require(maxPositionLookupPages > 0) { "maxPositionLookupPages must be positive" }
    }

    private data class CacheOwnerKey(val userId: UserId, val generation: SessionGeneration, val activeStoreId: StoreId?)

    private val cacheMutex = Mutex()
    private var cacheOwner: CacheOwnerKey? = null
    private val cachedPositions = LinkedHashMap<Pair<StoreId, String>, StockPosition>()

    override suspend fun loadInventory(
        storeId: StoreId,
        query: String?,
        afterCursor: String?
    ): Result<StockInventoryPage> {
        currentCoroutineContext().ensureActive()
        val origin = requireAuthorizedEmployee(storeId)
        return if (origin == null) {
            clearLocalSession()
            Result.failure(StockAccessDeniedException("Employee access required for store ${storeId.value}"))
        } else {
            evictIfSessionChanged(origin)
            fetchInventoryPage(origin = origin, storeId = storeId, query = query, afterCursor = afterCursor)
        }
    }

    override suspend fun loadPosition(storeId: StoreId, variantId: String): Result<StockPosition> {
        currentCoroutineContext().ensureActive()
        if (variantId.isBlank()) {
            return Result.failure(IllegalArgumentException("Variant ID must not be blank"))
        }
        val origin = requireAuthorizedEmployee(storeId)
        return if (origin == null) {
            clearLocalSession()
            Result.failure(StockAccessDeniedException("Employee access required for store ${storeId.value}"))
        } else {
            evictIfSessionChanged(origin)
            lookupPositionAcrossPages(origin = origin, storeId = storeId, variantId = variantId)
        }
    }

    override suspend fun clearLocalSession() {
        cacheMutex.withLock {
            cacheOwner = null
            cachedPositions.clear()
        }
    }

    private suspend fun lookupPositionAcrossPages(
        origin: AccessScope,
        storeId: StoreId,
        variantId: String
    ): Result<StockPosition> {
        val seenCursors = HashSet<String>()
        var cursor: String? = null
        var pagesFetched = 0
        var outcome: Result<StockPosition>? = null

        while (pagesFetched < maxPositionLookupPages && outcome == null) {
            val pageResult = fetchInventoryPage(
                origin = origin,
                storeId = storeId,
                query = null,
                afterCursor = cursor
            )
            val page = pageResult.getOrNull()
            val matched = page?.items?.firstOrNull { it.variantId == variantId }
            val next = page?.nextCursor?.takeIf { page.hasNextPage && seenCursors.add(it) }
            when {
                page == null -> outcome = Result.failure(
                    pageResult.exceptionOrNull() ?: StockUnavailableException("Stock load failed")
                )
                matched != null -> outcome = Result.success(matched)
                next == null -> break
                else -> {
                    pagesFetched++
                    cursor = next
                }
            }
        }
        return outcome ?: Result.failure(StockUnavailableException("Stock position '$variantId' not found"))
    }

    private suspend fun fetchInventoryPage(
        origin: AccessScope,
        storeId: StoreId,
        query: String?,
        afterCursor: String?
    ): Result<StockInventoryPage> {
        val operation = SaleorStockQuery.stocksPage(
            first = defaultPageSize,
            afterCursor = afterCursor,
            searchQuery = query
        )
        return when (val response = client.execute(operation)) {
            is SaleorResult.Failure -> {
                ensureSessionStillAuthorized(origin, storeId)
                val error = SaleorStockMapper.mapNetworkError(response.error)
                if (error is StockAccessDeniedException) clearLocalSession()
                Result.failure(error)
            }
            is SaleorResult.Success -> {
                ensureSessionStillAuthorized(origin, storeId)
                try {
                    val page = SaleorStockMapper.mapInventoryPage(
                        response = response.data,
                        storeId = storeId,
                        afterCursor = afterCursor
                    )
                    cachePositions(origin = origin, storeId = storeId, positions = page.items)
                    Result.success(page)
                } catch (denied: StockAccessDeniedException) {
                    clearLocalSession()
                    Result.failure(denied)
                } catch (unavailable: StockUnavailableException) {
                    Result.failure(unavailable)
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
                cachedPositions.clear()
            }
            cacheOwner = key
        }
    }

    private suspend fun cachePositions(origin: AccessScope, storeId: StoreId, positions: List<StockPosition>) {
        ensureSessionStillAuthorized(origin, storeId)
        val key = CacheOwnerKey(origin.userId, origin.generation, origin.activeStoreId)
        cacheMutex.withLock {
            if (!session.isCurrent(origin)) {
                throw CancellationException("Employee session changed")
            }
            cacheOwner = key
            positions.forEach { position ->
                cachedPositions[storeId to position.variantId] = position
            }
        }
    }

    companion object {
        private const val DEFAULT_MAX_POSITION_LOOKUP_PAGES: Int = 5
    }
}
