package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError

private const val PICKING_STAGE_INDEX = 1
private const val READY_STAGE_INDEX = 2
private const val TERMINAL_OR_DELIVERY_STAGE_INDEX = 3
private const val DELIVERED_STAGE_INDEX = 4

internal enum class CustomerOrderTone {
    NEUTRAL,
    INFO,
    WARNING,
    SUCCESS,
    DANGER
}

internal enum class CustomerOrderStatusKey {
    PLACED,
    PICKING,
    NEEDS_REVIEW,
    READY_PICKUP,
    READY_DELIVERY,
    ISSUED,
    IN_DELIVERY,
    DELIVERED,
    CANCELLED,
    UNKNOWN
}

internal enum class OrderStageKey {
    PLACED,
    PICKING,
    READY,
    IN_DELIVERY,
    DELIVERED,
    ISSUED
}

internal data class OrderStageItem(val key: OrderStageKey, val passed: Boolean, val current: Boolean)

internal data class OrderHistoryRowDisplay(
    val orderId: String,
    val displayNumber: String,
    val fulfillment: FulfillmentType,
    val statusKey: CustomerOrderStatusKey,
    val tone: CustomerOrderTone,
    val totalFormatted: String,
    val createdAtLabel: String?,
    val lineCount: Int?,
    val storeName: String? = null,
    val isUrgent: Boolean,
    val isSelected: Boolean
)

internal data class OrderHistoryDisplayState(
    val rows: List<OrderHistoryRowDisplay>,
    val isInitialLoading: Boolean,
    val isRefreshing: Boolean,
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    val isEmpty: Boolean,
    val bannerError: OrderLoadError?,
    val blockingError: OrderLoadError?
)

internal data class OrderReviewDisplay(
    val changedLines: List<OrderReviewLineUi>,
    val originalTotalFormatted: String,
    val newTotalFormatted: String,
    val deltaFormatted: String?,
    val isCompositionEmpty: Boolean,
    val showAcceptAction: Boolean,
    val showCancelAction: Boolean,
    val acceptEnabled: Boolean,
    val cancelEnabled: Boolean
)

internal data class PickupHandoffDisplay(
    val serverIssuedCode: String?,
    val showRequestAction: Boolean,
    val showUnsupportedNotice: Boolean = false
)

internal data class OrderDetailsDisplayContent(
    val orderId: String,
    val displayNumber: String,
    val fulfillment: FulfillmentType,
    val statusKey: CustomerOrderStatusKey,
    val tone: CustomerOrderTone,
    val isUnknownStatus: Boolean,
    val stages: List<OrderStageItem>,
    val totalFormatted: String,
    val createdAtLabel: String?,
    val placeLabel: String?,
    val slotLabel: String?,
    val recipientLabel: String?,
    val leaveAtDoor: Boolean,
    val comment: String?,
    val paymentStatusLabel: String?,
    val assemblyStatusLabel: String? = null,
    val partnerLabel: String?,
    val partnerIsDemo: Boolean,
    val trackingNumbers: List<String> = emptyList(),
    val deliveryPartner: OrderDeliveryPartnerUi? = null,
    val subtotalFormatted: String? = null,
    val shippingPriceFormatted: String? = null,
    val discountFormatted: String? = null,
    val lines: List<OrderLineUi>,
    val showPickedProgress: Boolean,
    val promo: OrderPromoSummaryUi?,
    val statusHistory: List<OrderStatusHistoryEntryUi>,
    val canOpenStatusHistory: Boolean,
    val review: OrderReviewDisplay?,
    val pickupHandoff: PickupHandoffDisplay?,
    val isRefreshing: Boolean = false,
    val refreshBannerError: OrderLoadError? = null,
    val actionMessage: OrderActionMessage? = null
)

internal sealed interface OrderDetailsDisplayState {
    data object Loading : OrderDetailsDisplayState

    data class Error(val error: OrderLoadError) : OrderDetailsDisplayState

    data class Content(val content: OrderDetailsDisplayContent) : OrderDetailsDisplayState
}

internal fun resolveStatusPresentation(
    status: OrderStatus,
    fulfillment: FulfillmentType
): Pair<CustomerOrderStatusKey, CustomerOrderTone> = when (status) {
    OrderStatus.Placed -> CustomerOrderStatusKey.PLACED to CustomerOrderTone.INFO
    OrderStatus.Picking -> CustomerOrderStatusKey.PICKING to CustomerOrderTone.INFO
    OrderStatus.NeedsReview -> CustomerOrderStatusKey.NEEDS_REVIEW to CustomerOrderTone.WARNING
    OrderStatus.Ready -> when (fulfillment) {
        FulfillmentType.PICKUP -> CustomerOrderStatusKey.READY_PICKUP to CustomerOrderTone.SUCCESS
        FulfillmentType.DELIVERY -> CustomerOrderStatusKey.READY_DELIVERY to CustomerOrderTone.SUCCESS
    }
    OrderStatus.Issued -> CustomerOrderStatusKey.ISSUED to CustomerOrderTone.SUCCESS
    OrderStatus.InDelivery -> CustomerOrderStatusKey.IN_DELIVERY to CustomerOrderTone.INFO
    OrderStatus.Delivered -> CustomerOrderStatusKey.DELIVERED to CustomerOrderTone.SUCCESS
    OrderStatus.Cancelled -> CustomerOrderStatusKey.CANCELLED to CustomerOrderTone.DANGER
    is OrderStatus.Unknown -> CustomerOrderStatusKey.UNKNOWN to CustomerOrderTone.NEUTRAL
}

internal fun buildOrderStages(status: OrderStatus, fulfillment: FulfillmentType): List<OrderStageItem> {
    val currentIndex = resolveStageIndex(status, fulfillment)
    return if (currentIndex == null) {
        emptyList()
    } else {
        val keys = when (fulfillment) {
            FulfillmentType.PICKUP -> listOf(
                OrderStageKey.PLACED,
                OrderStageKey.PICKING,
                OrderStageKey.READY,
                OrderStageKey.ISSUED
            )
            FulfillmentType.DELIVERY -> listOf(
                OrderStageKey.PLACED,
                OrderStageKey.PICKING,
                OrderStageKey.READY,
                OrderStageKey.IN_DELIVERY,
                OrderStageKey.DELIVERED
            )
        }
        keys.mapIndexed { index, key ->
            OrderStageItem(
                key = key,
                passed = index < currentIndex,
                current = index == currentIndex
            )
        }
    }
}

private fun resolveStageIndex(status: OrderStatus, fulfillment: FulfillmentType): Int? = when (status) {
    OrderStatus.Placed -> 0
    OrderStatus.Picking,
    OrderStatus.NeedsReview
    -> PICKING_STAGE_INDEX
    OrderStatus.Ready -> READY_STAGE_INDEX
    OrderStatus.Issued -> if (fulfillment == FulfillmentType.PICKUP) TERMINAL_OR_DELIVERY_STAGE_INDEX else null
    OrderStatus.InDelivery -> if (fulfillment == FulfillmentType.DELIVERY) TERMINAL_OR_DELIVERY_STAGE_INDEX else null
    OrderStatus.Delivered -> if (fulfillment == FulfillmentType.DELIVERY) DELIVERED_STAGE_INDEX else null
    OrderStatus.Cancelled,
    is OrderStatus.Unknown
    -> null
}

internal fun buildOrderHistoryDisplay(state: OrderHistoryUiState): OrderHistoryDisplayState {
    val error = state.loadState.error
    val loading = state.loadState.loading
    val clearList = error == OrderLoadError.ACCESS_DENIED || error == OrderLoadError.UNAVAILABLE
    val rawOrders = state.loadState.data.takeUnless { clearList }
    val rows = mapSortedHistoryRows(rawOrders, state.metadataByOrderId, state.selectedOrderId)
    val hasRows = rows.isNotEmpty()
    val blockingError = resolveHistoryBlockingError(
        error = error,
        hasRows = hasRows,
        loading = loading,
        hasData = rawOrders != null
    )
    val noBlockingError = blockingError == null
    val paginationReady = hasRows && noBlockingError
    return OrderHistoryDisplayState(
        rows = rows,
        isInitialLoading = loading && !hasRows && noBlockingError,
        isRefreshing = loading && hasRows && !state.isLoadingMore,
        isLoadingMore = state.isLoadingMore && paginationReady,
        canLoadMore = state.hasNextPage && paginationReady && !loading && !state.isLoadingMore,
        isEmpty = isEmptyHistory(loading, noBlockingError, rawOrders),
        bannerError = OrderLoadError.NETWORK.takeIf { error == it && hasRows },
        blockingError = blockingError
    )
}

private fun isEmptyHistory(loading: Boolean, noBlockingError: Boolean, rawOrders: List<OrderSummary>?): Boolean =
    !loading && noBlockingError && rawOrders != null && rawOrders.isEmpty()

private fun mapSortedHistoryRows(
    rawOrders: List<OrderSummary>?,
    metadataByOrderId: Map<String, OrderListMetadata>,
    selectedOrderId: String?
): List<OrderHistoryRowDisplay> = rawOrders
    .orEmpty()
    // Заказы с недобором поднимаем вверх с сохранением исходного порядка внутри групп.
    .sortedByDescending { it.status.requiresCustomerReview }
    .map { summary ->
        mapOrderHistoryRow(
            summary = summary,
            metadata = metadataByOrderId[summary.orderId],
            selectedOrderId = selectedOrderId
        )
    }

private fun mapOrderHistoryRow(
    summary: OrderSummary,
    metadata: OrderListMetadata?,
    selectedOrderId: String?
): OrderHistoryRowDisplay {
    val (statusKey, tone) = resolveStatusPresentation(summary.status, summary.fulfillment)
    return OrderHistoryRowDisplay(
        orderId = summary.orderId,
        displayNumber = metadata?.displayNumber.trimmedOrNull() ?: summary.orderId,
        fulfillment = summary.fulfillment,
        statusKey = statusKey,
        tone = tone,
        totalFormatted = formatOrderMoney(summary.total),
        createdAtLabel = metadata?.createdAtLabel.trimmedOrNull(),
        lineCount = metadata?.lineCount?.takeIf { it >= 0 },
        storeName = metadata?.storeName.trimmedOrNull(),
        isUrgent = summary.status.requiresCustomerReview,
        isSelected = selectedOrderId == summary.orderId
    )
}

private fun resolveHistoryBlockingError(
    error: OrderLoadError?,
    hasRows: Boolean,
    loading: Boolean,
    hasData: Boolean
): OrderLoadError? = when {
    error == OrderLoadError.ACCESS_DENIED -> OrderLoadError.ACCESS_DENIED
    error == OrderLoadError.UNAVAILABLE -> OrderLoadError.UNAVAILABLE
    error == OrderLoadError.NETWORK && !hasRows -> OrderLoadError.NETWORK
    error == null && !loading && !hasData -> OrderLoadError.UNAVAILABLE
    else -> null
}

internal fun buildOrderReviewDisplay(
    review: OrderShortageReviewUi,
    status: OrderStatus,
    lines: List<OrderLineUi>,
    actionInProgress: Boolean
): OrderReviewDisplay {
    val compositionEmpty = isCompositionCompletelyEmpty(review, lines)
    val allowedByStatus = status.requiresCustomerReview
    val showAccept = allowedByStatus && review.canAcceptPermission && !compositionEmpty
    val showCancel = allowedByStatus && review.canCancelPermission
    val delta = computeMoneyDelta(original = review.originalTotal, updated = review.newTotal)
    return OrderReviewDisplay(
        changedLines = review.changedLines,
        originalTotalFormatted = formatOrderMoney(review.originalTotal),
        newTotalFormatted = formatOrderMoney(review.newTotal),
        deltaFormatted = delta?.let { formatOrderMoney(it, signed = true) },
        isCompositionEmpty = compositionEmpty,
        showAcceptAction = showAccept,
        showCancelAction = showCancel,
        acceptEnabled = showAccept && !actionInProgress,
        cancelEnabled = showCancel && !actionInProgress
    )
}

private fun isCompositionCompletelyEmpty(review: OrderShortageReviewUi, lines: List<OrderLineUi>): Boolean = when {
    review.isCompositionEmpty -> true
    lines.isNotEmpty() -> lines.all { (it.pickedQuantity ?: it.orderedQuantity) <= 0 }
    else -> review.changedLines.isNotEmpty() && review.changedLines.all { it.newQuantity <= 0 }
}

internal fun buildOrderDetailsDisplay(state: OrderDetailsUiState): OrderDetailsDisplayState {
    // При загрузке, ошибке или несовпадении ID убираем прошлую сводку и все приватные действия.
    val error = state.loadState.error
    val fatalRefreshError = state.refreshError
        ?.takeIf { it == OrderLoadError.ACCESS_DENIED || it == OrderLoadError.UNAVAILABLE }
    val summary = state.loadState.data
    val expectedId = state.expectedOrderId
    return when {
        error != null -> OrderDetailsDisplayState.Error(error)
        fatalRefreshError != null -> OrderDetailsDisplayState.Error(fatalRefreshError)
        state.loadState.loading -> OrderDetailsDisplayState.Loading
        summary == null -> OrderDetailsDisplayState.Error(OrderLoadError.UNAVAILABLE)
        expectedId != null && summary.orderId != expectedId -> {
            OrderDetailsDisplayState.Error(OrderLoadError.ACCESS_DENIED)
        }
        else -> OrderDetailsDisplayState.Content(mapOrderDetailsContent(state, summary))
    }
}

private data class FormattedOrderBreakdown(
    val subtotalFormatted: String?,
    val shippingPriceFormatted: String?,
    val discountFormatted: String?,
    val trackingNumbers: List<String>
)

private fun formatOrderBreakdown(state: OrderDetailsUiState, fulfillment: FulfillmentType): FormattedOrderBreakdown {
    val shippingFormatted = state.shippingPrice
        ?.takeIf { fulfillment == FulfillmentType.DELIVERY || it.minorUnits > 0L }
        ?.let { formatOrderMoney(it) }
    val discountFormatted = if (state.promo == null) {
        state.discount?.takeIf { it.minorUnits > 0L }?.let { formatOrderMoney(-it) }
    } else {
        null
    }
    val trackingNumbers = if (fulfillment == FulfillmentType.DELIVERY) {
        state.trackingNumbers.mapNotNull { it.trimmedOrNull() }.distinct()
    } else {
        emptyList()
    }
    return FormattedOrderBreakdown(
        subtotalFormatted = state.subtotal?.let { formatOrderMoney(it) },
        shippingPriceFormatted = shippingFormatted,
        discountFormatted = discountFormatted,
        trackingNumbers = trackingNumbers
    )
}

private fun mapOrderDetailsContent(state: OrderDetailsUiState, summary: OrderSummary): OrderDetailsDisplayContent {
    val (statusKey, tone) = resolveStatusPresentation(summary.status, summary.fulfillment)
    val pickupHandoff = resolvePickupHandoff(state.pickupHandoff, summary)
    val reviewDisplay = if (summary.status.requiresCustomerReview && state.review != null) {
        buildOrderReviewDisplay(
            review = state.review,
            status = summary.status,
            lines = state.lines,
            actionInProgress = state.actionInProgress
        )
    } else {
        null
    }
    val isDelivery = summary.fulfillment == FulfillmentType.DELIVERY
    val placeLabel = if (isDelivery) {
        state.deliveryAddress.trimmedOrNull() ?: state.storeLabel.trimmedOrNull()
    } else {
        state.storeLabel.trimmedOrNull()
    }
    val breakdown = formatOrderBreakdown(state, summary.fulfillment)
    return OrderDetailsDisplayContent(
        orderId = summary.orderId,
        displayNumber = state.displayNumber.trimmedOrNull() ?: summary.orderId,
        fulfillment = summary.fulfillment,
        statusKey = statusKey,
        tone = tone,
        isUnknownStatus = !summary.status.isKnown,
        stages = buildOrderStages(summary.status, summary.fulfillment),
        totalFormatted = formatOrderMoney(summary.total),
        createdAtLabel = state.createdAtLabel.trimmedOrNull(),
        placeLabel = placeLabel,
        slotLabel = state.slotLabel.trimmedOrNull(),
        recipientLabel = state.recipientLabel.trimmedOrNull(),
        leaveAtDoor = state.leaveAtDoor && isDelivery,
        comment = state.comment.trimmedOrNull(),
        paymentStatusLabel = state.paymentStatusLabel.trimmedOrNull(),
        assemblyStatusLabel = state.assemblyStatusLabel.trimmedOrNull(),
        partnerLabel = if (isDelivery) state.partnerLabel.trimmedOrNull() else null,
        partnerIsDemo = state.partnerIsDemo && isDelivery,
        trackingNumbers = breakdown.trackingNumbers,
        deliveryPartner = if (isDelivery) resolveDeliveryPartnerUi(state, breakdown.trackingNumbers) else null,
        subtotalFormatted = breakdown.subtotalFormatted,
        shippingPriceFormatted = breakdown.shippingPriceFormatted,
        discountFormatted = breakdown.discountFormatted,
        lines = state.lines,
        showPickedProgress = summary.status != OrderStatus.Placed && summary.status.isKnown,
        promo = state.promo,
        statusHistory = state.statusHistory,
        canOpenStatusHistory = state.canOpenStatusHistory,
        review = reviewDisplay,
        pickupHandoff = pickupHandoff,
        isRefreshing = state.isRefreshing,
        refreshBannerError = OrderLoadError.NETWORK.takeIf { state.refreshError == it },
        actionMessage = state.actionMessage
    )
}

private fun resolvePickupHandoff(permission: PickupHandoffPermission, summary: OrderSummary): PickupHandoffDisplay? {
    val isReadyPickup = summary.fulfillment == FulfillmentType.PICKUP && summary.status.allowsPickupCodeDisplay
    val serverCode = permission.serverIssuedCode.trimmedOrNull()
    val showAction = permission.canRequestCode && serverCode == null
    val showUnsupported = permission.isCodeIssuanceUnsupported && serverCode == null && !showAction
    val hasPayload = serverCode != null || showAction || showUnsupported
    val allowed = isReadyPickup && permission.isOwnerVerified
    return if (allowed && hasPayload) {
        PickupHandoffDisplay(
            serverIssuedCode = serverCode,
            showRequestAction = showAction,
            showUnsupportedNotice = showUnsupported
        )
    } else {
        null
    }
}
