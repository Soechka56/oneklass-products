package ru.oneklass.products.feature.catalog.impl.data.repository

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataErrorReason
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogDataException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogNetworkErrorKind
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogNetworkException
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProductDetails
import ru.oneklass.products.feature.catalog.api.domain.repository.ProductDetailsRepository
import ru.oneklass.products.feature.catalog.impl.data.api.SaleorProductDetailsQuery
import ru.oneklass.products.feature.catalog.impl.data.mapper.SaleorProductDetailsMapper

class ProductDetailsRepositoryImpl(
    private val client: SaleorGraphQlClient,
    private val clock: () -> Long = System::currentTimeMillis
) : ProductDetailsRepository {

    override suspend fun getProductDetails(
        accessScope: AccessScope?,
        productId: String,
        channelSlug: String
    ): Result<CatalogProductDetails> {
        currentCoroutineContext().ensureActive()
        val normalizedId = productId.trim()
        val normalizedChannel = channelSlug.trim()
        return when {
            normalizedId.isEmpty() -> Result.failure(IllegalArgumentException("Product ID must not be blank"))
            normalizedChannel.isEmpty() -> Result.failure(IllegalArgumentException("Channel slug must not be blank"))
            else -> fetchRemoteDetails(normalizedId, normalizedChannel)
        }
    }

    private suspend fun fetchRemoteDetails(productId: String, channelSlug: String): Result<CatalogProductDetails> {
        val operation = SaleorProductDetailsQuery.createOperation(productId, channelSlug)
        return when (val response = client.execute(operation)) {
            is SaleorResult.Failure -> Result.failure(mapNetworkError(response.error))
            is SaleorResult.Success -> {
                val node = response.data.product
                if (node == null) {
                    Result.failure(
                        CatalogDataException(
                            reason = CatalogDataErrorReason.MISSING_PRODUCTS,
                            message = "Product '$productId' is unavailable in channel '$channelSlug'"
                        )
                    )
                } else {
                    try {
                        Result.success(
                            SaleorProductDetailsMapper.mapProductDetails(
                                node = node,
                                channelSlug = channelSlug,
                                updatedAtEpochMs = clock()
                            )
                        )
                    } catch (dataError: CatalogDataException) {
                        Result.failure(dataError)
                    }
                }
            }
        }
    }

    private fun mapNetworkError(error: SaleorNetworkError): CatalogNetworkException = when (error) {
        SaleorNetworkError.Timeout -> CatalogNetworkException(CatalogNetworkErrorKind.TIMEOUT, "Request timed out")
        SaleorNetworkError.NetworkUnavailable ->
            CatalogNetworkException(CatalogNetworkErrorKind.NETWORK_UNAVAILABLE, "Network unavailable")
        is SaleorNetworkError.Unauthorized ->
            CatalogNetworkException(CatalogNetworkErrorKind.UNAUTHORIZED, "Unauthorized", errorCode = error.code)
        is SaleorNetworkError.Forbidden ->
            CatalogNetworkException(CatalogNetworkErrorKind.FORBIDDEN, "Forbidden", errorCode = error.code)
        is SaleorNetworkError.RateLimited -> CatalogNetworkException(
            CatalogNetworkErrorKind.RATE_LIMITED,
            "Rate limited",
            retryAfterSeconds = error.retryAfterSeconds
        )
        is SaleorNetworkError.ServerError -> CatalogNetworkException(
            CatalogNetworkErrorKind.SERVER_ERROR,
            "Server error HTTP ${error.statusCode}",
            statusCode = error.statusCode
        )
        is SaleorNetworkError.HttpClientError -> CatalogNetworkException(
            CatalogNetworkErrorKind.HTTP_CLIENT_ERROR,
            "HTTP client error ${error.statusCode}",
            statusCode = error.statusCode
        )
        SaleorNetworkError.InvalidJson -> CatalogNetworkException(CatalogNetworkErrorKind.INVALID_JSON, "Invalid JSON")
        SaleorNetworkError.EmptyData -> CatalogNetworkException(CatalogNetworkErrorKind.EMPTY_DATA, "Empty data")
        is SaleorNetworkError.GraphQlErrors -> CatalogNetworkException(
            CatalogNetworkErrorKind.GRAPHQL_ERROR,
            error.errors.firstOrNull()?.safeMessage ?: "GraphQL error",
            errorCode = error.errors.firstOrNull()?.code
        )
        is SaleorNetworkError.MutationErrors -> CatalogNetworkException(
            CatalogNetworkErrorKind.MUTATION_ERROR,
            error.errors.firstOrNull()?.safeMessage ?: "Mutation error",
            errorCode = error.errors.firstOrNull()?.code
        )
    }
}
