package ru.oneklass.products.feature.catalog.api.domain.model

import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money

enum class CatalogAvailability {
    AVAILABLE,
    UNAVAILABLE,
    UNKNOWN
}

sealed interface CatalogStockState {
    data class InStock(val quantity: Int) : CatalogStockState {
        init {
            require(quantity > 0) { "InStock quantity must be positive, got $quantity" }
        }
    }

    data object OutOfStock : CatalogStockState

    data object Unknown : CatalogStockState
}

data class CatalogVariant(
    val variantId: String,
    val name: String,
    val price: Money?,
    val stockState: CatalogStockState,
    val hasFreshPrice: Boolean = price != null
) {
    init {
        require(variantId.isNotBlank()) { "CatalogVariant.variantId must not be blank" }
        require(!hasFreshPrice || price != null) {
            "CatalogVariant.hasFreshPrice cannot be true when price is null"
        }
    }

    val quantityAvailable: Int?
        get() = when (stockState) {
            is CatalogStockState.InStock -> stockState.quantity
            CatalogStockState.OutOfStock -> 0
            CatalogStockState.Unknown -> null
        }

    // Отсутствие свежей цены или нулевой остаток запрещают добавление варианта в корзину.
    val canOrder: Boolean
        get() = hasFreshPrice && price != null && stockState != CatalogStockState.OutOfStock
}

sealed interface CatalogVariantSelection {
    data class Single(val variant: CatalogVariant) : CatalogVariantSelection

    data class RequiresExplicitChoice(val variants: List<CatalogVariant>) : CatalogVariantSelection {
        init {
            require(variants.size > 1) {
                "RequiresExplicitChoice requires more than one variant, got ${variants.size}"
            }
        }
    }

    data object Unavailable : CatalogVariantSelection
}

sealed interface CatalogPriceSummary {
    data class Exact(val variantId: String, val price: Money) : CatalogPriceSummary

    data class Range(val minPrice: Money, val maxPrice: Money) : CatalogPriceSummary {
        init {
            require(minPrice.currency == maxPrice.currency) {
                "CatalogPriceSummary.Range cannot mix currencies: " +
                    "${minPrice.currency.code} vs ${maxPrice.currency.code}"
            }
            require(minPrice <= maxPrice) {
                "CatalogPriceSummary.Range minPrice must be <= maxPrice"
            }
        }
    }

    data object Unavailable : CatalogPriceSummary
}

data class CatalogProduct(
    val productId: String,
    val name: String,
    val availability: CatalogAvailability,
    val thumbnailUrl: String?,
    val variants: List<CatalogVariant>
) {
    init {
        require(productId.isNotBlank()) { "CatalogProduct.productId must not be blank" }
        require(name.isNotBlank()) { "CatalogProduct.name must not be blank" }
        val uniqueVariantIds = HashSet<String>(variants.size)
        var productCurrency: CurrencyCode? = null
        var productScale: Int? = null
        for (variant in variants) {
            require(variant.variantId != productId) {
                "CatalogVariant.variantId must differ from productId '$productId'"
            }
            require(uniqueVariantIds.add(variant.variantId)) {
                "CatalogProduct($productId) contains duplicate variantId '${variant.variantId}'"
            }
            val variantPrice = variant.price
            if (variantPrice != null) {
                if (productCurrency == null) {
                    productCurrency = variantPrice.currency
                    productScale = variantPrice.scale
                } else {
                    require(productCurrency == variantPrice.currency) {
                        "CatalogProduct($productId) mixes currencies: " +
                            "${productCurrency.code} vs ${variantPrice.currency.code}"
                    }
                    require(productScale == variantPrice.scale) {
                        "CatalogProduct($productId) mixes money scales for ${productCurrency.code}: " +
                            "$productScale vs ${variantPrice.scale}"
                    }
                }
            }
        }
    }

    val variantSelection: CatalogVariantSelection
        get() = when (variants.size) {
            0 -> CatalogVariantSelection.Unavailable
            1 -> CatalogVariantSelection.Single(variants.single())
            else -> CatalogVariantSelection.RequiresExplicitChoice(variants)
        }

    val priceSummary: CatalogPriceSummary
        get() = when (val selection = variantSelection) {
            CatalogVariantSelection.Unavailable -> CatalogPriceSummary.Unavailable
            is CatalogVariantSelection.Single -> {
                val singlePrice = selection.variant.price
                if (singlePrice != null) {
                    CatalogPriceSummary.Exact(selection.variant.variantId, singlePrice)
                } else {
                    CatalogPriceSummary.Unavailable
                }
            }
            is CatalogVariantSelection.RequiresExplicitChoice -> {
                val prices = selection.variants.mapNotNull { it.price }
                if (prices.isEmpty()) {
                    CatalogPriceSummary.Unavailable
                } else {
                    CatalogPriceSummary.Range(minPrice = prices.min(), maxPrice = prices.max())
                }
            }
        }

    val canOrder: Boolean
        get() = availability == CatalogAvailability.AVAILABLE && variants.any { it.canOrder }

    fun priceForVariant(variantId: String): Money? = variants.firstOrNull { it.variantId == variantId }?.price

    // Для мультивариантного товара вариант не выбирается молча: нужен явный выбор покупателя.
    fun resolveVariantForCart(selectedVariantId: String? = null): CatalogVariant? {
        if (availability != CatalogAvailability.AVAILABLE) return null
        val target = when (val selection = variantSelection) {
            CatalogVariantSelection.Unavailable -> null
            is CatalogVariantSelection.Single -> {
                if (selectedVariantId == null || selectedVariantId == selection.variant.variantId) {
                    selection.variant
                } else {
                    null
                }
            }
            is CatalogVariantSelection.RequiresExplicitChoice -> {
                selectedVariantId?.let { id -> selection.variants.firstOrNull { it.variantId == id } }
            }
        }
        return target?.takeIf { it.canOrder }
    }
}

data class CatalogCategoryInfo(val id: String, val name: String) {
    init {
        require(id.isNotBlank()) { "CatalogCategoryInfo.id must not be blank" }
        require(name.isNotBlank()) { "CatalogCategoryInfo.name must not be blank" }
    }
}

data class CatalogPageRequest(
    val channelSlug: String,
    val query: String = "",
    val sortKey: String = DEFAULT_SORT_KEY,
    val pageIndex: Int = 0,
    val pageSize: Int = DEFAULT_PAGE_SIZE,
    val afterCursor: String? = null,
    val categoryId: String? = null
) {
    init {
        require(channelSlug.isNotBlank()) { "CatalogPageRequest.channelSlug must not be blank" }
        require(sortKey.isNotBlank()) { "CatalogPageRequest.sortKey must not be blank" }
        require(pageIndex >= 0) { "CatalogPageRequest.pageIndex must be non-negative: $pageIndex" }
        require(pageSize in MIN_PAGE_SIZE..MAX_PAGE_SIZE) {
            "CatalogPageRequest.pageSize must be in $MIN_PAGE_SIZE..$MAX_PAGE_SIZE, got $pageSize"
        }
        require(pageIndex == 0 || !afterCursor.isNullOrEmpty()) {
            "CatalogPageRequest.afterCursor is required for pageIndex > 0"
        }
        require(pageIndex > 0 || afterCursor == null) {
            "CatalogPageRequest.afterCursor must be null for pageIndex == 0"
        }
        require(categoryId == null || categoryId.isNotBlank()) {
            "CatalogPageRequest.categoryId must not be blank when provided"
        }
    }

    companion object {
        const val DEFAULT_SORT_KEY: String = "default"
        const val DEFAULT_PAGE_SIZE: Int = 20
        const val MIN_PAGE_SIZE: Int = 1
        const val MAX_PAGE_SIZE: Int = 100
    }
}

data class CatalogPageResult(
    val products: List<CatalogProduct>,
    val nextCursor: String?,
    val hasNextPage: Boolean,
    val totalCount: Int?,
    val isStale: Boolean,
    val updatedAtEpochMs: Long,
    val allowsOrdering: Boolean = !isStale
) {
    init {
        require(!isStale || !allowsOrdering) {
            "Stale catalog page must not allow ordering"
        }
        if (isStale) {
            require(products.all { product -> product.variants.none { it.hasFreshPrice } }) {
                "Stale catalog page cannot contain variants with fresh price flag"
            }
        }
        require(updatedAtEpochMs >= 0L) {
            "CatalogPageResult.updatedAtEpochMs must be non-negative: $updatedAtEpochMs"
        }
        if (totalCount != null) {
            require(totalCount >= 0) { "CatalogPageResult.totalCount must be non-negative: $totalCount" }
        }
    }
}

enum class CatalogDataErrorReason {
    MISSING_PRODUCTS,
    INVALID_RESPONSE_SHAPE,
    INVALID_PRICE,
    INVALID_CURRENCY,
    MIXED_CURRENCY,
    INVALID_QUANTITY,
    MISSING_CURSOR,
    CURSOR_LOOP,
    DUPLICATE_ID,
    ID_COLLISION
}

class CatalogDataException(val reason: CatalogDataErrorReason, message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

enum class CatalogNetworkErrorKind {
    TIMEOUT,
    NETWORK_UNAVAILABLE,
    UNAUTHORIZED,
    FORBIDDEN,
    RATE_LIMITED,
    SERVER_ERROR,
    HTTP_CLIENT_ERROR,
    INVALID_JSON,
    GRAPHQL_ERROR,
    EMPTY_DATA,
    MUTATION_ERROR
}

class CatalogNetworkException(
    val kind: CatalogNetworkErrorKind,
    message: String,
    val statusCode: Int? = null,
    val errorCode: String? = null,
    val retryAfterSeconds: Long? = null
) : RuntimeException(message)
