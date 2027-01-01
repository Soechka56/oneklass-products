package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.feature.picking.impl.R

@Composable
internal fun filterLabel(filter: PickingQueueFilter): String = stringResource(
    when (filter) {
        PickingQueueFilter.ALL -> R.string.assembly_queue_filter_all
        PickingQueueFilter.NEW -> R.string.assembly_queue_filter_new
        PickingQueueFilter.IN_PROGRESS -> R.string.assembly_queue_filter_in_progress
        PickingQueueFilter.WAITING_REVIEW -> R.string.assembly_queue_filter_waiting_review
        PickingQueueFilter.READY -> R.string.assembly_queue_filter_ready
        PickingQueueFilter.COMPLETED -> R.string.assembly_queue_filter_completed
    }
)

@Composable
internal fun fulfillmentLabel(type: FulfillmentType): String = stringResource(
    when (type) {
        FulfillmentType.PICKUP -> R.string.assembly_fulfillment_pickup
        FulfillmentType.DELIVERY -> R.string.assembly_fulfillment_delivery
    }
)

internal fun fulfillmentIcon(type: FulfillmentType): ImageVector = when (type) {
    FulfillmentType.PICKUP -> Icons.Outlined.Storefront
    FulfillmentType.DELIVERY -> Icons.Outlined.LocalShipping
}

@Composable
internal fun shortageReasonLabel(reason: ShortageReason): String = stringResource(
    when (reason) {
        ShortageReason.OUT_OF_STOCK -> R.string.assembly_shortage_reason_out_of_stock
        ShortageReason.DAMAGED -> R.string.assembly_shortage_reason_damaged
        ShortageReason.EXPIRED_BATCH -> R.string.assembly_shortage_reason_expired_batch
    }
)

@Composable
internal fun queueActionLabel(kind: PickingQueueActionKind, fulfillmentType: FulfillmentType): String = stringResource(
    when (kind) {
        PickingQueueActionKind.CLAIM -> R.string.assembly_queue_action_claim
        PickingQueueActionKind.OPEN_TASK -> R.string.assembly_queue_action_open_task
        PickingQueueActionKind.OPEN_HANDOVER -> when (fulfillmentType) {
            FulfillmentType.PICKUP -> R.string.assembly_queue_action_open_pickup
            FulfillmentType.DELIVERY -> R.string.assembly_queue_action_open_delivery
        }
        PickingQueueActionKind.OPEN_DETAILS -> R.string.assembly_queue_action_open
    }
)

@Composable
internal fun orderStatusStyle(status: OrderStatus, fulfillmentType: FulfillmentType): StatusBadgeStyle {
    // В StoreColors нет отдельных success/warning/info, поэтому статус передаётся парой «цвет + иконка + текст».
    val colors = palette
    return when (status) {
        OrderStatus.Placed -> StatusBadgeStyle(
            label = stringResource(R.string.assembly_status_placed),
            containerColor = colors.surfaceSoft,
            contentColor = colors.ink,
            borderColor = colors.lineStrong,
            icon = Icons.AutoMirrored.Outlined.ReceiptLong
        )
        OrderStatus.Picking -> StatusBadgeStyle(
            label = stringResource(R.string.assembly_status_picking),
            containerColor = colors.primarySoft,
            contentColor = colors.ink,
            borderColor = colors.primary,
            icon = Icons.Outlined.Inventory2
        )
        OrderStatus.NeedsReview -> StatusBadgeStyle(
            label = stringResource(R.string.assembly_status_needs_review),
            containerColor = colors.addBg,
            contentColor = colors.addInk,
            borderColor = colors.addBorder,
            icon = Icons.Outlined.HourglassTop
        )
        OrderStatus.Ready -> StatusBadgeStyle(
            label = stringResource(
                when (fulfillmentType) {
                    FulfillmentType.PICKUP -> R.string.assembly_status_ready_pickup
                    FulfillmentType.DELIVERY -> R.string.assembly_status_ready_delivery
                }
            ),
            containerColor = colors.brand,
            contentColor = colors.brandInk,
            borderColor = colors.addBorder,
            icon = Icons.Outlined.CheckCircle
        )
        OrderStatus.Issued -> StatusBadgeStyle(
            label = stringResource(R.string.assembly_status_issued),
            containerColor = colors.surfaceSoft,
            contentColor = colors.ink,
            borderColor = colors.lineStrong,
            icon = Icons.Outlined.CheckCircle
        )
        OrderStatus.InDelivery -> StatusBadgeStyle(
            label = stringResource(R.string.assembly_status_in_delivery),
            containerColor = colors.addBg,
            contentColor = colors.addInk,
            borderColor = colors.addBorder,
            icon = Icons.Outlined.LocalShipping
        )
        OrderStatus.Delivered -> StatusBadgeStyle(
            label = stringResource(R.string.assembly_status_delivered),
            containerColor = colors.surfaceSoft,
            contentColor = colors.ink,
            borderColor = colors.lineStrong,
            icon = Icons.Outlined.CheckCircle
        )
        OrderStatus.Cancelled -> StatusBadgeStyle(
            label = stringResource(R.string.assembly_status_cancelled),
            containerColor = colors.dangerBg,
            contentColor = colors.danger,
            borderColor = colors.danger,
            icon = Icons.Outlined.Block
        )
        is OrderStatus.Unknown -> StatusBadgeStyle(
            label = stringResource(R.string.assembly_status_unknown),
            containerColor = colors.surfaceSoft,
            contentColor = colors.ink,
            borderColor = colors.lineStrong,
            icon = Icons.AutoMirrored.Outlined.HelpOutline
        )
    }
}
