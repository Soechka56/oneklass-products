package ru.oneklass.products.feature.stock.impl.presentation.inventory

import ru.oneklass.products.core.model.StoreId

private const val THOUSAND_GROUP_SIZE = 3
private const val NON_BREAKING_SPACE = '\u00A0'

internal enum class WideDetailPaneState {
    EMPTY_SELECTION,
    MISSING_POSITION,
    CONTENT
}

internal data class StockDetailsProjection(
    val position: StockPositionItem?,
    val batches: List<StockBatchItem>,
    val selectedBatchId: String?,
    val isScopeTransitioning: Boolean,
    val isStoreUnavailable: Boolean,
    val isMissingPosition: Boolean,
    val batchSelectionAllowed: Boolean
)

internal fun isScopeMatching(
    expectedStoreId: StoreId?,
    contentStoreId: StoreId?,
    expectedScopeId: String?,
    contentScopeId: String?
): Boolean = expectedStoreId != null &&
    contentStoreId == expectedStoreId &&
    (expectedScopeId == null || contentScopeId == expectedScopeId)

internal fun activeStoreOption(state: StockUiState): StockStoreOption? =
    state.activeStoreId?.let { id -> state.allowedStores.firstOrNull { it.id == id } }

internal fun visibleStockItems(state: StockUiState): List<StockPositionItem> {
    val matchesScope = isScopeMatching(
        expectedStoreId = state.activeStoreId,
        contentStoreId = state.contentStoreId,
        expectedScopeId = state.scopeId,
        contentScopeId = state.contentScopeId
    )
    return if (state.storeStatus == StockStoreStatus.Available && matchesScope) state.items else emptyList()
}

internal fun isListScopeTransitioning(state: StockUiState): Boolean = state.storeStatus == StockStoreStatus.Available &&
    state.activeStoreId != null &&
    !isScopeMatching(
        expectedStoreId = state.activeStoreId,
        contentStoreId = state.contentStoreId,
        expectedScopeId = state.scopeId,
        contentScopeId = state.contentScopeId
    )

internal fun projectStockDetails(state: StockDetailsUiState): StockDetailsProjection {
    val matchesScope = isScopeMatching(
        expectedStoreId = state.storeId,
        contentStoreId = state.contentStoreId,
        expectedScopeId = state.scopeId,
        contentScopeId = state.contentScopeId
    )
    val position = state.position
    return when {
        state.storeStatus != StockStoreStatus.Available -> StockDetailsProjection(
            position = null,
            batches = emptyList(),
            selectedBatchId = null,
            isScopeTransitioning = false,
            isStoreUnavailable = state.storeStatus is StockStoreStatus.Unavailable,
            isMissingPosition = false,
            batchSelectionAllowed = false
        )
        !matchesScope -> StockDetailsProjection(
            position = null,
            batches = emptyList(),
            selectedBatchId = null,
            isScopeTransitioning = (state.storeId != null && state.contentStoreId != null) ||
                state.loadState is StockLoadState.Loading,
            isStoreUnavailable = false,
            isMissingPosition = false,
            batchSelectionAllowed = false
        )
        position == null -> StockDetailsProjection(
            position = null,
            batches = emptyList(),
            selectedBatchId = null,
            isScopeTransitioning = false,
            isStoreUnavailable = false,
            isMissingPosition = state.loadState !is StockLoadState.Loading && state.loadState !is StockLoadState.Error,
            batchSelectionAllowed = false
        )
        else -> projectMatchingPosition(state = state, position = position)
    }
}

private fun projectMatchingPosition(state: StockDetailsUiState, position: StockPositionItem): StockDetailsProjection {
    val isPositionStoreUnavailable = position.isStoreUnavailable
    val supported = state.batchTracking as? BatchTrackingState.Supported
    val batches = if (isPositionStoreUnavailable) emptyList() else supported?.batches.orEmpty()
    val validSelectedBatchId = state.selectedBatchId?.takeIf { selectedId ->
        !isPositionStoreUnavailable && batches.any { it.batchId == selectedId }
    }
    val selectionAllowed = !isPositionStoreUnavailable && !state.isWriting && supported?.canSelectBatch == true
    return StockDetailsProjection(
        position = position,
        batches = batches,
        selectedBatchId = validSelectedBatchId,
        isScopeTransitioning = false,
        isStoreUnavailable = isPositionStoreUnavailable,
        isMissingPosition = false,
        batchSelectionAllowed = selectionAllowed
    )
}

internal fun resolveWideDetailState(state: StockUiState): StockDetailsUiState? {
    val details = state.selectedDetails
    val selectedVariantId = state.selectedVariantId
    val canInspect = state.storeStatus == StockStoreStatus.Available &&
        !isListScopeTransitioning(state) &&
        selectedVariantId != null &&
        details != null &&
        visibleStockItems(state).any { it.variantId == selectedVariantId }
    return if (canInspect) {
        buildWideDetailState(state = state, details = details, selectedVariantId = selectedVariantId)
    } else {
        null
    }
}

private fun buildWideDetailState(
    state: StockUiState,
    details: StockDetailsUiState,
    selectedVariantId: String
): StockDetailsUiState? {
    val validContent = matchesDetailContent(state, details, selectedVariantId)
    val matchesLoadingHeader = matchesDetailLoadingHeader(state, details)
    return if (validContent || matchesLoadingHeader) {
        details.copy(
            storeId = state.activeStoreId,
            contentStoreId = if (validContent) details.contentStoreId else null,
            scopeId = state.scopeId,
            contentScopeId = if (validContent) details.contentScopeId else null,
            storeStatus = state.storeStatus,
            position = if (validContent) details.position else null,
            batchTracking = if (validContent) details.batchTracking else BatchTrackingState.Unknown,
            selectedBatchId = if (validContent) details.selectedBatchId else null,
            isWriting = state.isWriting || details.isWriting,
            showBackButton = false
        )
    } else {
        null
    }
}

private fun matchesDetailContent(
    state: StockUiState,
    details: StockDetailsUiState,
    selectedVariantId: String
): Boolean = isScopeMatching(
    expectedStoreId = state.activeStoreId,
    contentStoreId = details.contentStoreId,
    expectedScopeId = state.scopeId,
    contentScopeId = details.contentScopeId
) &&
    details.position?.variantId == selectedVariantId

private fun matchesDetailLoadingHeader(state: StockUiState, details: StockDetailsUiState): Boolean {
    val isLoadingOrError = details.loadState is StockLoadState.Loading || details.loadState is StockLoadState.Error
    val matchesScope = state.scopeId == null || details.scopeId == state.scopeId
    return isLoadingOrError &&
        details.position == null &&
        details.storeId == state.activeStoreId &&
        matchesScope
}

internal fun resolveWideDetailPaneState(state: StockUiState): WideDetailPaneState = when {
    state.selectedVariantId == null -> WideDetailPaneState.EMPTY_SELECTION
    resolveWideDetailState(state) != null -> WideDetailPaneState.CONTENT
    else -> WideDetailPaneState.MISSING_POSITION
}

internal fun isBatchSelectable(batch: StockBatchItem, selectionAllowed: Boolean): Boolean =
    // Просроченная партия дополнительно блокируется согласно правилу P3, помимо разрешения из состояния.
    selectionAllowed &&
        batch.isSelectable &&
        batch.expiryStatus != BatchExpiryStatus.EXPIRED

internal fun hasActiveFilters(state: StockUiState): Boolean =
    state.query.isNotBlank() || state.availableFilters.any { it.selected }

internal fun formatQuantityNumber(value: Int): String {
    require(value >= 0) { "Quantity value must be non-negative: $value" }
    val digits = value.toString()
    if (digits.length <= THOUSAND_GROUP_SIZE) return digits
    return buildString(digits.length + digits.length / THOUSAND_GROUP_SIZE) {
        digits.forEachIndexed { index, ch ->
            if (index > 0 && (digits.length - index) % THOUSAND_GROUP_SIZE == 0) {
                append(NON_BREAKING_SPACE)
            }
            append(ch)
        }
    }
}
