package ru.oneklass.products.feature.picking.impl.presentation.assembly

import ru.oneklass.products.core.model.OrderStatus

internal fun bucketForStatus(status: OrderStatus): PickingQueueFilter = when (status) {
    OrderStatus.Placed -> PickingQueueFilter.NEW
    OrderStatus.Picking -> PickingQueueFilter.IN_PROGRESS
    OrderStatus.NeedsReview -> PickingQueueFilter.WAITING_REVIEW
    OrderStatus.Ready, OrderStatus.InDelivery -> PickingQueueFilter.READY
    OrderStatus.Issued, OrderStatus.Delivered, OrderStatus.Cancelled -> PickingQueueFilter.COMPLETED
    is OrderStatus.Unknown -> PickingQueueFilter.ALL
}

internal fun filterQueueItems(items: List<PickingQueueItemUi>, filter: PickingQueueFilter): List<PickingQueueItemUi> =
    when (filter) {
        PickingQueueFilter.ALL -> items
        else -> items.filter { item -> bucketForStatus(item.status) == filter }
    }

internal fun canLaunchQueueAction(item: PickingQueueItemUi): Boolean {
    val action = item.primaryAction
    val allowedByClaim = action != null &&
        when (item.claimState) {
            PickingClaimState.AVAILABLE -> action.kind != PickingQueueActionKind.OPEN_HANDOVER
            PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE -> true
            PickingClaimState.PENDING,
            PickingClaimState.CLAIMED_BY_OTHER,
            PickingClaimState.UNAVAILABLE
            -> false
        }
    return action != null && action.enabled && item.status !is OrderStatus.Unknown && allowedByClaim
}
