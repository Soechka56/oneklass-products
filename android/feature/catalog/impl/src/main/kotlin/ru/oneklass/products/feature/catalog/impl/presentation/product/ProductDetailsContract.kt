package ru.oneklass.products.feature.catalog.impl.presentation.product

import androidx.compose.runtime.Immutable
import ru.oneklass.products.core.common.UiIntent
import ru.oneklass.products.core.common.UiState
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.impl.domain.CatalogAvailability
import ru.oneklass.products.feature.catalog.impl.domain.CatalogProduct
import ru.oneklass.products.feature.catalog.impl.domain.CatalogStockState
import ru.oneklass.products.feature.catalog.impl.domain.CatalogVariant
import ru.oneklass.products.feature.catalog.impl.domain.CatalogVariantSelection

@Immutable
data class ProductNutritionInfo(
    val basisLabel: String? = null,
    val caloriesKcal: String? = null,
    val proteinGrams: String? = null,
    val fatGrams: String? = null,
    val carbsGrams: String? = null
)

@Immutable
data class ProductExtraInfo(
    val unitLabel: String? = null,
    val sku: String? = null,
    val categoryLabel: String? = null,
    val description: String? = null,
    val ingredients: String? = null,
    val storageConditions: String? = null,
    val shelfLife: String? = null,
    val isFinalPrice: Boolean = false,
    val isAdultOnly: Boolean = false,
    val nutrition: ProductNutritionInfo? = null
)

sealed interface ProductDetailsUiState : UiState {
    data object Loading : ProductDetailsUiState

    data class Unavailable(val message: String? = null, val canRetry: Boolean = false) : ProductDetailsUiState

    data class Error(val message: String? = null, val canRetry: Boolean = true) : ProductDetailsUiState

    data class Content(
        val product: CatalogProduct,
        val selectedVariantId: String? = null,
        val quantitiesByVariantId: Map<String, Int> = emptyMap(),
        val isQuantityPending: Boolean = false,
        val allowsOrdering: Boolean = true,
        val isStale: Boolean = false,
        val extraInfo: ProductExtraInfo = ProductExtraInfo(),
        val quantityError: String? = null
    ) : ProductDetailsUiState
}

sealed interface ProductDetailsIntent : UiIntent {
    data object BackClicked : ProductDetailsIntent

    data object RetryClicked : ProductDetailsIntent

    data class VariantSelected(val variantId: String) : ProductDetailsIntent

    data class QuantityChanged(val productId: String, val variantId: String, val quantity: Int) : ProductDetailsIntent
}

internal enum class ProductAvailabilityKind {
    IN_STOCK,
    OUT_OF_STOCK,
    UNKNOWN,
    PRODUCT_UNAVAILABLE,
    NO_VARIANTS,
    STALE
}

internal sealed interface ProductPriceDisplay {
    data class Exact(val money: Money, val isFresh: Boolean) : ProductPriceDisplay

    data class Range(val min: Money, val max: Money) : ProductPriceDisplay

    data object Unconfirmed : ProductPriceDisplay
}

internal sealed interface ProductDockControl {
    data class QuantityControl(
        val variantId: String,
        val confirmedQuantity: Int,
        val canIncrease: Boolean,
        val canDecrease: Boolean,
        val isLocked: Boolean,
        val isLimitReached: Boolean
    ) : ProductDockControl

    data class DisabledAction(val reason: DockDisabledReason) : ProductDockControl
}

internal enum class DockDisabledReason {
    SELECT_VARIANT,
    PRICE_PENDING,
    UNAVAILABLE,
    AVAILABILITY_UNKNOWN
}

internal data class NormalizedNutritionItem(val kind: NutritionKind, val value: String)

internal enum class NutritionKind {
    CALORIES,
    PROTEIN,
    FAT,
    CARBS
}

internal data class NormalizedNutritionSection(val basisLabel: String?, val items: List<NormalizedNutritionItem>)

internal data class NormalizedProductInfo(
    val unitLabel: String?,
    val sku: String?,
    val categoryLabel: String?,
    val description: String?,
    val ingredients: String?,
    val storageConditions: String?,
    val shelfLife: String?,
    val isFinalPrice: Boolean,
    val isAdultOnly: Boolean,
    val nutrition: NormalizedNutritionSection?
) {
    val hasStorageSection: Boolean
        get() = storageConditions != null || shelfLife != null

    val hasAnyRightPaneSection: Boolean
        get() = nutrition != null || hasStorageSection || ingredients != null || description != null
}

internal data class ProductDetailsSnapshot(
    val product: CatalogProduct,
    val effectiveVariant: CatalogVariant?,
    val showVariantSelector: Boolean,
    val showSingleVariantLabel: Boolean,
    val confirmedQuantity: Int,
    val priceDisplay: ProductPriceDisplay,
    val availabilityKind: ProductAvailabilityKind,
    val showUnconfirmedPriceNote: Boolean,
    val showStaleBanner: Boolean,
    val dockControl: ProductDockControl,
    val normalizedInfo: NormalizedProductInfo
)

internal fun resolveProductDetails(state: ProductDetailsUiState.Content): ProductDetailsSnapshot {
    val product = state.product
    val effectiveAllowsOrdering = state.allowsOrdering && !state.isStale
    val selection = product.variantSelection
    val effectiveVariant = resolveSelectedVariant(selection, state.selectedVariantId)
    val confirmedQuantity = effectiveVariant?.let { variant ->
        (state.quantitiesByVariantId[variant.variantId] ?: 0).coerceAtLeast(0)
    } ?: 0

    val priceDisplay = resolvePriceDisplay(
        product = product,
        effectiveVariant = effectiveVariant,
        effectiveAllowsOrdering = effectiveAllowsOrdering
    )
    val availabilityKind = resolveAvailabilityKind(
        product = product,
        selection = selection,
        effectiveVariant = effectiveVariant,
        isStale = state.isStale
    )
    val showUnconfirmedPriceNote = !state.isStale &&
        effectiveVariant != null &&
        (!effectiveVariant.hasFreshPrice || effectiveVariant.price == null)

    val dockControl = resolveDockControl(
        product = product,
        selection = selection,
        effectiveVariant = effectiveVariant,
        confirmedQuantity = confirmedQuantity,
        effectiveAllowsOrdering = effectiveAllowsOrdering,
        isQuantityPending = state.isQuantityPending
    )

    val showSingleVariantLabel = selection is CatalogVariantSelection.Single &&
        effectiveVariant != null &&
        effectiveVariant.name.isNotBlank()

    return ProductDetailsSnapshot(
        product = product,
        effectiveVariant = effectiveVariant,
        showVariantSelector = selection is CatalogVariantSelection.RequiresExplicitChoice,
        showSingleVariantLabel = showSingleVariantLabel,
        confirmedQuantity = confirmedQuantity,
        priceDisplay = priceDisplay,
        availabilityKind = availabilityKind,
        showUnconfirmedPriceNote = showUnconfirmedPriceNote,
        showStaleBanner = state.isStale || !state.allowsOrdering,
        dockControl = dockControl,
        normalizedInfo = normalizeExtraInfo(state.extraInfo)
    )
}

internal fun resolveVariantAvailabilityKind(
    productAvailability: CatalogAvailability,
    variant: CatalogVariant,
    isStale: Boolean
): ProductAvailabilityKind = when {
    isStale -> ProductAvailabilityKind.STALE
    productAvailability == CatalogAvailability.UNAVAILABLE -> ProductAvailabilityKind.PRODUCT_UNAVAILABLE
    productAvailability == CatalogAvailability.UNKNOWN -> ProductAvailabilityKind.UNKNOWN
    variant.stockState is CatalogStockState.InStock -> ProductAvailabilityKind.IN_STOCK
    variant.stockState is CatalogStockState.OutOfStock -> ProductAvailabilityKind.OUT_OF_STOCK
    else -> ProductAvailabilityKind.UNKNOWN
}

private fun resolveSelectedVariant(selection: CatalogVariantSelection, selectedVariantId: String?): CatalogVariant? =
    when (selection) {
        CatalogVariantSelection.Unavailable -> null
        is CatalogVariantSelection.Single -> {
            if (selectedVariantId == null || selectedVariantId == selection.variant.variantId) {
                selection.variant
            } else {
                null
            }
        }
        // Для нескольких вариантов никогда не подставляем первый вариант вместо отсутствующего выбора.
        is CatalogVariantSelection.RequiresExplicitChoice -> {
            selectedVariantId?.let { id -> selection.variants.firstOrNull { it.variantId == id } }
        }
    }

private fun resolvePriceDisplay(
    product: CatalogProduct,
    effectiveVariant: CatalogVariant?,
    effectiveAllowsOrdering: Boolean
): ProductPriceDisplay {
    if (effectiveVariant != null) {
        val price = effectiveVariant.price
        return if (price != null) {
            ProductPriceDisplay.Exact(
                money = price,
                isFresh = effectiveVariant.hasFreshPrice && effectiveAllowsOrdering
            )
        } else {
            ProductPriceDisplay.Unconfirmed
        }
    }
    return when (val selection = product.variantSelection) {
        CatalogVariantSelection.Unavailable -> ProductPriceDisplay.Unconfirmed
        is CatalogVariantSelection.Single -> ProductPriceDisplay.Unconfirmed
        is CatalogVariantSelection.RequiresExplicitChoice -> {
            val prices = selection.variants.mapNotNull { it.price }
            if (prices.isEmpty()) {
                ProductPriceDisplay.Unconfirmed
            } else {
                val min = prices.min()
                val max = prices.max()
                if (min == max) {
                    val allFresh = effectiveAllowsOrdering &&
                        selection.variants.all { it.price == min && it.hasFreshPrice }
                    ProductPriceDisplay.Exact(money = min, isFresh = allFresh)
                } else {
                    ProductPriceDisplay.Range(min = min, max = max)
                }
            }
        }
    }
}

private fun resolveAvailabilityKind(
    product: CatalogProduct,
    selection: CatalogVariantSelection,
    effectiveVariant: CatalogVariant?,
    isStale: Boolean
): ProductAvailabilityKind = when {
    isStale -> ProductAvailabilityKind.STALE
    selection is CatalogVariantSelection.Unavailable -> ProductAvailabilityKind.NO_VARIANTS
    product.availability == CatalogAvailability.UNAVAILABLE -> ProductAvailabilityKind.PRODUCT_UNAVAILABLE
    product.availability == CatalogAvailability.UNKNOWN -> ProductAvailabilityKind.UNKNOWN
    effectiveVariant != null -> resolveVariantAvailabilityKind(product.availability, effectiveVariant, isStale = false)
    selection is CatalogVariantSelection.RequiresExplicitChoice -> {
        val hasInStock = selection.variants.any { it.stockState is CatalogStockState.InStock }
        val allOutOfStock = selection.variants.all { it.stockState is CatalogStockState.OutOfStock }
        when {
            hasInStock -> ProductAvailabilityKind.IN_STOCK
            allOutOfStock -> ProductAvailabilityKind.OUT_OF_STOCK
            else -> ProductAvailabilityKind.UNKNOWN
        }
    }
    else -> ProductAvailabilityKind.UNKNOWN
}

private fun resolveDockControl(
    product: CatalogProduct,
    selection: CatalogVariantSelection,
    effectiveVariant: CatalogVariant?,
    confirmedQuantity: Int,
    effectiveAllowsOrdering: Boolean,
    isQuantityPending: Boolean
): ProductDockControl = when {
    selection is CatalogVariantSelection.Unavailable ->
        ProductDockControl.DisabledAction(DockDisabledReason.UNAVAILABLE)
    effectiveVariant == null -> ProductDockControl.DisabledAction(
        if (selection is CatalogVariantSelection.RequiresExplicitChoice) {
            DockDisabledReason.SELECT_VARIANT
        } else {
            DockDisabledReason.UNAVAILABLE
        }
    )
    else -> resolveSelectedVariantDockControl(
        product = product,
        variant = effectiveVariant,
        confirmedQuantity = confirmedQuantity,
        effectiveAllowsOrdering = effectiveAllowsOrdering,
        isQuantityPending = isQuantityPending
    )
}

private fun resolveSelectedVariantDockControl(
    product: CatalogProduct,
    variant: CatalogVariant,
    confirmedQuantity: Int,
    effectiveAllowsOrdering: Boolean,
    isQuantityPending: Boolean
): ProductDockControl {
    val maxStockQuantity = (variant.stockState as? CatalogStockState.InStock)?.quantity
    val isLimitReached = maxStockQuantity != null && confirmedQuantity >= maxStockQuantity
    val canOrderVariant = effectiveAllowsOrdering && product.resolveVariantForCart(variant.variantId) != null
    val rawCanIncrease = canOrderVariant && !isLimitReached

    // Если строка уже в корзине, даём её уменьшить даже при нулевом остатке, кроме времени активной записи.
    return if (confirmedQuantity > 0) {
        ProductDockControl.QuantityControl(
            variantId = variant.variantId,
            confirmedQuantity = confirmedQuantity,
            canIncrease = !isQuantityPending && rawCanIncrease,
            canDecrease = !isQuantityPending,
            isLocked = isQuantityPending,
            isLimitReached = isLimitReached
        )
    } else {
        resolveZeroQuantityDockControl(
            productAvailability = product.availability,
            variant = variant,
            effectiveAllowsOrdering = effectiveAllowsOrdering,
            canIncrease = !isQuantityPending && rawCanIncrease,
            isQuantityPending = isQuantityPending,
            isLimitReached = isLimitReached
        )
    }
}

private fun resolveZeroQuantityDockControl(
    productAvailability: CatalogAvailability,
    variant: CatalogVariant,
    effectiveAllowsOrdering: Boolean,
    canIncrease: Boolean,
    isQuantityPending: Boolean,
    isLimitReached: Boolean
): ProductDockControl = when {
    !effectiveAllowsOrdering || !variant.hasFreshPrice || variant.price == null ->
        ProductDockControl.DisabledAction(DockDisabledReason.PRICE_PENDING)
    productAvailability == CatalogAvailability.UNAVAILABLE ->
        ProductDockControl.DisabledAction(DockDisabledReason.UNAVAILABLE)
    productAvailability == CatalogAvailability.UNKNOWN ->
        ProductDockControl.DisabledAction(DockDisabledReason.AVAILABILITY_UNKNOWN)
    variant.stockState is CatalogStockState.OutOfStock -> ProductDockControl.QuantityControl(
        variantId = variant.variantId,
        confirmedQuantity = 0,
        canIncrease = false,
        canDecrease = false,
        isLocked = isQuantityPending,
        isLimitReached = false
    )
    else -> ProductDockControl.QuantityControl(
        variantId = variant.variantId,
        confirmedQuantity = 0,
        canIncrease = canIncrease,
        canDecrease = false,
        isLocked = isQuantityPending,
        isLimitReached = isLimitReached
    )
}

private fun normalizeExtraInfo(extraInfo: ProductExtraInfo): NormalizedProductInfo {
    val nutrition = extraInfo.nutrition?.let(::normalizeNutrition)
    return NormalizedProductInfo(
        unitLabel = extraInfo.unitLabel.trimToNull(),
        sku = extraInfo.sku.trimToNull(),
        categoryLabel = extraInfo.categoryLabel.trimToNull(),
        description = extraInfo.description.trimToNull(),
        ingredients = extraInfo.ingredients.trimToNull(),
        storageConditions = extraInfo.storageConditions.trimToNull(),
        shelfLife = extraInfo.shelfLife.trimToNull(),
        isFinalPrice = extraInfo.isFinalPrice,
        isAdultOnly = extraInfo.isAdultOnly,
        nutrition = nutrition
    )
}

private fun normalizeNutrition(info: ProductNutritionInfo): NormalizedNutritionSection? {
    val items = buildList {
        info.caloriesKcal.trimToNull()?.let { add(NormalizedNutritionItem(NutritionKind.CALORIES, it)) }
        info.proteinGrams.trimToNull()?.let { add(NormalizedNutritionItem(NutritionKind.PROTEIN, it)) }
        info.fatGrams.trimToNull()?.let { add(NormalizedNutritionItem(NutritionKind.FAT, it)) }
        info.carbsGrams.trimToNull()?.let { add(NormalizedNutritionItem(NutritionKind.CARBS, it)) }
    }
    return if (items.isEmpty()) {
        null
    } else {
        NormalizedNutritionSection(basisLabel = info.basisLabel.trimToNull(), items = items)
    }
}

private fun String?.trimToNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
