package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import java.util.Locale
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.components.StoreBadge
import ru.oneklass.products.core.designsystem.components.StoreBadgeTone
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.orders.api.domain.model.DeliveryStatusSource
import ru.oneklass.products.feature.orders.impl.R

@Composable
internal fun OrderMetadataPanel(content: OrderDetailsDisplayContent) {
    val facts = buildOrderFactRows(content)
    Panel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
        ) {
            Icon(
                imageVector = Icons.Outlined.Place,
                contentDescription = null,
                tint = palette.primary,
                modifier = Modifier.size(dimensionResource(DsR.dimen.ds_nav_icon))
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_thin))
            ) {
                Text(
                    text = fulfillmentLabel(content.fulfillment),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink
                )
                content.placeLabel?.let { place ->
                    Text(
                        text = place,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.muted
                    )
                }
            }
        }
        if (facts.isNotEmpty()) {
            HorizontalDivider(
                thickness = dimensionResource(DsR.dimen.ds_line),
                color = palette.line
            )
            facts.forEach { (label, value) ->
                PairRow(label = label, value = value)
            }
        }
    }
}

@Composable
private fun buildOrderFactRows(content: OrderDetailsDisplayContent): List<Pair<String, String>> = buildList {
    // Оплата и сборка выводятся отдельными фактами и не подменяют готовность заказа к выдаче или передаче.
    content.paymentStatusLabel?.let {
        add(stringResource(R.string.customerorders_facts_payment) to it)
    }
    content.assemblyStatusLabel?.let {
        add(stringResource(R.string.customerorders_facts_assembly) to it)
    }
    content.slotLabel?.let {
        add(stringResource(R.string.customerorders_facts_slot) to it)
    }
    content.recipientLabel?.let {
        add(stringResource(R.string.customerorders_facts_recipient) to it)
    }
    if (content.leaveAtDoor) {
        add(
            stringResource(R.string.customerorders_facts_handover) to
                stringResource(R.string.customerorders_facts_leave_at_door)
        )
    }
    content.comment?.let {
        add(stringResource(R.string.customerorders_facts_comment) to it)
    }
    if (content.deliveryPartner == null) {
        content.partnerLabel?.let { partner ->
            val partnerValue = if (content.partnerIsDemo) {
                stringResource(R.string.customerorders_facts_partner_demo, partner)
            } else {
                partner
            }
            add(stringResource(R.string.customerorders_facts_partner) to partnerValue)
        }
        if (content.trackingNumbers.isNotEmpty()) {
            add(stringResource(R.string.customerorders_facts_tracking) to content.trackingNumbers.joinToString(", "))
        }
    }
}

@Composable
internal fun OrderDeliveryPartnerPanel(partner: OrderDeliveryPartnerUi, partnerIsDemo: Boolean) {
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    Panel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
        ) {
            Icon(
                imageVector = Icons.Outlined.LocalShipping,
                contentDescription = null,
                tint = palette.primary,
                modifier = Modifier.size(dimensionResource(DsR.dimen.ds_nav_icon))
            )
            Text(
                text = stringResource(R.string.customerorders_delivery_partner_title),
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink
            )
        }
        partner.partnerName?.let { name ->
            val value = if (partnerIsDemo) {
                stringResource(R.string.customerorders_facts_partner_demo, name)
            } else {
                name
            }
            PairRow(
                label = stringResource(R.string.customerorders_delivery_method_label),
                value = value
            )
        }
        partner.claimId?.let { claimId ->
            PairRow(
                label = stringResource(R.string.customerorders_delivery_claim_id_label),
                value = claimId
            )
        }
        if (partner.confirmedStatuses.isNotEmpty()) {
            val formattedStatuses = partner.confirmedStatuses.map { formatConfirmedFulfillmentStatus(it) }
            PairRow(
                label = stringResource(R.string.customerorders_delivery_confirmed_status_label),
                value = formattedStatuses.joinToString(", ")
            )
        }
        if (partner.trackingNumbers.isNotEmpty()) {
            PairRow(
                label = stringResource(R.string.customerorders_facts_tracking),
                value = partner.trackingNumbers.joinToString(", ")
            )
        }
        HorizontalDivider(thickness = lineWidth, color = palette.line)
        val sourceRes = when (partner.statusSource) {
            DeliveryStatusSource.SALEOR_FULFILLMENT -> R.string.customerorders_delivery_source_saleor
            DeliveryStatusSource.B2B_PARTNER_CONFIRMED -> R.string.customerorders_delivery_source_b2b
            DeliveryStatusSource.NONE -> R.string.customerorders_delivery_source_none
        }
        Hint(text = stringResource(sourceRes))
    }
}

@Composable
private fun formatConfirmedFulfillmentStatus(rawStatus: String): String =
    when (rawStatus.trim().uppercase(Locale.ROOT)) {
        "FULFILLED" -> stringResource(R.string.customerorders_fulfillment_status_fulfilled)
        "WAITING_FOR_APPROVAL" -> stringResource(R.string.customerorders_fulfillment_status_waiting_approval)
        "CANCELED" -> stringResource(R.string.customerorders_fulfillment_status_canceled)
        "REFUNDED" -> stringResource(R.string.customerorders_fulfillment_status_refunded)
        "RETURNED" -> stringResource(R.string.customerorders_fulfillment_status_returned)
        else -> rawStatus
    }

@Composable
internal fun OrderContentsPanel(content: OrderDetailsDisplayContent) {
    Panel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.customerorders_contents_title),
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink
            )
            if (content.lines.isNotEmpty()) {
                Hint(
                    text = pluralStringResource(
                        R.plurals.customerorders_line_count_full,
                        content.lines.size,
                        content.lines.size
                    )
                )
            }
        }
        if (content.lines.isEmpty()) {
            Hint(text = stringResource(R.string.customerorders_contents_empty))
        } else {
            content.lines.forEachIndexed { index, line ->
                if (index > 0) {
                    HorizontalDivider(
                        thickness = dimensionResource(DsR.dimen.ds_line),
                        color = palette.line
                    )
                }
                OrderLineItemRow(line = line, showPickedProgress = content.showPickedProgress)
            }
        }
        OrderTotalsBreakdown(content = content)
    }
}

@Composable
private fun OrderTotalsBreakdown(content: OrderDetailsDisplayContent) {
    val hasBreakdown = content.subtotalFormatted != null ||
        content.shippingPriceFormatted != null ||
        content.promo != null ||
        content.discountFormatted != null
    if (hasBreakdown) {
        HorizontalDivider(
            thickness = dimensionResource(DsR.dimen.ds_line),
            color = palette.line
        )
    }
    content.subtotalFormatted?.let { subtotal ->
        PairRow(
            label = stringResource(R.string.customerorders_subtotal_label),
            value = subtotal
        )
    }
    content.shippingPriceFormatted?.let { shipping ->
        PairRow(
            label = stringResource(R.string.customerorders_shipping_price_label),
            value = shipping
        )
    }
    content.promo?.let { promo ->
        val label = promo.description?.trim()?.takeIf { it.isNotEmpty() }?.let { desc ->
            stringResource(R.string.customerorders_promo_label_detail, promo.code, desc)
        } ?: stringResource(R.string.customerorders_promo_label, promo.code)
        val discountAmount = if (promo.discount.minorUnits > 0L) -promo.discount else promo.discount
        PairRow(
            label = label,
            value = formatOrderMoney(discountAmount)
        )
    } ?: content.discountFormatted?.let { discount ->
        PairRow(
            label = stringResource(R.string.customerorders_discount_label),
            value = discount
        )
    }
    HorizontalDivider(
        thickness = dimensionResource(DsR.dimen.ds_line),
        color = palette.lineStrong
    )
    PairRow(
        label = stringResource(R.string.customerorders_total_label),
        value = content.totalFormatted
    )
}

@Composable
private fun OrderLineItemRow(line: OrderLineUi, showPickedProgress: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap)),
        verticalAlignment = Alignment.Top
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_thin))
        ) {
            Text(
                text = line.title,
                style = MaterialTheme.typography.titleSmall,
                color = palette.ink
            )
            if (line.isFinalPrice) {
                StoreBadge(
                    text = stringResource(R.string.customerorders_final_price_badge),
                    tone = StoreBadgeTone.Primary
                )
            }
            val unitPriceText = line.unitPrice?.let { formatOrderMoney(it) }
            val orderedText = if (unitPriceText != null) {
                stringResource(R.string.customerorders_line_ordered, line.orderedQuantity, unitPriceText)
            } else {
                val unit = line.unitLabel?.trim()?.takeIf { it.isNotEmpty() }
                if (unit != null) {
                    stringResource(R.string.customerorders_line_ordered_qty_unit, line.orderedQuantity, unit)
                } else {
                    stringResource(R.string.customerorders_line_ordered_qty, line.orderedQuantity)
                }
            }
            val pickedSuffix = if (showPickedProgress && line.pickedQuantity != null) {
                stringResource(R.string.customerorders_line_picked_suffix, line.pickedQuantity)
            } else {
                ""
            }
            Hint(text = orderedText + pickedSuffix)
            if (line.originalUnitPrice != null && line.unitPrice != null && line.originalUnitPrice != line.unitPrice) {
                Text(
                    text = formatOrderMoney(line.originalUnitPrice),
                    style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.LineThrough),
                    color = palette.muted
                )
            }
        }
        line.lineTotal?.let { total ->
            Text(
                text = formatOrderMoney(total),
                style = MaterialTheme.typography.titleSmall,
                color = palette.ink
            )
        }
    }
}

@Composable
internal fun OrderStatusHistoryPanel(entries: List<OrderStatusHistoryEntryUi>) {
    Panel {
        Text(
            text = stringResource(R.string.customerorders_status_history_title),
            style = MaterialTheme.typography.titleMedium,
            color = palette.ink
        )
        entries.forEachIndexed { index, entry ->
            if (index > 0) {
                HorizontalDivider(
                    thickness = dimensionResource(DsR.dimen.ds_line),
                    color = palette.line
                )
            }
            val timestamp = entry.timestampLabel?.trim()?.takeIf { it.isNotEmpty() }
            if (timestamp != null) {
                PairRow(
                    label = entry.label,
                    value = timestamp
                )
            } else {
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.muted
                )
            }
        }
    }
}
