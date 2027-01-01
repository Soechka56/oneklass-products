package ru.oneklass.products.feature.stock.impl.presentation.inventory

import androidx.compose.runtime.Immutable
import ru.oneklass.products.core.common.mvi.UiIntent
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.core.model.StoreId

@Immutable
internal data class StockStoreOption(
    val id: StoreId,
    val name: String,
    val address: String? = null,
    val isAvailable: Boolean = true
) {
    init {
        require(name.isNotBlank()) { "StockStoreOption.name must not be blank" }
    }
}

@Immutable
internal sealed interface StockStoreStatus {
    data object Available : StockStoreStatus

    data class Unavailable(val reason: String? = null) : StockStoreStatus

    data object SelectionRequired : StockStoreStatus

    data object NoAllowedStores : StockStoreStatus
}

@Immutable
internal data class StockFilterOption(val id: String, val label: String, val selected: Boolean = false) {
    init {
        require(id.isNotBlank()) { "StockFilterOption.id must not be blank" }
        require(label.isNotBlank()) { "StockFilterOption.label must not be blank" }
    }
}

@Immutable
internal sealed interface StockFreshness {
    data class Fresh(val updatedAtLabel: String? = null) : StockFreshness

    data class Stale(val updatedAtLabel: String? = null, val reason: String? = null) : StockFreshness

    data object Unknown : StockFreshness
}

@Immutable
internal sealed interface StockQuantity {
    data class Exact(val value: Int) : StockQuantity {
        init {
            require(value >= 0) { "StockQuantity.Exact must be non-negative: $value" }
        }
    }

    data object Unknown : StockQuantity
}

@Immutable
internal enum class BatchExpiryStatus {
    VALID,
    EXPIRES_TODAY,
    EXPIRED,
    UNKNOWN
}

@Immutable
internal data class StockBatchItem(
    val batchId: String,
    val batchNumber: String? = null,
    val quantity: StockQuantity = StockQuantity.Unknown,
    val unit: String? = null,
    val expiryDateLabel: String? = null,
    val expiryStatus: BatchExpiryStatus = BatchExpiryStatus.UNKNOWN,
    val isSelectable: Boolean = false,
    val unavailableReason: String? = null
) {
    init {
        require(batchId.isNotBlank()) { "StockBatchItem.batchId must not be blank" }
    }
}

@Immutable
internal sealed interface BatchTrackingState {
    data class Supported(val batches: List<StockBatchItem>, val canSelectBatch: Boolean = false) : BatchTrackingState

    data class Unsupported(val reason: String? = null) : BatchTrackingState

    data object Unknown : BatchTrackingState
}

@Immutable
internal sealed interface StockLoadState {
    data object Idle : StockLoadState

    data object Loading : StockLoadState

    data class Error(val message: String? = null, val canRetry: Boolean = true) : StockLoadState

    data object Ready : StockLoadState
}

@Immutable
internal data class StockPositionItem(
    val variantId: String,
    val productName: String,
    val variantName: String? = null,
    val sku: String? = null,
    val unit: String? = null,
    val thumbnailUrl: String? = null,
    val warehouseAvailable: StockQuantity = StockQuantity.Unknown,
    val warehouseOnHand: StockQuantity? = null,
    val reserved: StockQuantity? = null,
    val channelQuantityAvailable: StockQuantity? = null,
    val isChannelQuantityCapped: Boolean = false,
    val freshness: StockFreshness = StockFreshness.Unknown,
    val isStoreUnavailable: Boolean = false
) {
    init {
        require(variantId.isNotBlank()) { "StockPositionItem.variantId must not be blank" }
        require(productName.isNotBlank()) { "StockPositionItem.productName must not be blank" }
    }
}

@Immutable
internal data class StockDetailsUiState(
    val storeId: StoreId? = null,
    val contentStoreId: StoreId? = null,
    val scopeId: String? = null,
    val contentScopeId: String? = null,
    val storeStatus: StockStoreStatus = StockStoreStatus.Available,
    val loadState: StockLoadState = StockLoadState.Idle,
    val position: StockPositionItem? = null,
    val batchTracking: BatchTrackingState = BatchTrackingState.Unknown,
    val selectedBatchId: String? = null,
    val isWriting: Boolean = false,
    val freshness: StockFreshness = StockFreshness.Unknown,
    val showBackButton: Boolean = true
) : UiState

@Immutable
internal data class StockUiState(
    val allowedStores: List<StockStoreOption> = emptyList(),
    val activeStoreId: StoreId? = null,
    val contentStoreId: StoreId? = null,
    val scopeId: String? = null,
    val contentScopeId: String? = null,
    val storeStatus: StockStoreStatus = StockStoreStatus.Available,
    val query: String = "",
    val availableFilters: List<StockFilterOption> = emptyList(),
    val loadState: StockLoadState = StockLoadState.Idle,
    val freshness: StockFreshness = StockFreshness.Unknown,
    val items: List<StockPositionItem> = emptyList(),
    val selectedVariantId: String? = null,
    val selectedDetails: StockDetailsUiState? = null,
    val isWriting: Boolean = false
) : UiState

internal sealed interface StockIntent : UiIntent {
    data class SelectStore(val storeId: StoreId) : StockIntent

    data class SearchQueryChanged(val query: String) : StockIntent

    data class ToggleFilter(val filterId: String) : StockIntent

    data object ResetFilters : StockIntent

    data class OpenPosition(val variantId: String) : StockIntent

    data class SelectBatch(val variantId: String, val batchId: String) : StockIntent

    data object Refresh : StockIntent

    data object RetryDetails : StockIntent

    data object CloseDetails : StockIntent
}
