package ru.oneklass.products.feature.cart.impl.presentation.checkout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.components.StoreBadge
import ru.oneklass.products.core.designsystem.components.StoreBadgeTone
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.cart.impl.R

@Composable
internal fun CheckoutStatusBanner(
    title: String,
    tone: CheckoutBannerTone,
    modifier: Modifier = Modifier,
    body: String? = null,
    showProgress: Boolean = false,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null
) {
    val colors = palette
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val padding = dimensionResource(DsR.dimen.ds_panel_padding)
    val gap = dimensionResource(DsR.dimen.ds_item_gap)
    val iconSize = dimensionResource(DsR.dimen.ds_nav_icon)
    // В StoreColors нет отдельных токенов success/warning/info, поэтому используем близкие токены темы.
    val (bg, border, ink) = when (tone) {
        CheckoutBannerTone.INFO -> Triple(colors.surfaceTint, colors.lineStrong, colors.ink)
        CheckoutBannerTone.WARNING -> Triple(colors.addBg, colors.addBorder, colors.addInk)
        CheckoutBannerTone.ERROR -> Triple(colors.dangerBg, colors.danger, colors.danger)
        CheckoutBannerTone.SUCCESS -> Triple(colors.surfaceSoft, colors.lineStrong, colors.ink)
    }
    val icon = when (tone) {
        CheckoutBannerTone.INFO -> Icons.Outlined.Info
        CheckoutBannerTone.WARNING -> Icons.Outlined.WarningAmber
        CheckoutBannerTone.ERROR -> Icons.Outlined.ErrorOutline
        CheckoutBannerTone.SUCCESS -> Icons.Outlined.CheckCircle
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = bg,
        contentColor = ink,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(lineWidth, border)
    ) {
        Column(
            modifier = Modifier.padding(padding),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                if (showProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                        strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke),
                        color = ink
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(iconSize),
                        tint = ink
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = ink
                )
            }
            if (!body.isNullOrBlank()) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ink
                )
            }
            if (actionLabel != null && onAction != null) {
                Action(
                    title = actionLabel,
                    onClick = {
                        if (actionEnabled) onAction()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = actionEnabled
                )
            }
        }
    }
}

@Composable
internal fun CheckoutFulfillmentSelector(
    selected: FulfillmentType,
    enabled: Boolean,
    onSelect: (FulfillmentType) -> Unit,
    modifier: Modifier = Modifier
) {
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)
    val outerCorner = dimensionResource(DsR.dimen.ds_small_radius)
    val innerCorner = dimensionResource(DsR.dimen.ds_control_corner)
    val inset = dimensionResource(DsR.dimen.ds_xs)
    val options = listOf(
        FulfillmentType.PICKUP to stringResource(R.string.checkout_fulfillment_pickup),
        FulfillmentType.DELIVERY to stringResource(R.string.checkout_fulfillment_delivery)
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.surfaceSoft, RoundedCornerShape(outerCorner))
            .padding(inset)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(inset)
    ) {
        options.forEach { (type, label) ->
            val isSelected = type == selected
            val bg = if (isSelected) palette.surface else palette.surfaceSoft
            val textColor = if (enabled && isSelected) palette.ink else palette.muted
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = touchTarget)
                    .clip(RoundedCornerShape(innerCorner))
                    .background(bg)
                    .selectable(
                        selected = isSelected,
                        enabled = enabled,
                        role = Role.Tab,
                        onClick = {
                            if (enabled && !isSelected) onSelect(type)
                        }
                    )
                    .padding(horizontal = dimensionResource(DsR.dimen.ds_item_gap)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = StoreType.name,
                    color = textColor,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
internal fun CheckoutLineRow(item: CheckoutLineItem, modifier: Modifier = Modifier) {
    val smallGap = dimensionResource(DsR.dimen.ds_compact_gap)
    val valueText = if (item.totalPrice != null) {
        stringResource(
            R.string.checkout_line_qty_and_price,
            item.quantity,
            MoneyFormatter.formatPlain(item.totalPrice)
        )
    } else {
        stringResource(R.string.checkout_line_qty_only, item.quantity)
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(smallGap)
    ) {
        PairRow(label = item.title, value = valueText)
        if (!item.variantName.isNullOrBlank()) {
            Hint(text = item.variantName)
        }
        if (item.isUnavailable || item.availabilityChanged || item.priceChanged) {
            Row(horizontalArrangement = Arrangement.spacedBy(smallGap)) {
                if (item.isUnavailable) {
                    StoreBadge(
                        text = stringResource(R.string.checkout_line_unavailable),
                        tone = StoreBadgeTone.Primary
                    )
                } else if (item.availabilityChanged) {
                    StoreBadge(
                        text = stringResource(R.string.checkout_line_availability_changed),
                        tone = StoreBadgeTone.Primary
                    )
                }
                if (item.priceChanged) {
                    StoreBadge(
                        text = stringResource(R.string.checkout_line_price_changed),
                        tone = StoreBadgeTone.Accent
                    )
                }
            }
        }
        if (item.availabilityChanged && !item.isUnavailable) {
            val detail = when {
                item.adjustedFromQuantity != null -> stringResource(
                    R.string.checkout_line_quantity_adjusted,
                    item.adjustedFromQuantity,
                    item.quantity
                )
                item.availableQuantity != null -> stringResource(
                    R.string.checkout_line_insufficient_stock,
                    item.availableQuantity
                )
                else -> stringResource(R.string.checkout_line_insufficient_stock_unknown)
            }
            Hint(text = detail)
        }
    }
}

@Composable
internal fun CheckoutSummaryPanel(
    fulfillment: FulfillmentType,
    itemCount: Int,
    summary: CheckoutSummary,
    modifier: Modifier = Modifier
) {
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val missing = stringResource(R.string.checkout_summary_missing)
    val countLabel = pluralStringResource(R.plurals.checkout_items_count, itemCount, itemCount)
    val discount = summary.discount
    Panel(modifier = modifier) {
        GroupTitle(text = stringResource(R.string.checkout_summary_title))
        PairRow(
            label = stringResource(R.string.checkout_summary_items_label, countLabel),
            value = summary.subtotal?.let(MoneyFormatter::formatPlain) ?: missing
        )
        if (discount != null && discount.minorUnits != 0L) {
            val formattedDiscount = if (discount.minorUnits > 0L) {
                "−${MoneyFormatter.formatPlain(discount)}"
            } else {
                MoneyFormatter.formatPlain(discount)
            }
            PairRow(
                label = stringResource(R.string.checkout_summary_discount),
                value = formattedDiscount
            )
        }
        if (fulfillment == FulfillmentType.DELIVERY) {
            val deliveryValue = summary.deliveryPrice?.let(MoneyFormatter::formatPlain)
                ?: stringResource(R.string.checkout_summary_delivery_pending)
            PairRow(
                label = stringResource(R.string.checkout_summary_delivery),
                value = deliveryValue
            )
        }
        HorizontalDivider(thickness = lineWidth, color = palette.line)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.checkout_summary_total),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = summary.total?.let(MoneyFormatter::formatPlain) ?: missing,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.End
            )
        }
        Hint(text = stringResource(R.string.checkout_summary_note))
    }
}
