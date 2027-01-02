package ru.oneklass.products.feature.stock.impl.presentation.inventory

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.stock.api.domain.model.StockAmount
import ru.oneklass.products.feature.stock.api.domain.model.StockBatchSource
import ru.oneklass.products.feature.stock.api.domain.model.StockPosition

internal object StockUiMapper {
    const val FILTER_IN_STOCK: String = "in_stock"
    const val FILTER_OUT_OF_STOCK: String = "out_of_stock"
    const val FILTER_UNKNOWN: String = "unknown_stock"

    fun defaultFilters(messages: StockMessageProvider): List<StockFilterOption> = listOf(
        StockFilterOption(id = FILTER_IN_STOCK, label = messages.filterInStockLabel()),
        StockFilterOption(id = FILTER_OUT_OF_STOCK, label = messages.filterOutOfStockLabel()),
        StockFilterOption(id = FILTER_UNKNOWN, label = messages.filterUnknownLabel())
    )

    fun mapAmount(amount: StockAmount): StockQuantity = when (amount) {
        is StockAmount.Exact -> StockQuantity.Exact(amount.value)
        StockAmount.Unknown -> StockQuantity.Unknown
    }

    fun mapBatchTracking(source: StockBatchSource, messages: StockMessageProvider): BatchTrackingState = when (source) {
        is StockBatchSource.Unsupported -> BatchTrackingState.Unsupported(
            reason = messages.batchesUnsupportedReason().ifBlank { source.reason }
        )
    }

    fun mapPositionItem(
        position: StockPosition,
        freshness: StockFreshness = StockFreshness.Fresh()
    ): StockPositionItem = StockPositionItem(
        variantId = position.variantId,
        productName = position.productName,
        variantName = position.variantName,
        sku = position.sku,
        unit = null,
        thumbnailUrl = position.thumbnailUrl,
        warehouseAvailable = mapAmount(position.available),
        warehouseOnHand = mapAmount(position.onHand),
        reserved = mapAmount(position.totalReserved),
        channelQuantityAvailable = position.channelQuantityAvailable?.let(::mapAmount),
        isChannelQuantityCapped = position.isChannelQuantityCapped,
        freshness = freshness,
        isStoreUnavailable = false
    )

    fun filterPositions(items: List<StockPositionItem>, filters: List<StockFilterOption>): List<StockPositionItem> {
        val selectedIds = filters.filter { it.selected }.map { it.id }.toSet()
        if (selectedIds.isEmpty()) return items
        return items.filter { item ->
            when (val available = item.warehouseAvailable) {
                StockQuantity.Unknown -> FILTER_UNKNOWN in selectedIds
                is StockQuantity.Exact -> if (available.value > 0) {
                    FILTER_IN_STOCK in selectedIds
                } else {
                    FILTER_OUT_OF_STOCK in selectedIds
                }
            }
        }
    }

    fun loadingDetailsState(storeId: StoreId, scopeKey: String, showBack: Boolean): StockDetailsUiState =
        StockDetailsUiState(
            storeId = storeId,
            contentStoreId = null,
            scopeId = scopeKey,
            contentScopeId = null,
            storeStatus = StockStoreStatus.Available,
            loadState = StockLoadState.Loading,
            position = null,
            batchTracking = BatchTrackingState.Unknown,
            selectedBatchId = null,
            showBackButton = showBack
        )

    fun revokedUiState(status: StockStoreStatus, messages: StockMessageProvider): StockUiState = StockUiState(
        allowedStores = emptyList(),
        activeStoreId = null,
        contentStoreId = null,
        scopeId = null,
        contentScopeId = null,
        storeStatus = status,
        query = "",
        availableFilters = defaultFilters(messages),
        loadState = StockLoadState.Idle,
        freshness = StockFreshness.Unknown,
        items = emptyList(),
        selectedVariantId = null,
        selectedDetails = null
    )

    fun scopeIdFor(scope: AccessScope, storeId: StoreId): String =
        "${scope.userId.value}:${scope.generation.value}:${storeId.value}"
}
