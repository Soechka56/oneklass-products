package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.orders.impl.R
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError

private const val SKELETON_TITLE_WIDTH_FRACTION = 0.5f
private const val SKELETON_META_WIDTH_FRACTION = 0.75f

@Composable
internal fun OrderDetailsScreen(
    state: OrderDetailsUiState,
    onIntent: (OrderDetailsIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val display = buildOrderDetailsDisplay(state)
    val padding = dimensionResource(DsR.dimen.ds_screen_padding)
    val spacing = dimensionResource(DsR.dimen.ds_section_gap)

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(padding),
            verticalArrangement = Arrangement.spacedBy(spacing)
        ) {
            item(key = "details_toolbar", contentType = "toolbar") {
                OrderDetailsToolbar(
                    display = display,
                    showBackButton = state.showBackButton,
                    onBack = { onIntent(OrderDetailsIntent.Back) },
                    onRefresh = { onIntent(OrderDetailsIntent.Refresh) }
                )
            }
            when (display) {
                OrderDetailsDisplayState.Loading -> {
                    item(key = "details_loading", contentType = "loading") {
                        OrderDetailsLoadingPanel()
                    }
                }
                is OrderDetailsDisplayState.Error -> {
                    item(key = "details_error", contentType = "error") {
                        OrderDetailsErrorPanel(
                            error = display.error,
                            onBack = { onIntent(OrderDetailsIntent.Back) },
                            onRetry = { onIntent(OrderDetailsIntent.Refresh) }
                        )
                    }
                }
                is OrderDetailsDisplayState.Content -> {
                    val content = display.content
                    item(key = "details_cover", contentType = "cover") {
                        OrderCoverPanel(
                            content = content,
                            onOpenStatusHistory = {
                                onIntent(OrderDetailsIntent.OpenStatusHistory(content.orderId))
                            }
                        )
                    }
                    content.pickupHandoff?.let { handoff ->
                        item(key = "details_pickup_handoff", contentType = "pickup_handoff") {
                            PickupHandoffPanel(
                                handoff = handoff,
                                actionInProgress = state.actionInProgress,
                                onRequestCode = { onIntent(OrderDetailsIntent.RequestPickupCode(content.orderId)) }
                            )
                        }
                    }
                    content.review?.let { reviewDisplay ->
                        item(key = "details_review", contentType = "review") {
                            OrderReviewPanelContent(
                                display = reviewDisplay,
                                actionInProgress = state.actionInProgress,
                                onAccept = { onIntent(OrderDetailsIntent.AcceptShortageReview(content.orderId)) },
                                onCancel = { onIntent(OrderDetailsIntent.CancelOrder(content.orderId)) }
                            )
                        }
                    }
                    item(key = "details_meta", contentType = "metadata") {
                        OrderMetadataPanel(content = content)
                    }
                    item(key = "details_contents", contentType = "contents") {
                        OrderContentsPanel(content = content)
                    }
                    if (content.statusHistory.isNotEmpty()) {
                        item(key = "details_history", contentType = "status_history") {
                            OrderStatusHistoryPanel(entries = content.statusHistory)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderDetailsToolbar(
    display: OrderDetailsDisplayState,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit
) {
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)
    val title = when (display) {
        is OrderDetailsDisplayState.Content -> stringResource(
            R.string.customerorders_order_number,
            display.content.displayNumber
        )
        else -> stringResource(R.string.customerorders_history_title)
    }
    val allowRefresh = display !is OrderDetailsDisplayState.Loading &&
        (display as? OrderDetailsDisplayState.Error)?.error != OrderLoadError.ACCESS_DENIED
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs))
    ) {
        if (showBackButton) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(touchTarget)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.customerorders_back),
                    tint = palette.ink
                )
            }
        }
        GroupTitle(
            text = title,
            modifier = Modifier.weight(1f)
        )
        if (allowRefresh) {
            IconButton(
                onClick = onRefresh,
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
private fun OrderDetailsLoadingPanel() {
    val color = palette.surfaceSoft
    val corner = MaterialTheme.shapes.extraSmall
    Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_section_gap))) {
        Hint(text = stringResource(R.string.customerorders_details_loading))
        Panel {
            Box(
                modifier = Modifier
                    .fillMaxWidth(SKELETON_TITLE_WIDTH_FRACTION)
                    .height(dimensionResource(R.dimen.customerorders_skeleton_title))
                    .background(color, corner)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(dimensionResource(R.dimen.customerorders_skeleton_badge))
                    .background(color, corner)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(SKELETON_META_WIDTH_FRACTION)
                    .height(dimensionResource(R.dimen.customerorders_skeleton_meta))
                    .background(color, corner)
            )
        }
    }
}

@Composable
private fun OrderDetailsErrorPanel(error: OrderLoadError, onBack: () -> Unit, onRetry: () -> Unit) {
    when (error) {
        OrderLoadError.NETWORK -> OrderStateMessagePanel(
            icon = Icons.Outlined.CloudOff,
            title = stringResource(R.string.customerorders_details_network_error_title),
            body = stringResource(R.string.customerorders_details_network_error_body),
            actionTitle = stringResource(R.string.customerorders_retry),
            onAction = onRetry,
            tint = palette.danger
        )
        OrderLoadError.ACCESS_DENIED -> OrderStateMessagePanel(
            icon = Icons.Outlined.Lock,
            title = stringResource(R.string.customerorders_details_access_denied_title),
            body = stringResource(R.string.customerorders_details_access_denied_body),
            actionTitle = stringResource(R.string.customerorders_back_to_orders),
            onAction = onBack,
            tint = palette.danger
        )
        OrderLoadError.UNAVAILABLE -> OrderStateMessagePanel(
            icon = Icons.Outlined.ErrorOutline,
            title = stringResource(R.string.customerorders_details_unavailable_title),
            body = stringResource(R.string.customerorders_details_unavailable_body),
            actionTitle = stringResource(R.string.customerorders_retry),
            onAction = onRetry,
            tint = palette.muted
        )
    }
}
