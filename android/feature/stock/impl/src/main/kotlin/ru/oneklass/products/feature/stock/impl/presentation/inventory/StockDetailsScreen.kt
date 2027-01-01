package ru.oneklass.products.feature.stock.impl.presentation.inventory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ru.oneklass.products.core.designsystem.R as DesignSystemR
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.stock.impl.R

@Composable
internal fun StockDetailsScreen(
    state: StockDetailsUiState,
    onIntent: (StockIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val projection = projectStockDetails(state)
    val screenPadding = dimensionResource(DesignSystemR.dimen.ds_screen_padding)
    val spaceLg = dimensionResource(R.dimen.inventory_space_lg)

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (state.showBackButton) {
                DetailsTopBar(
                    title = stringResource(R.string.inventory_details_title),
                    onBack = { onIntent(StockIntent.CloseDetails) }
                )
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(screenPadding),
                verticalArrangement = Arrangement.spacedBy(screenPadding)
            ) {
                stockDetailsBody(state = state, projection = projection, onIntent = onIntent)
                item(key = "details_bottom_spacer", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(spaceLg))
                }
            }
        }
    }
}

private fun LazyListScope.stockDetailsBody(
    state: StockDetailsUiState,
    projection: StockDetailsProjection,
    onIntent: (StockIntent) -> Unit
) {
    val position = projection.position
    when {
        state.storeStatus is StockStoreStatus.SelectionRequired -> item(
            key = "details_select_store",
            contentType = "state_panel"
        ) {
            InventoryStatePanel(
                icon = Icons.Outlined.Storefront,
                title = stringResource(R.string.inventory_store_selection_title),
                body = stringResource(R.string.inventory_store_selection_body)
            )
        }
        state.storeStatus is StockStoreStatus.NoAllowedStores -> item(
            key = "details_no_stores",
            contentType = "state_panel"
        ) {
            InventoryStatePanel(
                icon = Icons.Outlined.Storefront,
                title = stringResource(R.string.inventory_store_no_allowed_title),
                body = stringResource(R.string.inventory_store_no_allowed_body)
            )
        }
        projection.isStoreUnavailable -> item(
            key = "details_store_unavailable",
            contentType = "state_panel"
        ) {
            val reason = (state.storeStatus as? StockStoreStatus.Unavailable)?.reason?.takeIf { it.isNotBlank() }
            InventoryStatePanel(
                icon = Icons.Outlined.ErrorOutline,
                title = stringResource(R.string.inventory_store_unavailable_title),
                body = reason ?: stringResource(R.string.inventory_store_unavailable_body),
                isError = true,
                actionLabel = stringResource(R.string.inventory_retry_action),
                onAction = { onIntent(StockIntent.RetryDetails) }
            )
        }
        projection.isScopeTransitioning -> item(key = "details_transition", contentType = "loading") {
            InventoryLoadingPanel(title = stringResource(R.string.inventory_store_switching_title))
        }
        state.loadState is StockLoadState.Loading && position == null -> item(
            key = "details_loading",
            contentType = "loading"
        ) {
            InventoryLoadingPanel(title = stringResource(R.string.inventory_loading_details))
        }
        state.loadState is StockLoadState.Error && position == null -> detailsErrorItem(
            loadError = state.loadState,
            onRetry = { onIntent(StockIntent.RetryDetails) }
        )
        projection.isMissingPosition || position == null -> item(
            key = "details_missing",
            contentType = "state_panel"
        ) {
            InventoryStatePanel(
                icon = Icons.Outlined.Inventory2,
                title = stringResource(R.string.inventory_details_missing_title),
                body = stringResource(R.string.inventory_details_missing_body)
            )
        }
        else -> detailsContentSection(state = state, projection = projection, position = position, onIntent = onIntent)
    }
}

private fun LazyListScope.detailsErrorItem(loadError: StockLoadState.Error, onRetry: () -> Unit) {
    item(key = "details_error", contentType = "state_panel") {
        InventoryStatePanel(
            icon = Icons.Outlined.ErrorOutline,
            title = stringResource(R.string.inventory_error_details_title),
            body = loadError.message?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.inventory_error_default_body),
            isError = true,
            actionLabel = if (loadError.canRetry) stringResource(R.string.inventory_retry_action) else null,
            onAction = if (loadError.canRetry) onRetry else null
        )
    }
}

private fun LazyListScope.detailsContentSection(
    state: StockDetailsUiState,
    projection: StockDetailsProjection,
    position: StockPositionItem,
    onIntent: (StockIntent) -> Unit
) {
    val freshness = when {
        state.freshness is StockFreshness.Stale -> state.freshness
        position.freshness is StockFreshness.Stale -> position.freshness
        state.freshness is StockFreshness.Fresh -> state.freshness
        else -> position.freshness
    }
    if (freshness is StockFreshness.Stale) {
        item(key = "details_stale", contentType = "banner") {
            InventoryStaleBanner(freshness = freshness)
        }
    }
    item(key = "position_summary", contentType = "summary") {
        PositionSummaryPanel(position = position, freshness = freshness)
    }
    item(key = "stock_metrics", contentType = "metrics") {
        StockMetricsPanel(position = position)
    }
    item(key = "batches_header", contentType = "section_header") {
        BatchesSectionHeader(
            batchCount = if (state.batchTracking is BatchTrackingState.Supported) projection.batches.size else null
        )
    }
    batchTrackingSection(
        storeId = state.storeId,
        position = position,
        tracking = state.batchTracking,
        projection = projection,
        onIntent = onIntent
    )
}

private fun LazyListScope.batchTrackingSection(
    storeId: StoreId?,
    position: StockPositionItem,
    tracking: BatchTrackingState,
    projection: StockDetailsProjection,
    onIntent: (StockIntent) -> Unit
) {
    when (tracking) {
        is BatchTrackingState.Unsupported -> item(key = "batches_unsupported", contentType = "batches_empty") {
            InventoryStatePanel(
                icon = Icons.Outlined.Inventory2,
                title = stringResource(R.string.inventory_batches_unsupported_title),
                body = tracking.reason?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.inventory_batches_unsupported_body)
            )
        }
        BatchTrackingState.Unknown -> item(key = "batches_unknown", contentType = "batches_empty") {
            InventoryStatePanel(
                icon = Icons.AutoMirrored.Outlined.HelpOutline,
                title = stringResource(R.string.inventory_batches_unknown_title),
                body = stringResource(R.string.inventory_batches_unknown_body)
            )
        }
        is BatchTrackingState.Supported -> if (projection.batches.isEmpty()) {
            item(key = "batches_empty", contentType = "batches_empty") {
                InventoryStatePanel(
                    icon = Icons.Outlined.Inventory2,
                    title = stringResource(R.string.inventory_batches_empty_title),
                    body = stringResource(R.string.inventory_batches_empty_body)
                )
            }
        } else {
            items(
                items = projection.batches,
                key = { batch -> "${storeId?.value}:${position.variantId}:${batch.batchId}" },
                contentType = { "batch_row" }
            ) { batch ->
                BatchRow(
                    batch = batch,
                    isSelected = batch.batchId == projection.selectedBatchId,
                    selectionAllowed = projection.batchSelectionAllowed,
                    onSelect = { batchId -> onIntent(StockIntent.SelectBatch(position.variantId, batchId)) }
                )
            }
        }
    }
}

@Composable
private fun DetailsTopBar(title: String, onBack: () -> Unit) {
    val touch = dimensionResource(DesignSystemR.dimen.ds_touch)
    val itemGap = dimensionResource(DesignSystemR.dimen.ds_item_gap)
    val backDescription = stringResource(R.string.inventory_back_cd)
    Surface(color = palette.surface) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = touch)
                    .padding(horizontal = itemGap),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(itemGap)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(touch)
                        .semantics { contentDescription = backDescription }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = null,
                        tint = palette.ink
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.ink,
                    modifier = Modifier.weight(1f)
                )
            }
            HorizontalDivider(
                thickness = dimensionResource(DesignSystemR.dimen.ds_line),
                color = palette.line
            )
        }
    }
}

@Composable
private fun PositionSummaryPanel(position: StockPositionItem, freshness: StockFreshness) {
    val panelPadding = dimensionResource(DesignSystemR.dimen.ds_panel_padding)
    val freshnessText = when (freshness) {
        is StockFreshness.Fresh -> stringResource(R.string.inventory_details_fresh_value)
        is StockFreshness.Stale -> stringResource(R.string.inventory_details_stale_value)
        StockFreshness.Unknown -> stringResource(R.string.inventory_details_unknown_value)
    }
    Panel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(panelPadding)
        ) {
            InventoryPhotoPlaceholder(
                thumbnailUrl = position.thumbnailUrl,
                contentDescription = position.productName,
                size = dimensionResource(R.dimen.inventory_detail_photo_size)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignSystemR.dimen.ds_xs))
            ) {
                Text(
                    text = position.productName,
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.ink
                )
                position.variantName?.takeIf { it.isNotBlank() }?.let { variantName ->
                    Text(
                        text = variantName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.muted
                    )
                }
                val skuText = position.sku?.takeIf { it.isNotBlank() }?.let { sku ->
                    stringResource(R.string.inventory_sku_format, sku)
                } ?: stringResource(R.string.inventory_sku_missing)
                Text(
                    text = skuText,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
                InventoryStockBadges(
                    quantity = position.warehouseAvailable,
                    unit = position.unit,
                    freshness = freshness,
                    isStoreUnavailable = position.isStoreUnavailable,
                    modifier = Modifier.padding(top = dimensionResource(DesignSystemR.dimen.ds_xs))
                )
            }
        }
        HorizontalDivider(
            thickness = dimensionResource(DesignSystemR.dimen.ds_line),
            color = palette.line
        )
        PairRow(
            label = stringResource(R.string.inventory_unit_label),
            value = position.unit?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.inventory_unit_missing)
        )
        PairRow(
            label = stringResource(R.string.inventory_details_freshness_label),
            value = freshnessText
        )
    }
}

@Composable
private fun StockMetricsPanel(position: StockPositionItem) {
    Panel {
        GroupTitle(text = stringResource(R.string.inventory_details_metrics_title))
        PairRow(
            label = stringResource(R.string.inventory_warehouse_available_label),
            value = formatStockQuantityText(position.warehouseAvailable, position.unit)
        )
        position.warehouseOnHand?.let { onHand ->
            PairRow(
                label = stringResource(R.string.inventory_warehouse_on_hand_label),
                value = formatStockQuantityText(onHand, position.unit)
            )
        }
        position.reserved?.let { reserved ->
            PairRow(
                label = stringResource(R.string.inventory_reserved_label),
                value = formatStockQuantityText(reserved, position.unit)
            )
        }
        position.channelQuantityAvailable?.let { channelQty ->
            HorizontalDivider(
                thickness = dimensionResource(DesignSystemR.dimen.ds_line),
                color = palette.line
            )
            PairRow(
                label = stringResource(R.string.inventory_channel_available_label),
                value = formatStockQuantityText(channelQty, position.unit)
            )
            if (position.isChannelQuantityCapped || position.warehouseAvailable is StockQuantity.Unknown) {
                Hint(text = stringResource(R.string.inventory_channel_caveat))
            }
        }
    }
}

@Composable
private fun BatchesSectionHeader(batchCount: Int?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignSystemR.dimen.ds_item_gap))
    ) {
        GroupTitle(
            text = stringResource(R.string.inventory_details_batches_title),
            modifier = Modifier.weight(1f)
        )
        if (batchCount != null) {
            Hint(
                text = stringResource(
                    R.string.inventory_batches_count,
                    formatQuantityNumber(batchCount)
                )
            )
        }
    }
}
