package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.designsystem.layout.windowLayoutFor
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.impl.R
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadState

private const val LIST_PANE_WEIGHT = 0.42f
private const val DETAILS_PANE_WEIGHT = 0.58f

@Composable
internal fun CustomerOrdersLayout(
    state: CustomerOrdersLayoutState,
    onHistoryIntent: (OrderHistoryIntent) -> Unit,
    onDetailsIntent: (OrderDetailsIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        when (windowLayoutFor(maxWidth)) {
            WindowLayout.Compact -> {
                if (state.selectedOrderId == null) {
                    OrderHistoryScreen(
                        state = state.historyState.copy(selectedOrderId = null),
                        onIntent = onHistoryIntent
                    )
                } else {
                    OrderDetailsScreen(
                        state = state.detailsState.copy(
                            expectedOrderId = state.detailsState.expectedOrderId ?: state.selectedOrderId,
                            showBackButton = true
                        ),
                        onIntent = onDetailsIntent
                    )
                }
            }
            WindowLayout.Wide -> {
                Row(modifier = Modifier.fillMaxSize()) {
                    OrderHistoryScreen(
                        state = state.historyState.copy(selectedOrderId = state.selectedOrderId),
                        onIntent = onHistoryIntent,
                        modifier = Modifier
                            .weight(LIST_PANE_WEIGHT)
                            .fillMaxHeight()
                    )
                    VerticalDivider(
                        thickness = dimensionResource(DsR.dimen.ds_line),
                        color = palette.line
                    )
                    Box(
                        modifier = Modifier
                            .weight(DETAILS_PANE_WEIGHT)
                            .fillMaxHeight()
                    ) {
                        if (state.selectedOrderId == null) {
                            WideEmptySelectionPane()
                        } else {
                            OrderDetailsScreen(
                                state = state.detailsState.copy(
                                    expectedOrderId = state.detailsState.expectedOrderId ?: state.selectedOrderId,
                                    showBackButton = false
                                ),
                                onIntent = onDetailsIntent
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WideEmptySelectionPane() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(dimensionResource(R.dimen.customerorders_space_xl)),
            contentAlignment = Alignment.Center
        ) {
            OrderStateMessagePanel(
                icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                title = stringResource(R.string.customerorders_wide_empty_title),
                body = stringResource(R.string.customerorders_wide_empty_body)
            )
        }
    }
}

private fun previewLayoutState(selectedId: String?): CustomerOrdersLayoutState {
    val summary = OrderSummary(
        orderId = "ord-1042",
        ownerId = UserId("buyer-1"),
        storeId = StoreId("store-central"),
        fulfillment = FulfillmentType.PICKUP,
        status = OrderStatus.Ready,
        total = Money(minorUnits = 3766L, currency = CurrencyCode.RUB)
    )
    return CustomerOrdersLayoutState(
        historyState = OrderHistoryUiState(
            loadState = OrderLoadState(data = listOf(summary)),
            metadataByOrderId = mapOf(
                "ord-1042" to OrderListMetadata(
                    displayNumber = "1042",
                    createdAtLabel = "01.01.2027 · 12:40",
                    lineCount = 2
                )
            )
        ),
        detailsState = OrderDetailsUiState(
            loadState = OrderLoadState(data = if (selectedId != null) summary else null),
            displayNumber = "1042",
            createdAtLabel = "01.01.2027 · 12:40",
            storeLabel = "У дома · Центральная, 8",
            pickupHandoff = PickupHandoffPermission(
                isOwnerVerified = true,
                canRequestCode = true
            )
        ),
        selectedOrderId = selectedId
    )
}

@Preview(name = "OrdersLayout Compact 599dp Light", widthDp = 599, heightDp = 640)
@Composable
private fun OrdersLayoutCompactLightPreview() {
    OneKlassTheme(dark = false) {
        CustomerOrdersLayout(
            state = previewLayoutState(selectedId = null),
            onHistoryIntent = {},
            onDetailsIntent = {}
        )
    }
}

@Preview(
    name = "OrdersLayout Wide Empty 600dp Dark",
    widthDp = 600,
    heightDp = 640,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun OrdersLayoutWideEmptyDarkPreview() {
    OneKlassTheme(dark = true) {
        CustomerOrdersLayout(
            state = previewLayoutState(selectedId = null),
            onHistoryIntent = {},
            onDetailsIntent = {}
        )
    }
}

@Preview(name = "OrdersLayout Wide Selected 840dp Light", widthDp = 840, heightDp = 680)
@Composable
private fun OrdersLayoutWideSelectedLightPreview() {
    OneKlassTheme(dark = false) {
        CustomerOrdersLayout(
            state = previewLayoutState(selectedId = "ord-1042"),
            onHistoryIntent = {},
            onDetailsIntent = {}
        )
    }
}
