package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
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
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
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
                    isBusy = state.isRefreshing || state.actionInProgress,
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
                    if (content.isRefreshing) {
                        item(key = "details_refreshing", contentType = "refresh_indicator") {
                            DetailsRefreshingBanner()
                        }
                    }
                    if (content.refreshBannerError == OrderLoadError.NETWORK) {
                        item(key = "details_refresh_network", contentType = "refresh_error") {
                            DetailsNetworkBanner(onRetry = { onIntent(OrderDetailsIntent.Refresh) })
                        }
                    }
                    content.actionMessage?.let { message ->
                        item(key = "details_action_message", contentType = "action_message") {
                            OrderActionMessageBanner(message = message)
                        }
                    }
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
                    content.deliveryPartner?.let { partner ->
                        item(key = "details_delivery_partner", contentType = "delivery_partner") {
                            OrderDeliveryPartnerPanel(
                                partner = partner,
                                partnerIsDemo = content.partnerIsDemo
                            )
                        }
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
    isBusy: Boolean,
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
                enabled = !isBusy,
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
private fun DetailsRefreshingBanner() {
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
        Hint(text = stringResource(R.string.customerorders_details_refreshing))
    }
}

@Composable
private fun DetailsNetworkBanner(onRetry: () -> Unit) {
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
                text = stringResource(R.string.customerorders_details_refresh_network_title),
                style = MaterialTheme.typography.titleSmall,
                color = palette.danger
            )
            Text(
                text = stringResource(R.string.customerorders_details_refresh_network_body),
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
private fun OrderActionMessageBanner(message: OrderActionMessage) {
    val isError = message == OrderActionMessage.NETWORK_ERROR ||
        message == OrderActionMessage.ACTION_UNAVAILABLE ||
        message == OrderActionMessage.SHORTAGE_EMPTY_COMPOSITION
    val bg = if (isError) palette.dangerBg else palette.addBg
    val border = if (isError) palette.danger else palette.addBorder
    val ink = if (isError) palette.danger else palette.addInk
    val textRes = when (message) {
        OrderActionMessage.SHORTAGE_ACCEPT_UNSUPPORTED -> R.string.customerorders_action_shortage_accept_unsupported
        OrderActionMessage.ORDER_CANCEL_UNSUPPORTED -> R.string.customerorders_action_order_cancel_unsupported
        OrderActionMessage.SHORTAGE_EMPTY_COMPOSITION -> R.string.customerorders_action_shortage_empty_composition
        OrderActionMessage.PICKUP_CODE_UNSUPPORTED -> R.string.customerorders_action_pickup_code_unsupported
        OrderActionMessage.NETWORK_ERROR -> R.string.customerorders_action_network_error
        OrderActionMessage.ACTION_UNAVAILABLE -> R.string.customerorders_action_unavailable
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = bg,
        border = BorderStroke(dimensionResource(DsR.dimen.ds_line), border)
    ) {
        Text(
            text = stringResource(textRes),
            modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_panel_padding)),
            style = MaterialTheme.typography.bodySmall,
            color = ink
        )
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
