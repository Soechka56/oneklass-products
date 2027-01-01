package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.oneklass.products.core.common.mvi.UiIntent
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.designsystem.layout.windowLayoutFor
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariantSelection
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayAvailability
import ru.oneklass.products.feature.catalog.impl.presentation.shared.resolveCatalogProductAvailability

private const val COMPACT_COLUMNS = 2
private const val WIDE_MIN_COLUMNS = 3
private const val WIDE_MIN_CARD_DP = 180f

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
    val isAdultOnly: Boolean = false
)

enum class CatalogBrowseErrorKind {
    NETWORK,
    GENERIC
}

sealed interface CatalogTileActionState {
    val availability: CatalogDisplayAvailability

    data class SingleVariantQuantity(
        val variantId: String,
        val quantity: Int,
        val canIncrease: Boolean,
        val canDecrease: Boolean,
        val isPending: Boolean,
        override val availability: CatalogDisplayAvailability
    ) : CatalogTileActionState

    data class MultiVariantChoice(
        val canChoose: Boolean,
        val isStale: Boolean,
        override val availability: CatalogDisplayAvailability
    ) : CatalogTileActionState

    data class Unavailable(override val availability: CatalogDisplayAvailability) : CatalogTileActionState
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
    val allowsOrdering: Boolean = true,
    val initialError: CatalogBrowseErrorKind? = null,
    val refreshError: CatalogBrowseErrorKind? = null,
    val nextPageError: CatalogBrowseErrorKind? = null
) : UiState {
    val effectiveAllowsOrdering: Boolean
        get() = allowsOrdering && !isStale

    val hasActiveFilters: Boolean
        get() = query.isNotBlank() || selectedCategoryId != null

    /** Явно обновляет флаги свежести и разрешения заказа, избегая залипания после stale → fresh. */
    fun withFreshness(isStale: Boolean, allowsOrdering: Boolean = !isStale): CatalogBrowseUiState = copy(
        isStale = isStale,
        allowsOrdering = if (isStale) false else allowsOrdering
    )
}

sealed interface CatalogBrowseIntent : UiIntent {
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
        CatalogVariantSelection.Unavailable -> CatalogTileActionState.Unavailable(
            availability = resolveCatalogProductAvailability(
                product = product,
                effectiveVariant = null,
                isStale = isStale,
                allowsOrdering = allowsOrdering
            )
        )
        is CatalogVariantSelection.RequiresExplicitChoice -> {
            val hasOrderableVariant = product.availability == CatalogAvailability.AVAILABLE &&
                selection.variants.any { it.canOrder }
            val availability = resolveCatalogProductAvailability(
                product = product,
                effectiveVariant = null,
                isStale = isStale,
                allowsOrdering = allowsOrdering
            )
            CatalogTileActionState.MultiVariantChoice(
                canChoose = orderingEnabled && hasOrderableVariant,
                isStale = isStale,
                availability = availability
            )
        }
        is CatalogVariantSelection.Single -> resolveSingleVariantAction(
            product = product,
            variant = selection.variant,
            allowsOrdering = allowsOrdering,
            isStale = isStale,
            cartQuantitiesByVariantId = cartQuantitiesByVariantId,
            pendingVariantIds = pendingVariantIds
        )
    }
}

private fun resolveSingleVariantAction(
    product: CatalogProduct,
    variant: CatalogVariant,
    allowsOrdering: Boolean,
    isStale: Boolean,
    cartQuantitiesByVariantId: Map<String, Int>,
    pendingVariantIds: Set<String>
): CatalogTileActionState.SingleVariantQuantity {
    val currentQty = (cartQuantitiesByVariantId[variant.variantId] ?: 0).coerceAtLeast(0)
    val isPending = variant.variantId in pendingVariantIds
    val stockState = variant.stockState
    val atStockLimit = stockState is CatalogStockState.InStock &&
        currentQty >= stockState.quantity
    val availability = resolveCatalogProductAvailability(
        product = product,
        effectiveVariant = variant,
        isStale = isStale,
        allowsOrdering = allowsOrdering,
        atStockLimit = atStockLimit,
        currentQuantity = currentQty
    )
    val canAddBase = allowsOrdering &&
        !isStale &&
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
        availability = availability
    )
}

internal fun shouldShowCategoryChips(categories: List<CatalogCategory>): Boolean = categories.isNotEmpty()

internal fun catalogColumnsFor(availableWidth: Dp, horizontalPadding: Dp = 12.dp, gridGap: Dp = 11.dp): Int =
    when (windowLayoutFor(availableWidth)) {
        WindowLayout.Compact -> COMPACT_COLUMNS
        WindowLayout.Wide -> {
            val innerWidth = (availableWidth.value - horizontalPadding.value * 2f).coerceAtLeast(0f)
            val computed = ((innerWidth + gridGap.value) / (WIDE_MIN_CARD_DP + gridGap.value)).toInt()
            computed.coerceAtLeast(WIDE_MIN_COLUMNS)
        }
    }

internal fun shouldDispatchQuantityChange(action: CatalogTileActionState.SingleVariantQuantity, nextQty: Int): Boolean {
    if (action.isPending || nextQty == action.quantity || nextQty < 0) return false
    return if (nextQty > action.quantity) action.canIncrease else action.canDecrease
}
