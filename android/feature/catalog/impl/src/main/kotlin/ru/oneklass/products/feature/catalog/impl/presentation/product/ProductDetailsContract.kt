package ru.oneklass.products.feature.catalog.impl.presentation.product

import androidx.compose.runtime.Immutable
import ru.oneklass.products.core.common.mvi.UiIntent
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariantSelection
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayAvailability
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayPrice
import ru.oneklass.products.feature.catalog.impl.presentation.shared.resolveCatalogPriceDisplay
import ru.oneklass.products.feature.catalog.impl.presentation.shared.resolveCatalogProductAvailability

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
        val pendingVariantIds: Set<String> = emptySet(),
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
    ORDERING_DISABLED,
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
    val priceDisplay: CatalogDisplayPrice,
    val availability: CatalogDisplayAvailability,
    val showUnconfirmedPriceNote: Boolean,
    val showStaleBanner: Boolean,
    val showOrderingDisabledBanner: Boolean,
    val dockControl: ProductDockControl,
    val normalizedInfo: NormalizedProductInfo
)

internal fun resolveProductDetails(state: ProductDetailsUiState.Content): ProductDetailsSnapshot {
    val product = state.product
    val effectiveAllowsOrdering = state.allowsOrdering && !state.isStale
    val selection = product.variantSelection
    val effectiveVariant = resolveSelectedVariant(selection, state.selectedVariantId)
    val confirmedQuantity = resolvedConfirmedQuantity(effectiveVariant, state.quantitiesByVariantId)
    val isPending = isVariantPending(state, effectiveVariant)
    val atStockLimit = isAtStockLimit(effectiveVariant, confirmedQuantity)

    val priceDisplay = resolveCatalogPriceDisplay(
        product = product,
        effectiveVariant = effectiveVariant,
        effectiveAllowsOrdering = effectiveAllowsOrdering
    )
    val availability = resolveCatalogProductAvailability(
        product = product,
        effectiveVariant = effectiveVariant,
        isStale = state.isStale,
        allowsOrdering = state.allowsOrdering,
        atStockLimit = atStockLimit,
        currentQuantity = confirmedQuantity
    )
    val dockControl = resolveDockControl(
        product = product,
        selection = selection,
        effectiveVariant = effectiveVariant,
        confirmedQuantity = confirmedQuantity,
        isStale = state.isStale,
        allowsOrdering = state.allowsOrdering,
        isQuantityPending = isPending
    )

    return ProductDetailsSnapshot(
        product = product,
        effectiveVariant = effectiveVariant,
        showVariantSelector = selection is CatalogVariantSelection.RequiresExplicitChoice,
        showSingleVariantLabel = selection is CatalogVariantSelection.Single &&
            effectiveVariant?.name?.isNotBlank() == true,
        confirmedQuantity = confirmedQuantity,
        priceDisplay = priceDisplay,
        availability = availability,
        showUnconfirmedPriceNote = shouldShowUnconfirmedPriceNote(state.isStale, effectiveVariant),
        showStaleBanner = state.isStale,
        showOrderingDisabledBanner = !state.isStale && !state.allowsOrdering,
        dockControl = dockControl,
        normalizedInfo = normalizeExtraInfo(state.extraInfo)
    )
}

private fun resolvedConfirmedQuantity(variant: CatalogVariant?, quantities: Map<String, Int>): Int =
    variant?.let { (quantities[it.variantId] ?: 0).coerceAtLeast(0) } ?: 0

private fun isVariantPending(state: ProductDetailsUiState.Content, variant: CatalogVariant?): Boolean =
    state.isQuantityPending || (variant != null && variant.variantId in state.pendingVariantIds)

private fun isAtStockLimit(variant: CatalogVariant?, quantity: Int): Boolean {
    val stock = variant?.stockState as? CatalogStockState.InStock ?: return false
    return quantity >= stock.quantity
}

private fun shouldShowUnconfirmedPriceNote(isStale: Boolean, variant: CatalogVariant?): Boolean =
    !isStale && variant != null && (!variant.hasFreshPrice || variant.price == null)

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

private fun resolveDockControl(
    product: CatalogProduct,
    selection: CatalogVariantSelection,
    effectiveVariant: CatalogVariant?,
    confirmedQuantity: Int,
    isStale: Boolean,
    allowsOrdering: Boolean,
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
        isStale = isStale,
        allowsOrdering = allowsOrdering,
        isQuantityPending = isQuantityPending
    )
}

private fun resolveSelectedVariantDockControl(
    product: CatalogProduct,
    variant: CatalogVariant,
    confirmedQuantity: Int,
    isStale: Boolean,
    allowsOrdering: Boolean,
    isQuantityPending: Boolean
): ProductDockControl {
    val effectiveAllowsOrdering = allowsOrdering && !isStale
    val maxStockQuantity = (variant.stockState as? CatalogStockState.InStock)?.quantity
    val isLimitReached = maxStockQuantity != null && confirmedQuantity >= maxStockQuantity
    val canOrderVariant = effectiveAllowsOrdering && product.resolveVariantForCart(variant.variantId) != null
    val rawCanIncrease = canOrderVariant && !isLimitReached

    // Если строка уже в корзине, даём её уменьшить даже при нулевом остатке или запрете заказа, кроме pending.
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
            isStale = isStale,
            allowsOrdering = allowsOrdering,
            canIncrease = !isQuantityPending && rawCanIncrease,
            isQuantityPending = isQuantityPending,
            isLimitReached = isLimitReached
        )
    }
}

private fun resolveZeroQuantityDockControl(
    productAvailability: CatalogAvailability,
    variant: CatalogVariant,
    isStale: Boolean,
    allowsOrdering: Boolean,
    canIncrease: Boolean,
    isQuantityPending: Boolean,
    isLimitReached: Boolean
): ProductDockControl = when {
    isStale || !variant.hasFreshPrice || variant.price == null ->
        ProductDockControl.DisabledAction(DockDisabledReason.PRICE_PENDING)
    productAvailability == CatalogAvailability.UNAVAILABLE ->
        ProductDockControl.DisabledAction(DockDisabledReason.UNAVAILABLE)
    !allowsOrdering ->
        ProductDockControl.DisabledAction(DockDisabledReason.ORDERING_DISABLED)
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

private fun normalizeExtraInfo(extraInfo: ProductExtraInfo): NormalizedProductInfo = NormalizedProductInfo(
    unitLabel = extraInfo.unitLabel.trimToNull(),
    sku = extraInfo.sku.trimToNull(),
    categoryLabel = extraInfo.categoryLabel.trimToNull(),
    description = extraInfo.description.trimToNull(),
    ingredients = extraInfo.ingredients.trimToNull(),
    storageConditions = extraInfo.storageConditions.trimToNull(),
    shelfLife = extraInfo.shelfLife.trimToNull(),
    isFinalPrice = extraInfo.isFinalPrice,
    isAdultOnly = extraInfo.isAdultOnly,
    nutrition = extraInfo.nutrition?.let(::normalizeNutrition)
)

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
