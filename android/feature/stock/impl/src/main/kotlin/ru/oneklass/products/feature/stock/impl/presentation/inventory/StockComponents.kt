package ru.oneklass.products.feature.stock.impl.presentation.inventory

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import ru.oneklass.products.core.designsystem.R as DesignSystemR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.stock.impl.R

@Composable
internal fun InventoryToneBadge(
    label: String,
    background: Color,
    border: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = contentColor
) {
    val lineWidth = dimensionResource(DesignSystemR.dimen.ds_line)
    val badgeH = dimensionResource(DesignSystemR.dimen.ds_badge_padding_h)
    val badgeV = dimensionResource(DesignSystemR.dimen.ds_badge_padding_v)
    val gap = dimensionResource(DesignSystemR.dimen.ds_xs)
    val shape = RoundedCornerShape(dimensionResource(DesignSystemR.dimen.ds_badge_radius))
    Row(
        modifier = modifier
            .background(background, shape)
            .border(lineWidth, border, shape)
            .padding(horizontal = badgeH, vertical = badgeV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(DesignSystemR.dimen.ds_step_icon)),
                tint = iconTint
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor
        )
    }
}

@Composable
internal fun InventoryStaleBanner(freshness: StockFreshness.Stale, modifier: Modifier = Modifier) {
    val lineWidth = dimensionResource(DesignSystemR.dimen.ds_line)
    val padding = dimensionResource(DesignSystemR.dimen.ds_panel_padding)
    val itemGap = dimensionResource(DesignSystemR.dimen.ds_item_gap)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = palette.addBg,
        border = BorderStroke(lineWidth, palette.addBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Icon(
                imageVector = Icons.Outlined.Update,
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(DesignSystemR.dimen.ds_nav_icon)),
                tint = palette.addInk
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignSystemR.dimen.ds_xs))
            ) {
                Text(
                    text = stringResource(R.string.inventory_stale_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.addInk
                )
                val updatedLabel = freshness.updatedAtLabel?.takeIf { it.isNotBlank() }
                if (updatedLabel != null) {
                    Text(
                        text = stringResource(R.string.inventory_stale_updated_at, updatedLabel),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.addInk
                    )
                }
                Text(
                    text = freshness.reason?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.inventory_stale_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.addInk
                )
            }
        }
    }
}

@Composable
internal fun InventoryStockBadges(
    quantity: StockQuantity,
    unit: String?,
    freshness: StockFreshness,
    isStoreUnavailable: Boolean,
    modifier: Modifier = Modifier
) {
    val gap = dimensionResource(DesignSystemR.dimen.ds_compact_gap)
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        if (isStoreUnavailable) {
            InventoryToneBadge(
                label = stringResource(R.string.inventory_position_unavailable_badge),
                background = palette.dangerBg,
                border = palette.danger,
                contentColor = palette.danger,
                icon = Icons.Outlined.ErrorOutline
            )
        } else {
            when (quantity) {
                StockQuantity.Unknown -> InventoryToneBadge(
                    label = stringResource(R.string.inventory_quantity_unknown),
                    background = palette.surfaceSoft,
                    border = palette.line,
                    contentColor = palette.ink,
                    icon = Icons.AutoMirrored.Outlined.HelpOutline,
                    iconTint = palette.muted
                )
                is StockQuantity.Exact -> {
                    val valueText = formatQuantityWithUnit(quantity, unit)
                    if (quantity.value == 0) {
                        InventoryToneBadge(
                            label = "$valueText · ${stringResource(R.string.inventory_quantity_zero_label)}",
                            background = palette.dangerBg,
                            border = palette.danger,
                            contentColor = palette.danger,
                            icon = Icons.Outlined.RemoveCircleOutline
                        )
                    } else {
                        InventoryToneBadge(
                            label = valueText,
                            background = palette.surfaceTint,
                            border = palette.lineStrong,
                            contentColor = palette.ink
                        )
                    }
                }
            }
        }
        if (freshness is StockFreshness.Stale) {
            InventoryToneBadge(
                label = stringResource(R.string.inventory_details_stale_value),
                background = palette.addBg,
                border = palette.addBorder,
                contentColor = palette.addInk,
                icon = Icons.Outlined.Update
            )
        }
    }
}

@Composable
internal fun InventoryPhotoPlaceholder(
    thumbnailUrl: String?,
    contentDescription: String?,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val lineWidth = dimensionResource(DesignSystemR.dimen.ds_line)
    val corner = dimensionResource(DesignSystemR.dimen.ds_small_radius)
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(palette.surfaceSoft, shape)
            .border(lineWidth, palette.line, shape),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignSystemR.dimen.ds_thin)),
            modifier = Modifier.padding(dimensionResource(DesignSystemR.dimen.ds_xs))
        ) {
            Icon(
                imageVector = Icons.Outlined.ImageNotSupported,
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(DesignSystemR.dimen.ds_nav_icon)),
                tint = palette.muted
            )
            Text(
                text = stringResource(R.string.inventory_photo_missing),
                style = StoreType.tag,
                color = palette.muted,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
        }
        if (!thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = thumbnailUrl,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

@Composable
internal fun InventoryStatePanel(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val iconContainerSize = dimensionResource(DesignSystemR.dimen.ds_touch)
    val iconSize = dimensionResource(R.dimen.inventory_icon_lg)
    val itemGap = dimensionResource(DesignSystemR.dimen.ds_item_gap)
    Panel(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = itemGap),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Box(
                modifier = Modifier
                    .size(iconContainerSize)
                    .background(
                        color = if (isError) palette.dangerBg else palette.surfaceSoft,
                        shape = MaterialTheme.shapes.small
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                    tint = if (isError) palette.danger else palette.muted
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isError) palette.danger else palette.ink,
                textAlign = TextAlign.Center
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Action(
                    title = actionLabel,
                    onClick = onAction
                )
            }
        }
    }
}

@Composable
internal fun InventoryLoadingPanel(title: String, modifier: Modifier = Modifier) {
    Panel(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = dimensionResource(DesignSystemR.dimen.ds_item_gap)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignSystemR.dimen.ds_panel_padding))
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(dimensionResource(R.dimen.inventory_icon_lg)),
                color = palette.primary,
                strokeWidth = dimensionResource(DesignSystemR.dimen.ds_progress_stroke)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.ink,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
internal fun formatStockQuantityText(quantity: StockQuantity, unit: String?): String = when (quantity) {
    StockQuantity.Unknown -> stringResource(R.string.inventory_quantity_unknown)
    is StockQuantity.Exact -> formatQuantityWithUnit(quantity, unit)
}

@Composable
private fun formatQuantityWithUnit(quantity: StockQuantity.Exact, unit: String?): String {
    val number = formatQuantityNumber(quantity.value)
    val cleanUnit = unit?.trim().orEmpty()
    return if (cleanUnit.isNotEmpty()) {
        stringResource(R.string.inventory_quantity_with_unit, number, cleanUnit)
    } else {
        number
    }
}
