package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.orders.impl.R

@Composable
internal fun statusLabel(key: CustomerOrderStatusKey): String = when (key) {
    CustomerOrderStatusKey.PLACED -> stringResource(R.string.customerorders_status_placed)
    CustomerOrderStatusKey.PICKING -> stringResource(R.string.customerorders_status_picking)
    CustomerOrderStatusKey.NEEDS_REVIEW -> stringResource(R.string.customerorders_status_needs_review)
    CustomerOrderStatusKey.READY_PICKUP -> stringResource(R.string.customerorders_status_ready_pickup)
    CustomerOrderStatusKey.READY_DELIVERY -> stringResource(R.string.customerorders_status_ready_delivery)
    CustomerOrderStatusKey.ISSUED -> stringResource(R.string.customerorders_status_issued)
    CustomerOrderStatusKey.IN_DELIVERY -> stringResource(R.string.customerorders_status_in_delivery)
    CustomerOrderStatusKey.DELIVERED -> stringResource(R.string.customerorders_status_delivered)
    CustomerOrderStatusKey.CANCELLED -> stringResource(R.string.customerorders_status_cancelled)
    CustomerOrderStatusKey.UNKNOWN -> stringResource(R.string.customerorders_status_unknown)
}

internal fun statusIcon(key: CustomerOrderStatusKey): ImageVector = when (key) {
    CustomerOrderStatusKey.PLACED -> Icons.AutoMirrored.Outlined.ReceiptLong
    CustomerOrderStatusKey.PICKING -> Icons.Outlined.Inventory2
    CustomerOrderStatusKey.NEEDS_REVIEW -> Icons.Outlined.WarningAmber
    CustomerOrderStatusKey.READY_PICKUP -> Icons.Outlined.ShoppingBag
    CustomerOrderStatusKey.READY_DELIVERY -> Icons.Outlined.TaskAlt
    CustomerOrderStatusKey.ISSUED -> Icons.Outlined.CheckCircle
    CustomerOrderStatusKey.IN_DELIVERY -> Icons.Outlined.LocalShipping
    CustomerOrderStatusKey.DELIVERED -> Icons.Outlined.CheckCircle
    CustomerOrderStatusKey.CANCELLED -> Icons.Outlined.Cancel
    CustomerOrderStatusKey.UNKNOWN -> Icons.Outlined.Info
}

@Composable
internal fun fulfillmentLabel(fulfillment: FulfillmentType): String = when (fulfillment) {
    FulfillmentType.PICKUP -> stringResource(R.string.customerorders_fulfillment_pickup)
    FulfillmentType.DELIVERY -> stringResource(R.string.customerorders_fulfillment_delivery)
}

@Composable
internal fun stageLabel(key: OrderStageKey): String = when (key) {
    OrderStageKey.PLACED -> stringResource(R.string.customerorders_stage_placed)
    OrderStageKey.PICKING -> stringResource(R.string.customerorders_stage_picking)
    OrderStageKey.READY -> stringResource(R.string.customerorders_stage_ready)
    OrderStageKey.IN_DELIVERY -> stringResource(R.string.customerorders_stage_in_delivery)
    OrderStageKey.DELIVERED -> stringResource(R.string.customerorders_stage_delivered)
    OrderStageKey.ISSUED -> stringResource(R.string.customerorders_stage_issued)
}

@Composable
internal fun OrderStatusBadge(
    statusKey: CustomerOrderStatusKey,
    tone: CustomerOrderTone,
    modifier: Modifier = Modifier
) {
    val colors = toneColorsFor(tone)
    Surface(
        modifier = modifier,
        color = colors.container,
        contentColor = colors.content,
        shape = MaterialTheme.shapes.extraSmall,
        border = BorderStroke(dimensionResource(DsR.dimen.ds_line), colors.border)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = dimensionResource(DsR.dimen.ds_item_gap),
                vertical = dimensionResource(DsR.dimen.ds_xs)
            ),
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = statusIcon(statusKey),
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(R.dimen.customerorders_icon_sm))
            )
            Text(
                text = statusLabel(statusKey),
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
internal fun OrderStateMessagePanel(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionTitle: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionTitle: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    tint: Color = palette.muted
) {
    Panel(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = dimensionResource(DsR.dimen.ds_panel_padding)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(dimensionResource(R.dimen.customerorders_icon_lg))
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted,
                textAlign = TextAlign.Center
            )
            if (actionTitle != null && onAction != null) {
                Action(
                    title = actionTitle,
                    onClick = onAction,
                    modifier = Modifier.padding(top = dimensionResource(DsR.dimen.ds_xs))
                )
            }
            if (secondaryActionTitle != null && onSecondaryAction != null) {
                OutlinedButton(
                    onClick = onSecondaryAction,
                    modifier = Modifier.heightIn(min = dimensionResource(DsR.dimen.ds_touch)),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.lineStrong)
                ) {
                    Text(
                        text = secondaryActionTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.ink
                    )
                }
            }
        }
    }
}
