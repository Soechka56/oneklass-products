package ru.oneklass.products.feature.catalog.impl.data.mapper

import ru.oneklass.products.core.database.model.CachedCatalogPage
import ru.oneklass.products.core.database.model.CachedCatalogProduct
import ru.oneklass.products.core.database.model.CachedCatalogSnapshot
import ru.oneklass.products.core.database.model.CachedCatalogVariant
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageResult
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant

internal object SaleorCatalogCacheMapper {
    fun toCachedPage(result: CatalogPageResult, request: CatalogPageRequest): CachedCatalogPage = CachedCatalogPage(
        pageIndex = request.pageIndex,
        products = result.products.map { product ->
            CachedCatalogProduct(
                productId = product.productId,
                name = product.name,
                isAvailable = when (product.availability) {
                    CatalogAvailability.AVAILABLE -> true
                    CatalogAvailability.UNAVAILABLE -> false
                    CatalogAvailability.UNKNOWN -> null
                },
                thumbnailUrl = product.thumbnailUrl,
                variants = product.variants.map { variant ->
                    CachedCatalogVariant(
                        variantId = variant.variantId,
                        name = variant.name,
                        price = variant.price,
                        quantityAvailable = variant.quantityAvailable
                    )
                }
            )
        },
        pageCursor = request.afterCursor,
        nextCursor = result.nextCursor,
        hasNextPage = result.hasNextPage,
        totalCount = result.totalCount,
        updatedAtEpochMs = result.updatedAtEpochMs
    )

    fun toStaleDomainResult(snapshot: CachedCatalogSnapshot): CatalogPageResult {
        var snapshotCurrency: CurrencyCode? = null
        val products = snapshot.products.map { cached ->
            val domainVariants = cached.variants.map { variant ->
                CatalogVariant(
                    variantId = variant.variantId,
                    name = variant.name,
                    price = variant.price,
                    stockState = SaleorCatalogMapper.mapStockState(variant.quantityAvailable),
                    hasFreshPrice = false
                )
            }
            snapshotCurrency = SaleorCatalogMapper.ensureSingleCurrency(
                current = snapshotCurrency,
                variants = domainVariants,
                channelSlug = snapshot.scope.channelSlug
            )
            CatalogProduct(
                productId = cached.productId,
                name = cached.name,
                availability = SaleorCatalogMapper.mapAvailability(cached.isAvailable),
                thumbnailUrl = cached.thumbnailUrl?.trim()?.takeIf { it.isNotEmpty() },
                variants = domainVariants
            )
        }

        return CatalogPageResult(
            products = products,
            nextCursor = snapshot.nextCursor,
            hasNextPage = snapshot.hasNextPage,
            totalCount = snapshot.totalCount,
            isStale = true,
            updatedAtEpochMs = snapshot.updatedAtEpochMs,
            allowsOrdering = false
        )
    }
}
