package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.orders.impl.R
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError

private const val SKELETON_CARD_COUNT = 3
private const val SKELETON_META_WIDTH_FRACTION = 0.55f
private const val SKELETON_TITLE_WIDTH_FRACTION = 0.7f
private const val SKELETON_BADGE_WIDTH_FRACTION = 0.4f

@Composable
internal fun OrderHistoryScreen(
    state: OrderHistoryUiState,
    onIntent: (OrderHistoryIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val display = buildOrderHistoryDisplay(state)
    val contentPadding = dimensionResource(DsR.dimen.ds_screen_padding)
    val itemSpacing = dimensionResource(DsR.dimen.ds_section_gap)

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(contentPadding),
            verticalArrangement = Arrangement.spacedBy(itemSpacing)
        ) {
            item(key = "history_header", contentType = "header") {
                OrderHistoryHeader(
                    showRefresh = display.blockingError != OrderLoadError.ACCESS_DENIED && !display.isInitialLoading,
                    isRefreshing = display.isRefreshing || display.isLoadingMore,
                    onRefresh = { onIntent(OrderHistoryIntent.Refresh) }
                )
            }
            if (display.isRefreshing) {
                item(key = "history_refreshing", contentType = "refresh_indicator") {
                    RefreshingBanner()
                }
            }
            if (display.bannerError == OrderLoadError.NETWORK) {
                item(key = "history_network_banner", contentType = "error_banner") {
                    HistoryNetworkBanner(onRetry = { onIntent(OrderHistoryIntent.Refresh) })
                }
            }
            when {
                display.isInitialLoading -> {
                    item(key = "history_loading_label", contentType = "loading") {
                        Hint(text = stringResource(R.string.customerorders_loading))
                    }
                    items(count = SKELETON_CARD_COUNT, key = { "skeleton_$it" }, contentType = { "skeleton" }) {
                        OrderHistorySkeletonCard()
                    }
                }
                display.blockingError != null -> {
                    item(key = "history_blocking_error", contentType = "blocking_error") {
                        HistoryBlockingErrorPanel(
                            error = display.blockingError,
                            onRetry = { onIntent(OrderHistoryIntent.Refresh) }
                        )
                    }
                }
                display.isEmpty -> {
                    item(key = "history_empty", contentType = "empty") {
                        OrderStateMessagePanel(
                            icon = Icons.Outlined.ShoppingBag,
                            title = stringResource(R.string.customerorders_empty_title),
                            body = stringResource(R.string.customerorders_empty_subtitle),
                            actionTitle = stringResource(R.string.customerorders_go_to_catalog),
                            onAction = { onIntent(OrderHistoryIntent.GoToCatalog) },
                            secondaryActionTitle = stringResource(R.string.customerorders_refresh),
                            onSecondaryAction = { onIntent(OrderHistoryIntent.Refresh) }
                        )
                    }
                }
                else -> {
                    items(
                        items = display.rows,
                        key = { it.orderId },
                        contentType = { if (it.isUrgent) "urgent_order" else "order" }
                    ) { row ->
                        OrderHistoryCard(
                            row = row,
                            onOpen = { onIntent(OrderHistoryIntent.OpenOrder(row.orderId)) }
                        )
                    }
                    if (display.canLoadMore || display.isLoadingMore) {
                        item(key = "history_load_more", contentType = "load_more") {
                            OrderHistoryLoadMoreFooter(
                                isLoadingMore = display.isLoadingMore,
                                onLoadMore = { onIntent(OrderHistoryIntent.LoadNextPage) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderHistoryHeader(showRefresh: Boolean, isRefreshing: Boolean, onRefresh: () -> Unit) {
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        GroupTitle(
            text = stringResource(R.string.customerorders_history_title),
            modifier = Modifier.weight(1f)
        )
        if (showRefresh) {
            IconButton(
                onClick = onRefresh,
                enabled = !isRefreshing,
                modifier = Modifier.size(touchTarget)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = stringResource(R.string.customerorders_refresh),
                    tint = palette.ink
                )
            }
        }
    }
}

@Composable
private fun RefreshingBanner() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
            color = palette.primary,
            strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke)
        )
        Hint(text = stringResource(R.string.customerorders_refreshing))
    }
}

@Composable
private fun HistoryNetworkBanner(onRetry: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = palette.dangerBg,
        border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.danger)
    ) {
        Column(
            modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_panel_padding)),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
        ) {
            Text(
                text = stringResource(R.string.customerorders_history_network_error_title),
                style = MaterialTheme.typography.titleSmall,
                color = palette.danger
            )
            Text(
                text = stringResource(R.string.customerorders_history_network_error_body),
                style = MaterialTheme.typography.bodySmall,
                color = palette.ink
            )
            Action(
                title = stringResource(R.string.customerorders_retry),
                onClick = onRetry
            )
        }
    }
}

@Composable
private fun HistoryBlockingErrorPanel(error: OrderLoadError, onRetry: () -> Unit) {
    when (error) {
        OrderLoadError.NETWORK -> OrderStateMessagePanel(
            icon = Icons.Outlined.CloudOff,
            title = stringResource(R.string.customerorders_history_network_error_title),
            body = stringResource(R.string.customerorders_history_network_error_empty),
            actionTitle = stringResource(R.string.customerorders_retry),
            onAction = onRetry,
            tint = palette.danger
        )
        OrderLoadError.ACCESS_DENIED -> OrderStateMessagePanel(
            icon = Icons.Outlined.Lock,
            title = stringResource(R.string.customerorders_history_access_denied_title),
            body = stringResource(R.string.customerorders_history_access_denied_body),
            tint = palette.danger
        )
        OrderLoadError.UNAVAILABLE -> OrderStateMessagePanel(
            icon = Icons.Outlined.ErrorOutline,
            title = stringResource(R.string.customerorders_history_unavailable_title),
            body = stringResource(R.string.customerorders_history_unavailable_body),
            actionTitle = stringResource(R.string.customerorders_retry),
            onAction = onRetry,
            tint = palette.muted
        )
    }
}

@Composable
private fun OrderHistorySkeletonCard() {
    val lineColor = palette.surfaceSoft
    val corner = MaterialTheme.shapes.extraSmall
    Panel {
        Box(
            modifier = Modifier
                .fillMaxWidth(SKELETON_META_WIDTH_FRACTION)
                .height(dimensionResource(R.dimen.customerorders_skeleton_meta))
                .background(lineColor, corner)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(SKELETON_TITLE_WIDTH_FRACTION)
                .height(dimensionResource(R.dimen.customerorders_skeleton_title))
                .background(lineColor, corner)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(SKELETON_BADGE_WIDTH_FRACTION)
                .height(dimensionResource(R.dimen.customerorders_skeleton_badge))
                .background(lineColor, corner)
        )
    }
}

@Composable
private fun OrderHistoryCard(row: OrderHistoryRowDisplay, onOpen: () -> Unit) {
    val border = when {
        row.isSelected -> BorderStroke(dimensionResource(R.dimen.customerorders_urgent_border), palette.primary)
        row.isUrgent -> BorderStroke(dimensionResource(R.dimen.customerorders_urgent_border), palette.addBorder)
        else -> BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.line)
    }
    val container = if (row.isUrgent) palette.addBg else palette.surface
    val orderTitle = stringResource(R.string.customerorders_order_number, row.displayNumber)
    val metadataLine = buildOrderMetaLine(row)
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                selected = row.isSelected
            }
            .clickable(role = Role.Button, onClick = onOpen),
        shape = MaterialTheme.shapes.medium,
        color = container,
        border = border,
        shadowElevation = dimensionResource(DsR.dimen.ds_line)
    ) {
        Column(
            modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_panel_padding)),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
        ) {
            Text(
                text = metadataLine,
                style = MaterialTheme.typography.bodySmall,
                color = if (row.isUrgent) palette.addInk else palette.muted
            )
            Text(
                text = orderTitle,
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (row.isUrgent) {
                Text(
                    text = stringResource(R.string.customerorders_needs_review_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.addInk
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OrderStatusBadge(
                    statusKey = row.statusKey,
                    tone = row.tone,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(dimensionResource(DsR.dimen.ds_item_gap)))
                OutlinedButton(
                    onClick = onOpen,
                    modifier = Modifier.heightIn(min = touchTarget),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.lineStrong)
                ) {
                    Text(
                        text = stringResource(R.string.customerorders_open),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.ink
                    )
                }
            }
        }
    }
}

@Composable
private fun OrderHistoryLoadMoreFooter(isLoadingMore: Boolean, onLoadMore: () -> Unit) {
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)
    if (isLoadingMore) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = touchTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(
                dimensionResource(DsR.dimen.ds_item_gap),
                Alignment.CenterHorizontally
            )
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                color = palette.primary,
                strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke)
            )
            Hint(text = stringResource(R.string.customerorders_loading_more))
        }
    } else {
        OutlinedButton(
            onClick = onLoadMore,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = touchTarget),
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.lineStrong)
        ) {
            Text(
                text = stringResource(R.string.customerorders_load_more),
                style = MaterialTheme.typography.labelMedium,
                color = palette.ink
            )
        }
    }
}

@Composable
private fun buildOrderMetaLine(row: OrderHistoryRowDisplay): String {
    val parts = buildList {
        add(fulfillmentLabel(row.fulfillment))
        if (row.fulfillment == FulfillmentType.PICKUP) {
            row.storeName?.let { add(it) }
        }
        row.lineCount?.let { count ->
            add(pluralStringResource(R.plurals.customerorders_line_count_short, count, count))
        }
        add(row.totalFormatted)
        row.createdAtLabel?.let { add(it) }
    }
    return parts.joinToString(stringResource(R.string.customerorders_metadata_separator))
}
