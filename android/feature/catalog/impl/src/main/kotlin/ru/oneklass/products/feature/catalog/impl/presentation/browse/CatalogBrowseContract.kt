package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import ru.oneklass.products.core.designsystem.WindowLayout
import ru.oneklass.products.core.designsystem.windowLayoutFor
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.catalog.impl.domain.CatalogAvailability
import ru.oneklass.products.feature.catalog.impl.domain.CatalogProduct
import ru.oneklass.products.feature.catalog.impl.domain.CatalogStockState
import ru.oneklass.products.feature.catalog.impl.domain.CatalogVariant
import ru.oneklass.products.feature.catalog.impl.domain.CatalogVariantSelection

private const val COMPACT_COLUMNS = 2
private const val WIDE_MIN_COLUMNS = 3
private const val WIDE_MIN_CARD_DP = 180f
private const val GRID_GAP_WIDE_DP = 11f
private const val SCREEN_PADDING_H_DP = 12f
private const val LOAD_MORE_THRESHOLD = 4
private const val MIN_ASPECT_RATIO = 0.45f
private const val MAX_ASPECT_RATIO = 2.4f
internal const val DEFAULT_MEDIA_ASPECT_RATIO = 4f / 3f

@Immutable
data class CatalogCategory(val id: String, val name: String) {
    init {
        require(id.isNotBlank()) { "CatalogCategory.id must not be blank" }
        require(name.isNotBlank()) { "CatalogCategory.name must not be blank" }
    }
}

@Immutable
data class CatalogTileUiModel(
    val product: CatalogProduct,
    val unit: String? = null,
    val isFinalPrice: Boolean = false,
    val isAdultOnly: Boolean = false,
    val imageAspectRatio: Float? = null
)

enum class CatalogBrowseErrorKind {
    NETWORK,
    GENERIC
}

enum class CatalogTileStatus {
    IN_STOCK,
    OUT_OF_STOCK,
    UNKNOWN_STOCK,
    PRICE_UNAVAILABLE,
    STALE_PRICE,
    LIMIT_REACHED,
    NO_VARIANTS
}

sealed interface CatalogTileActionState {
    data class SingleVariantQuantity(
        val variantId: String,
        val quantity: Int,
        val canIncrease: Boolean,
        val canDecrease: Boolean,
        val isPending: Boolean,
        val status: CatalogTileStatus
    ) : CatalogTileActionState

    data class MultiVariantChoice(val canChoose: Boolean, val isStale: Boolean, val status: CatalogTileStatus) :
        CatalogTileActionState

    data class Unavailable(val status: CatalogTileStatus) : CatalogTileActionState
}

@Immutable
data class CatalogBrowseUiState(
    val items: List<CatalogTileUiModel> = emptyList(),
    val storeName: String? = null,
    val fulfillmentType: FulfillmentType = FulfillmentType.PICKUP,
    val deliveryAddress: String? = null,
    val canChangeFulfillment: Boolean = false,
    val canSelectStore: Boolean = false,
    val query: String = "",
    val categories: List<CatalogCategory> = emptyList(),
    val selectedCategoryId: String? = null,
    val cartQuantitiesByVariantId: Map<String, Int> = emptyMap(),
    val pendingVariantIds: Set<String> = emptySet(),
    val isLoadingInitial: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingNextPage: Boolean = false,
    val hasNextPage: Boolean = false,
    val isStale: Boolean = false,
    val staleUpdatedLabel: String? = null,
    val allowsOrdering: Boolean = !isStale,
    val initialError: CatalogBrowseErrorKind? = null,
    val refreshError: CatalogBrowseErrorKind? = null,
    val nextPageError: CatalogBrowseErrorKind? = null
) {
    val effectiveAllowsOrdering: Boolean
        get() = allowsOrdering && !isStale

    val hasActiveFilters: Boolean
        get() = query.isNotBlank() || selectedCategoryId != null
}

sealed interface CatalogBrowseIntent {
    data class SelectFulfillment(val fulfillmentType: FulfillmentType) : CatalogBrowseIntent

    data object OpenLocationPicker : CatalogBrowseIntent

    data class ChangeQuery(val query: String) : CatalogBrowseIntent

    data object ClearQuery : CatalogBrowseIntent

    data class SelectCategory(val categoryId: String?) : CatalogBrowseIntent

    data object ResetFilters : CatalogBrowseIntent

    data class OpenProduct(val productId: String) : CatalogBrowseIntent

    data class SelectProductVariants(val productId: String) : CatalogBrowseIntent

    data class ChangeVariantQuantity(val productId: String, val variantId: String, val quantity: Int) :
        CatalogBrowseIntent

    data object Retry : CatalogBrowseIntent

    data object Refresh : CatalogBrowseIntent

    data object LoadNextPage : CatalogBrowseIntent

    data object RetryNextPage : CatalogBrowseIntent
}

internal fun resolveTileActionState(
    product: CatalogProduct,
    allowsOrdering: Boolean,
    isStale: Boolean,
    cartQuantitiesByVariantId: Map<String, Int>,
    pendingVariantIds: Set<String>
): CatalogTileActionState {
    val orderingEnabled = allowsOrdering && !isStale
    return when (val selection = product.variantSelection) {
        CatalogVariantSelection.Unavailable -> {
            CatalogTileActionState.Unavailable(
                status = if (isStale) CatalogTileStatus.STALE_PRICE else CatalogTileStatus.NO_VARIANTS
            )
        }
        is CatalogVariantSelection.RequiresExplicitChoice -> {
            val hasOrderableVariant = product.availability == CatalogAvailability.AVAILABLE &&
                selection.variants.any { it.canOrder }
            val status = resolveMultiVariantStatus(product.availability, selection.variants, isStale)
            CatalogTileActionState.MultiVariantChoice(
                canChoose = orderingEnabled && hasOrderableVariant,
                isStale = isStale,
                status = status
            )
        }
        is CatalogVariantSelection.Single -> resolveSingleVariantAction(
            product = product,
            variant = selection.variant,
            orderingEnabled = orderingEnabled,
            isStale = isStale,
            cartQuantitiesByVariantId = cartQuantitiesByVariantId,
            pendingVariantIds = pendingVariantIds
        )
    }
}

private fun resolveSingleVariantAction(
    product: CatalogProduct,
    variant: CatalogVariant,
    orderingEnabled: Boolean,
    isStale: Boolean,
    cartQuantitiesByVariantId: Map<String, Int>,
    pendingVariantIds: Set<String>
): CatalogTileActionState.SingleVariantQuantity {
    val currentQty = (cartQuantitiesByVariantId[variant.variantId] ?: 0).coerceAtLeast(0)
    val isPending = variant.variantId in pendingVariantIds
    val atStockLimit = variant.stockState is CatalogStockState.InStock &&
        currentQty >= variant.stockState.quantity
    val status = resolveSingleStatus(product.availability, variant, isStale, atStockLimit, currentQty)
    val canAddBase = orderingEnabled &&
        product.availability == CatalogAvailability.AVAILABLE &&
        variant.canOrder &&
        !atStockLimit
    return CatalogTileActionState.SingleVariantQuantity(
        variantId = variant.variantId,
        quantity = currentQty,
        canIncrease = !isPending && canAddBase,
        // Даже для отсутствующего или устаревшего товара разрешаем уменьшать уже добавленную позицию.
        canDecrease = !isPending && currentQty > 0,
        isPending = isPending,
        status = status
    )
}

private fun resolveSingleStatus(
    availability: CatalogAvailability,
    variant: CatalogVariant,
    isStale: Boolean,
    atStockLimit: Boolean,
    currentQty: Int
): CatalogTileStatus = when {
    isStale -> CatalogTileStatus.STALE_PRICE
    availability == CatalogAvailability.UNAVAILABLE || variant.stockState == CatalogStockState.OutOfStock ->
        CatalogTileStatus.OUT_OF_STOCK
    variant.price == null || !variant.hasFreshPrice -> CatalogTileStatus.PRICE_UNAVAILABLE
    atStockLimit && currentQty > 0 -> CatalogTileStatus.LIMIT_REACHED
    availability == CatalogAvailability.UNKNOWN || variant.stockState == CatalogStockState.Unknown ->
        CatalogTileStatus.UNKNOWN_STOCK
    else -> CatalogTileStatus.IN_STOCK
}

private fun resolveMultiVariantStatus(
    availability: CatalogAvailability,
    variants: List<CatalogVariant>,
    isStale: Boolean
): CatalogTileStatus = when {
    isStale -> CatalogTileStatus.STALE_PRICE
    availability == CatalogAvailability.UNAVAILABLE -> CatalogTileStatus.OUT_OF_STOCK
    variants.all { it.stockState == CatalogStockState.OutOfStock } -> CatalogTileStatus.OUT_OF_STOCK
    variants.all { it.price == null || !it.hasFreshPrice } -> CatalogTileStatus.PRICE_UNAVAILABLE
    variants.any { it.canOrder } && availability == CatalogAvailability.AVAILABLE -> CatalogTileStatus.IN_STOCK
    availability == CatalogAvailability.UNKNOWN || variants.any { it.stockState == CatalogStockState.Unknown } ->
        CatalogTileStatus.UNKNOWN_STOCK
    else -> CatalogTileStatus.OUT_OF_STOCK
}

internal fun shouldShowCategoryChips(categories: List<CatalogCategory>): Boolean = categories.isNotEmpty()

internal fun catalogColumnsFor(width: Dp): Int = when (windowLayoutFor(width)) {
    WindowLayout.Compact -> COMPACT_COLUMNS
    WindowLayout.Wide -> {
        val availableWidth = (width.value - SCREEN_PADDING_H_DP * 2f).coerceAtLeast(0f)
        val computed = ((availableWidth + GRID_GAP_WIDE_DP) / (WIDE_MIN_CARD_DP + GRID_GAP_WIDE_DP)).toInt()
        computed.coerceAtLeast(WIDE_MIN_COLUMNS)
    }
}

internal fun shouldRequestNextPage(
    hasNextPage: Boolean,
    isLoadingInitial: Boolean,
    isLoadingNextPage: Boolean,
    nextPageError: CatalogBrowseErrorKind?,
    itemCount: Int,
    lastVisibleIndex: Int
): Boolean = hasNextPage &&
    !isLoadingInitial &&
    !isLoadingNextPage &&
    nextPageError == null &&
    itemCount > 0 &&
    lastVisibleIndex >= itemCount - LOAD_MORE_THRESHOLD

internal fun resolveClampedAspectRatio(widthPx: Float, heightPx: Float): Float? {
    if (!widthPx.isPositiveFinite() || !heightPx.isPositiveFinite()) return null
    return (widthPx / heightPx).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
}

private fun Float.isPositiveFinite(): Boolean = isFinite() && this > 0f

internal fun shouldDispatchQuantityChange(action: CatalogTileActionState.SingleVariantQuantity, nextQty: Int): Boolean {
    if (action.isPending || nextQty == action.quantity || nextQty < 0) return false
    return if (nextQty > action.quantity) action.canIncrease else action.canDecrease
}
