package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.compose.runtime.Immutable
import ru.oneklass.products.core.common.mvi.UiIntent
import ru.oneklass.products.core.common.mvi.UiState
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadState

@Immutable
internal data class OrderListMetadata(
    val displayNumber: String? = null,
    val createdAtLabel: String? = null,
    val lineCount: Int? = null,
    val storeName: String? = null
)

@Immutable
internal data class OrderHistoryUiState(
    val loadState: OrderLoadState<List<OrderSummary>> = OrderLoadState(),
    val metadataByOrderId: Map<String, OrderListMetadata> = emptyMap(),
    val selectedOrderId: String? = null,
    val hasNextPage: Boolean = false,
    val isLoadingMore: Boolean = false
) : UiState

internal sealed interface OrderHistoryIntent : UiIntent {
    data object Refresh : OrderHistoryIntent

    data object LoadNextPage : OrderHistoryIntent

    data class OpenOrder(val orderId: String) : OrderHistoryIntent

    data object GoToCatalog : OrderHistoryIntent
}

@Immutable
internal data class OrderLineUi(
    val lineId: String,
    val title: String,
    val orderedQuantity: Int,
    val pickedQuantity: Int? = null,
    val unitLabel: String? = null,
    val unitPrice: Money? = null,
    val originalUnitPrice: Money? = null,
    val lineTotal: Money? = null,
    val isFinalPrice: Boolean = false
)

@Immutable
internal data class OrderPromoSummaryUi(val code: String, val discount: Money, val description: String? = null)

@Immutable
internal data class OrderStatusHistoryEntryUi(val label: String, val timestampLabel: String? = null)

@Immutable
internal data class OrderReviewLineUi(
    val lineId: String,
    val title: String,
    val originalQuantity: Int,
    val newQuantity: Int,
    val originalLineTotal: Money? = null,
    val newLineTotal: Money? = null,
    val unitLabel: String? = null,
    val reason: String? = null
)

@Immutable
internal data class OrderShortageReviewUi(
    val changedLines: List<OrderReviewLineUi>,
    val originalTotal: Money,
    val newTotal: Money,
    val canAcceptPermission: Boolean = false,
    val canCancelPermission: Boolean = false,
    val isCompositionEmpty: Boolean = false
)

@Immutable
internal data class PickupHandoffPermission(
    val isOwnerVerified: Boolean = false,
    val canRequestCode: Boolean = false,
    val serverIssuedCode: String? = null
)

@Immutable
internal data class OrderDetailsUiState(
    val loadState: OrderLoadState<OrderSummary> = OrderLoadState(),
    val expectedOrderId: String? = null,
    val displayNumber: String? = null,
    val createdAtLabel: String? = null,
    val storeLabel: String? = null,
    val deliveryAddress: String? = null,
    val slotLabel: String? = null,
    val recipientLabel: String? = null,
    val leaveAtDoor: Boolean = false,
    val comment: String? = null,
    val paymentStatusLabel: String? = null,
    val assemblyStatusLabel: String? = null,
    val partnerLabel: String? = null,
    val partnerIsDemo: Boolean = false,
    val trackingNumbers: List<String> = emptyList(),
    val subtotal: Money? = null,
    val shippingPrice: Money? = null,
    val discount: Money? = null,
    val lines: List<OrderLineUi> = emptyList(),
    val promo: OrderPromoSummaryUi? = null,
    val statusHistory: List<OrderStatusHistoryEntryUi> = emptyList(),
    val canOpenStatusHistory: Boolean = false,
    val review: OrderShortageReviewUi? = null,
    val pickupHandoff: PickupHandoffPermission = PickupHandoffPermission(),
    val showBackButton: Boolean = true,
    val actionInProgress: Boolean = false
) : UiState

internal sealed interface OrderDetailsIntent : UiIntent {
    data object Back : OrderDetailsIntent

    data object Refresh : OrderDetailsIntent

    data class AcceptShortageReview(val orderId: String) : OrderDetailsIntent

    data class CancelOrder(val orderId: String) : OrderDetailsIntent

    data class RequestPickupCode(val orderId: String) : OrderDetailsIntent

    data class OpenStatusHistory(val orderId: String) : OrderDetailsIntent
}

@Immutable
internal data class CustomerOrdersLayoutState(
    val historyState: OrderHistoryUiState = OrderHistoryUiState(),
    val detailsState: OrderDetailsUiState = OrderDetailsUiState(),
    val selectedOrderId: String? = null
) : UiState
