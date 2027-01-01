package ru.oneklass.products.feature.stock.impl.presentation.inventory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import ru.oneklass.products.core.designsystem.R as DesignSystemR
import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.designsystem.layout.windowLayoutFor
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.stock.impl.R

@Composable
internal fun StockScreen(state: StockUiState, onIntent: (StockIntent) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val layout = windowLayoutFor(maxWidth)
            when (layout) {
                WindowLayout.Compact -> StockListPane(
                    state = state,
                    showSelection = false,
                    onIntent = onIntent,
                    modifier = Modifier.fillMaxSize()
                )
                WindowLayout.Wide -> Row(modifier = Modifier.fillMaxSize()) {
                    StockListPane(
                        state = state,
                        showSelection = true,
                        onIntent = onIntent,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    VerticalDivider(
                        thickness = dimensionResource(DesignSystemR.dimen.ds_line),
                        color = palette.line
                    )
                    StockWideDetailPane(
                        state = state,
                        onIntent = onIntent,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun StockListPane(
    state: StockUiState,
    showSelection: Boolean,
    onIntent: (StockIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeStore = activeStoreOption(state)
    val visibleItems = visibleStockItems(state)
    val isTransitioning = isListScopeTransitioning(state)
    val screenPadding = dimensionResource(DesignSystemR.dimen.ds_screen_padding)
    val spaceLg = dimensionResource(R.dimen.inventory_space_lg)
    val canRefresh = state.activeStoreId != null &&
        !state.isWriting &&
        state.loadState !is StockLoadState.Loading

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(screenPadding),
        verticalArrangement = Arrangement.spacedBy(screenPadding)
    ) {
        item(key = "header", contentType = "header") {
            InventoryStoreHeader(
                allowedStores = state.allowedStores,
                activeStore = activeStore,
                storeStatus = state.storeStatus,
                onSelectStore = { storeId -> onIntent(StockIntent.SelectStore(storeId)) },
                onRefresh = { onIntent(StockIntent.Refresh) },
                canRefresh = canRefresh
            )
        }
        item(key = "search", contentType = "search") {
            InventorySearchField(
                query = state.query,
                onQueryChange = { query -> onIntent(StockIntent.SearchQueryChanged(query)) }
            )
        }
        if (state.availableFilters.isNotEmpty()) {
            item(key = "filters", contentType = "filters") {
                InventoryFilterRow(
                    filters = state.availableFilters,
                    onToggleFilter = { filterId -> onIntent(StockIntent.ToggleFilter(filterId)) }
                )
            }
        }
        if (
            state.freshness is StockFreshness.Stale &&
            state.storeStatus == StockStoreStatus.Available &&
            !isTransitioning
        ) {
            item(key = "stale_banner", contentType = "banner") {
                InventoryStaleBanner(freshness = state.freshness)
            }
        }
        stockListContent(
            state = state,
            visibleItems = visibleItems,
            isTransitioning = isTransitioning,
            showSelection = showSelection,
            onIntent = onIntent
        )
        item(key = "list_bottom_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(spaceLg))
        }
    }
}

private fun LazyListScope.stockListContent(
    state: StockUiState,
    visibleItems: List<StockPositionItem>,
    isTransitioning: Boolean,
    showSelection: Boolean,
    onIntent: (StockIntent) -> Unit
) {
    when {
        state.storeStatus != StockStoreStatus.Available -> storeStatusListItem(
            storeStatus = state.storeStatus,
            hasActiveStore = state.activeStoreId != null,
            onRetry = { onIntent(StockIntent.Refresh) }
        )
        isTransitioning -> item(key = "scope_transitioning", contentType = "loading") {
            InventoryStatePanel(
                icon = Icons.Outlined.Storefront,
                title = stringResource(R.string.inventory_store_switching_title),
                body = stringResource(R.string.inventory_store_switching_body)
            )
        }
        state.loadState is StockLoadState.Loading && visibleItems.isEmpty() -> item(
            key = "loading",
            contentType = "loading"
        ) {
            InventoryLoadingPanel(title = stringResource(R.string.inventory_loading_title))
        }
        state.loadState is StockLoadState.Error && visibleItems.isEmpty() -> stockListErrorItem(
            key = "error",
            loadError = state.loadState,
            onRetry = { onIntent(StockIntent.Refresh) }
        )
        visibleItems.isEmpty() -> stockListEmptyItem(
            filtered = hasActiveFilters(state),
            onReset = { onIntent(StockIntent.ResetFilters) }
        )
        else -> readyStockItems(
            state = state,
            visibleItems = visibleItems,
            showSelection = showSelection,
            onIntent = onIntent
        )
    }
}

private fun LazyListScope.storeStatusListItem(
    storeStatus: StockStoreStatus,
    hasActiveStore: Boolean,
    onRetry: () -> Unit
) {
    when (storeStatus) {
        StockStoreStatus.SelectionRequired -> item(key = "store_selection_required", contentType = "state_panel") {
            InventoryStatePanel(
                icon = Icons.Outlined.Storefront,
                title = stringResource(R.string.inventory_store_selection_title),
                body = stringResource(R.string.inventory_store_selection_body)
            )
        }
        StockStoreStatus.NoAllowedStores -> item(key = "store_no_allowed", contentType = "state_panel") {
            InventoryStatePanel(
                icon = Icons.Outlined.Storefront,
                title = stringResource(R.string.inventory_store_no_allowed_title),
                body = stringResource(R.string.inventory_store_no_allowed_body)
            )
        }
        is StockStoreStatus.Unavailable -> item(key = "store_unavailable", contentType = "state_panel") {
            val reason = storeStatus.reason?.takeIf { it.isNotBlank() }
            InventoryStatePanel(
                icon = Icons.Outlined.ErrorOutline,
                title = stringResource(R.string.inventory_store_unavailable_title),
                body = reason ?: stringResource(R.string.inventory_store_unavailable_body),
                isError = true,
                actionLabel = if (hasActiveStore) stringResource(R.string.inventory_retry_action) else null,
                onAction = if (hasActiveStore) onRetry else null
            )
        }
        StockStoreStatus.Available -> Unit
    }
}

private fun LazyListScope.stockListErrorItem(key: String, loadError: StockLoadState.Error, onRetry: () -> Unit) {
    item(key = key, contentType = "state_panel") {
        InventoryStatePanel(
            icon = Icons.Outlined.ErrorOutline,
            title = stringResource(R.string.inventory_error_title),
            body = loadError.message?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.inventory_error_default_body),
            isError = true,
            actionLabel = if (loadError.canRetry) stringResource(R.string.inventory_retry_action) else null,
            onAction = if (loadError.canRetry) onRetry else null
        )
    }
}

private fun LazyListScope.stockListEmptyItem(filtered: Boolean, onReset: () -> Unit) {
    item(key = "empty", contentType = "state_panel") {
        InventoryStatePanel(
            icon = if (filtered) Icons.Outlined.SearchOff else Icons.Outlined.Inventory2,
            title = stringResource(R.string.inventory_empty_title),
            body = stringResource(
                if (filtered) R.string.inventory_empty_filtered_body else R.string.inventory_empty_store_body
            ),
            actionLabel = if (filtered) stringResource(R.string.inventory_filters_reset) else null,
            onAction = if (filtered) onReset else null
        )
    }
}

private fun LazyListScope.readyStockItems(
    state: StockUiState,
    visibleItems: List<StockPositionItem>,
    showSelection: Boolean,
    onIntent: (StockIntent) -> Unit
) {
    if (state.loadState is StockLoadState.Loading) {
        item(key = "refreshing", contentType = "loading") {
            InventoryLoadingPanel(title = stringResource(R.string.inventory_loading_title))
        }
    }
    if (state.loadState is StockLoadState.Error) {
        stockListErrorItem(
            key = "inline_error",
            loadError = state.loadState,
            onRetry = { onIntent(StockIntent.Refresh) }
        )
    }
    items(
        items = visibleItems,
        key = { item -> "${state.activeStoreId?.value}:${item.variantId}" },
        contentType = { "stock_position" }
    ) { item ->
        val effectiveFreshness = if (state.freshness is StockFreshness.Stale) state.freshness else item.freshness
        StockPositionRow(
            item = item,
            freshness = effectiveFreshness,
            showSelection = showSelection,
            isSelected = showSelection && item.variantId == state.selectedVariantId,
            onOpen = { onIntent(StockIntent.OpenPosition(item.variantId)) }
        )
    }
}

@Composable
private fun StockWideDetailPane(state: StockUiState, onIntent: (StockIntent) -> Unit, modifier: Modifier = Modifier) {
    val transitioning = isListScopeTransitioning(state)
    val detailState = resolveWideDetailState(state)
    when {
        state.storeStatus != StockStoreStatus.Available || transitioning -> StockWideStatusPane(
            storeStatus = state.storeStatus,
            transitioning = transitioning,
            modifier = modifier
        )
        detailState != null -> StockDetailsScreen(
            state = detailState,
            onIntent = onIntent,
            modifier = modifier
        )
        else -> StockWideFallbackPane(
            isMissing = resolveWideDetailPaneState(state) == WideDetailPaneState.MISSING_POSITION,
            modifier = modifier
        )
    }
}

@Composable
private fun StockWideStatusPane(storeStatus: StockStoreStatus, transitioning: Boolean, modifier: Modifier = Modifier) {
    val isUnavailable = storeStatus is StockStoreStatus.Unavailable
    val noAllowedStores = storeStatus is StockStoreStatus.NoAllowedStores
    val titleRes = when {
        transitioning -> R.string.inventory_store_switching_title
        isUnavailable -> R.string.inventory_store_unavailable_title
        noAllowedStores -> R.string.inventory_store_no_allowed_title
        else -> R.string.inventory_store_selection_title
    }
    val bodyRes = when {
        transitioning -> R.string.inventory_store_switching_body
        isUnavailable -> R.string.inventory_store_unavailable_body
        noAllowedStores -> R.string.inventory_store_no_allowed_body
        else -> R.string.inventory_store_selection_body
    }
    Box(
        modifier = modifier.padding(dimensionResource(DesignSystemR.dimen.ds_screen_padding)),
        contentAlignment = Alignment.Center
    ) {
        InventoryStatePanel(
            icon = if (isUnavailable) Icons.Outlined.ErrorOutline else Icons.Outlined.Storefront,
            title = stringResource(titleRes),
            body = stringResource(bodyRes),
            isError = isUnavailable
        )
    }
}

@Composable
private fun StockWideFallbackPane(isMissing: Boolean, modifier: Modifier = Modifier) {
    val icon = if (isMissing) Icons.Outlined.ErrorOutline else Icons.Outlined.Inventory2
    val titleRes = if (isMissing) {
        R.string.inventory_details_missing_title
    } else {
        R.string.inventory_details_empty_selection_title
    }
    val bodyRes = if (isMissing) {
        R.string.inventory_details_missing_body
    } else {
        R.string.inventory_details_empty_selection_body
    }
    Box(
        modifier = modifier.padding(dimensionResource(DesignSystemR.dimen.ds_screen_padding)),
        contentAlignment = Alignment.Center
    ) {
        InventoryStatePanel(
            icon = icon,
            title = stringResource(titleRes),
            body = stringResource(bodyRes)
        )
    }
}
