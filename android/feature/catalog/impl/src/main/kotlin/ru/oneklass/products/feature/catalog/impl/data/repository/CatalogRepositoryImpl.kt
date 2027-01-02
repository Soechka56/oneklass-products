package ru.oneklass.products.feature.catalog.impl.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.database.model.CatalogCacheAccount
import ru.oneklass.products.core.database.model.CatalogCacheScope
import ru.oneklass.products.core.database.store.CatalogCacheStore
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogCategoryInfo
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataErrorReason
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogNetworkErrorKind
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogNetworkException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageResult
import ru.oneklass.products.feature.catalog.api.domain.repository.CatalogRepository
import ru.oneklass.products.feature.catalog.impl.data.api.SaleorCatalogCategoriesQuery
import ru.oneklass.products.feature.catalog.impl.data.api.SaleorCatalogQuery
import ru.oneklass.products.feature.catalog.impl.data.dto.SaleorCatalogDataDto
import ru.oneklass.products.feature.catalog.impl.data.mapper.SaleorCatalogCacheMapper
import ru.oneklass.products.feature.catalog.impl.data.mapper.SaleorCatalogMapper

class CatalogRepositoryImpl(
    private val client: SaleorGraphQlClient,
    private val cacheStore: CatalogCacheStore,
    private val clock: () -> Long = System::currentTimeMillis
) : CatalogRepository {
    override suspend fun getPage(accessScope: AccessScope?, request: CatalogPageRequest): Result<CatalogPageResult> =
        getPage(accessScope = accessScope, request = request, shouldPersist = { true })

    override suspend fun getPage(
        accessScope: AccessScope?,
        request: CatalogPageRequest,
        shouldPersist: () -> Boolean
    ): Result<CatalogPageResult> {
        currentCoroutineContext().ensureActive()
        val cacheScope = toCacheScope(accessScope, request)
        val operation = SaleorCatalogQuery.createOperation(request)

        return when (val response = client.execute(operation)) {
            is SaleorResult.Success -> handleNetworkSuccess(cacheScope, request, response.data, shouldPersist)
            is SaleorResult.Failure -> handleNetworkFailure(cacheScope, request, response.error)
        }
    }

    override suspend fun getCategories(channelSlug: String): Result<List<CatalogCategoryInfo>> {
        currentCoroutineContext().ensureActive()
        if (channelSlug.isBlank()) {
            return Result.failure(IllegalArgumentException("Catalog channelSlug must not be blank"))
        }
        val operation = SaleorCatalogCategoriesQuery.createOperation(channelSlug = channelSlug)
        return when (val response = client.execute(operation)) {
            is SaleorResult.Success -> Result.success(SaleorCatalogMapper.mapCategories(response.data))
            is SaleorResult.Failure -> Result.failure(toNetworkException(response.error))
        }
    }

    private suspend fun handleNetworkSuccess(
        cacheScope: CatalogCacheScope,
        request: CatalogPageRequest,
        data: SaleorCatalogDataDto,
        shouldPersist: () -> Boolean
    ): Result<CatalogPageResult> {
        currentCoroutineContext().ensureActive()
        val mappedResult = try {
            Result.success(
                SaleorCatalogMapper.mapNetworkPage(
                    data = data,
                    request = request,
                    updatedAtEpochMs = clock()
                )
            )
        } catch (error: CatalogDataException) {
            Result.failure(error)
        }

        val mapped = mappedResult.getOrNull()
        val crossPageError = if (mapped != null && request.pageIndex > 0) {
            checkCrossPageCurrency(cacheScope, request, mapped.currency)
        } else {
            null
        }

        return when {
            mapped == null -> Result.failure(mappedResult.exceptionOrNull()!!)
            crossPageError != null -> Result.failure(crossPageError)
            else -> {
                val cachedPage = SaleorCatalogCacheMapper.toCachedPage(mapped.result, request)
                currentCoroutineContext().ensureActive()
                // Не записываем ответ в Room, если поколение или область сессии уже устарели к моменту ответа.
                if (shouldPersist()) {
                    if (request.pageIndex == 0) {
                        cacheStore.replaceFirstPage(cacheScope, cachedPage)
                    } else {
                        cacheStore.upsertPage(cacheScope, cachedPage)
                    }
                }
                Result.success(mapped.result)
            }
        }
    }

    private suspend fun handleNetworkFailure(
        cacheScope: CatalogCacheScope,
        request: CatalogPageRequest,
        error: SaleorNetworkError
    ): Result<CatalogPageResult> {
        currentCoroutineContext().ensureActive()
        val exception = toNetworkException(error)
        // Кэш-фоллбэк допустим только для первой страницы текущей области и не разрешает оформление заказа.
        val snapshot = if (request.pageIndex == 0 && error.isTransientFailure()) {
            cacheStore.readSnapshot(cacheScope)
        } else {
            null
        }
        return if (snapshot == null) {
            Result.failure(exception)
        } else {
            try {
                Result.success(SaleorCatalogCacheMapper.toStaleDomainResult(snapshot))
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (dataError: CatalogDataException) {
                Result.failure(dataError)
            }
        }
    }

    private suspend fun checkCrossPageCurrency(
        cacheScope: CatalogCacheScope,
        request: CatalogPageRequest,
        pageCurrency: CurrencyCode?
    ): CatalogDataException? {
        if (pageCurrency == null) return null
        val existingCurrency = cacheStore.readSnapshot(cacheScope)
            ?.products
            ?.asSequence()
            ?.flatMap { it.variants.asSequence() }
            ?.mapNotNull { it.price?.currency }
            ?.firstOrNull()
        return if (existingCurrency != null && existingCurrency != pageCurrency) {
            CatalogDataException(
                reason = CatalogDataErrorReason.MIXED_CURRENCY,
                message = "Mixed currencies across pages for channel '${request.channelSlug}': " +
                    "${existingCurrency.code} vs ${pageCurrency.code}"
            )
        } else {
            null
        }
    }

    private fun toCacheScope(accessScope: AccessScope?, request: CatalogPageRequest): CatalogCacheScope {
        val scopedSortKey = request.categoryId?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { "${request.sortKey}|cat:$it" }
            ?: request.sortKey
        return CatalogCacheScope(
            account = accessScope?.let { CatalogCacheAccount.Authenticated(it.userId) } ?: CatalogCacheAccount.Guest,
            storeId = accessScope?.activeStoreId,
            channelSlug = request.channelSlug,
            query = request.query.trim(),
            sortKey = scopedSortKey
        )
    }

    private fun SaleorNetworkError.isTransientFailure(): Boolean = when (this) {
        SaleorNetworkError.Timeout,
        SaleorNetworkError.NetworkUnavailable,
        is SaleorNetworkError.ServerError,
        is SaleorNetworkError.RateLimited -> true

        is SaleorNetworkError.Unauthorized,
        is SaleorNetworkError.Forbidden,
        is SaleorNetworkError.HttpClientError,
        SaleorNetworkError.InvalidJson,
        is SaleorNetworkError.GraphQlErrors,
        SaleorNetworkError.EmptyData,
        is SaleorNetworkError.MutationErrors -> false
    }

    private fun toNetworkException(error: SaleorNetworkError): CatalogNetworkException = when (error) {
        SaleorNetworkError.Timeout -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.TIMEOUT,
            message = "Saleor catalog request timed out"
        )
        SaleorNetworkError.NetworkUnavailable -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.NETWORK_UNAVAILABLE,
            message = "Network unavailable while loading Saleor catalog"
        )
        is SaleorNetworkError.Unauthorized -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.UNAUTHORIZED,
            message = "Unauthorized Saleor catalog response",
            errorCode = error.code
        )
        is SaleorNetworkError.Forbidden -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.FORBIDDEN,
            message = "Forbidden Saleor catalog response",
            errorCode = error.code
        )
        is SaleorNetworkError.RateLimited -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.RATE_LIMITED,
            message = "Saleor catalog request rate limited",
            retryAfterSeconds = error.retryAfterSeconds
        )
        is SaleorNetworkError.ServerError -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.SERVER_ERROR,
            message = "Saleor server error HTTP ${error.statusCode}",
            statusCode = error.statusCode
        )
        is SaleorNetworkError.HttpClientError -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.HTTP_CLIENT_ERROR,
            message = "Saleor HTTP client error ${error.statusCode}",
            statusCode = error.statusCode
        )
        SaleorNetworkError.InvalidJson -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.INVALID_JSON,
            message = "Invalid JSON received from Saleor catalog"
        )
        is SaleorNetworkError.GraphQlErrors -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.GRAPHQL_ERROR,
            message = error.errors.firstOrNull()?.safeMessage ?: "Saleor GraphQL error",
            errorCode = error.errors.firstOrNull()?.code
        )
        SaleorNetworkError.EmptyData -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.EMPTY_DATA,
            message = "Saleor catalog response contained empty data"
        )
        is SaleorNetworkError.MutationErrors -> CatalogNetworkException(
            kind = CatalogNetworkErrorKind.MUTATION_ERROR,
            message = error.errors.firstOrNull()?.safeMessage ?: "Saleor mutation error",
            errorCode = error.errors.firstOrNull()?.code
        )
    }
}
