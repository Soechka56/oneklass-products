package ru.oneklass.products.feature.catalog.impl.presentation.shared

import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariantSelection

enum class CatalogDisplayAvailability {
    IN_STOCK,
    OUT_OF_STOCK,
    UNKNOWN_STOCK,
    PRODUCT_UNAVAILABLE,
    NO_VARIANTS,
    PRICE_UNAVAILABLE,
    STALE,
    ORDERING_DISABLED,
    LIMIT_REACHED
}

sealed interface CatalogDisplayPrice {
    data class Exact(val money: Money, val isFresh: Boolean) : CatalogDisplayPrice

    data class Range(val min: Money, val max: Money, val isFresh: Boolean) : CatalogDisplayPrice

    data object Unconfirmed : CatalogDisplayPrice
}

internal fun resolveCatalogPriceDisplay(
    product: CatalogProduct,
    effectiveVariant: CatalogVariant?,
    effectiveAllowsOrdering: Boolean
): CatalogDisplayPrice {
    if (effectiveVariant != null) {
        val price = effectiveVariant.price
        return if (price != null) {
            CatalogDisplayPrice.Exact(
                money = price,
                isFresh = effectiveVariant.hasFreshPrice && effectiveAllowsOrdering
            )
        } else {
            CatalogDisplayPrice.Unconfirmed
        }
    }
    return when (val selection = product.variantSelection) {
        CatalogVariantSelection.Unavailable -> CatalogDisplayPrice.Unconfirmed
        is CatalogVariantSelection.Single -> resolveCatalogPriceDisplay(
            product = product,
            effectiveVariant = selection.variant,
            effectiveAllowsOrdering = effectiveAllowsOrdering
        )
        is CatalogVariantSelection.RequiresExplicitChoice -> resolveMultiVariantPrice(
            variants = selection.variants,
            effectiveAllowsOrdering = effectiveAllowsOrdering
        )
    }
}

private fun resolveMultiVariantPrice(
    variants: List<CatalogVariant>,
    effectiveAllowsOrdering: Boolean
): CatalogDisplayPrice {
    val pricedVariants = variants.filter { it.price != null }
    if (pricedVariants.isEmpty()) return CatalogDisplayPrice.Unconfirmed
    val prices = pricedVariants.mapNotNull { it.price }
    val min = prices.min()
    val max = prices.max()
    val allConfirmed = effectiveAllowsOrdering && variants.all { it.price != null && it.hasFreshPrice }
    return if (min == max) {
        CatalogDisplayPrice.Exact(money = min, isFresh = allConfirmed)
    } else {
        CatalogDisplayPrice.Range(min = min, max = max, isFresh = allConfirmed)
    }
}

internal fun resolveCatalogVariantAvailability(
    productAvailability: CatalogAvailability,
    variant: CatalogVariant,
    isStale: Boolean,
    allowsOrdering: Boolean,
    atStockLimit: Boolean = false,
    currentQuantity: Int = 0
): CatalogDisplayAvailability = when {
    isStale -> CatalogDisplayAvailability.STALE
    productAvailability == CatalogAvailability.UNAVAILABLE -> CatalogDisplayAvailability.PRODUCT_UNAVAILABLE
    variant.stockState is CatalogStockState.OutOfStock -> CatalogDisplayAvailability.OUT_OF_STOCK
    !allowsOrdering -> CatalogDisplayAvailability.ORDERING_DISABLED
    variant.price == null || !variant.hasFreshPrice -> CatalogDisplayAvailability.PRICE_UNAVAILABLE
    atStockLimit && currentQuantity > 0 -> CatalogDisplayAvailability.LIMIT_REACHED
    productAvailability == CatalogAvailability.UNKNOWN || variant.stockState is CatalogStockState.Unknown ->
        CatalogDisplayAvailability.UNKNOWN_STOCK
    else -> CatalogDisplayAvailability.IN_STOCK
}

internal fun resolveCatalogProductAvailability(
    product: CatalogProduct,
    effectiveVariant: CatalogVariant?,
    isStale: Boolean,
    allowsOrdering: Boolean,
    atStockLimit: Boolean = false,
    currentQuantity: Int = 0
): CatalogDisplayAvailability = when {
    isStale -> CatalogDisplayAvailability.STALE
    product.variantSelection is CatalogVariantSelection.Unavailable -> CatalogDisplayAvailability.NO_VARIANTS
    product.availability == CatalogAvailability.UNAVAILABLE -> CatalogDisplayAvailability.PRODUCT_UNAVAILABLE
    effectiveVariant != null -> resolveCatalogVariantAvailability(
        productAvailability = product.availability,
        variant = effectiveVariant,
        isStale = false,
        allowsOrdering = allowsOrdering,
        atStockLimit = atStockLimit,
        currentQuantity = currentQuantity
    )
    else -> resolveMultiVariantAvailability(
        productAvailability = product.availability,
        variants = product.variants,
        allowsOrdering = allowsOrdering
    )
}

private fun resolveMultiVariantAvailability(
    productAvailability: CatalogAvailability,
    variants: List<CatalogVariant>,
    allowsOrdering: Boolean
): CatalogDisplayAvailability = when {
    variants.all { it.stockState is CatalogStockState.OutOfStock } -> CatalogDisplayAvailability.OUT_OF_STOCK
    !allowsOrdering -> CatalogDisplayAvailability.ORDERING_DISABLED
    variants.all { it.price == null || !it.hasFreshPrice } -> CatalogDisplayAvailability.PRICE_UNAVAILABLE
    productAvailability == CatalogAvailability.UNKNOWN -> CatalogDisplayAvailability.UNKNOWN_STOCK
    // Подтверждённость остатка отделена от права заказа: для статуса IN_STOCK нужен хотя бы один явный InStock.
    variants.any { it.stockState is CatalogStockState.InStock } -> CatalogDisplayAvailability.IN_STOCK
    else -> CatalogDisplayAvailability.UNKNOWN_STOCK
}
