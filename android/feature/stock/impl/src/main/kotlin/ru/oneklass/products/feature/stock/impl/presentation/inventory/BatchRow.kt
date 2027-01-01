package ru.oneklass.products.feature.stock.impl.presentation.inventory

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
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
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R as DesignSystemR
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.stock.impl.R

private const val PREVIEW_LARGE_QUANTITY = 1250
private const val PREVIEW_SMALL_QUANTITY = 4

private data class ExpiryStatusVisual(
    val label: String,
    val background: Color,
    val border: Color,
    val textColor: Color,
    val icon: ImageVector,
    val iconTint: Color
)

private data class BatchContainerStyle(val background: Color, val border: Color, val borderIsThick: Boolean)

@Composable
internal fun BatchRow(
    batch: StockBatchItem,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    selectionAllowed: Boolean = false
) {
    val canClick = isBatchSelectable(batch = batch, selectionAllowed = selectionAllowed)
    val style = batchContainerStyle(batch.expiryStatus, isSelected && canClick)
    val borderWidth = dimensionResource(
        if (style.borderIsThick) DesignSystemR.dimen.ds_thin else DesignSystemR.dimen.ds_line
    )
    val shape = MaterialTheme.shapes.small
    val disabledDescription = stringResource(R.string.inventory_batch_select_disabled_cd)
    val interactionModifier = if (canClick) {
        Modifier
            .clip(shape)
            .selectable(
                selected = isSelected,
                role = Role.RadioButton,
                onClick = { onSelect(batch.batchId) }
            )
    } else {
        Modifier.semantics {
            disabled()
            contentDescription = disabledDescription
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = dimensionResource(DesignSystemR.dimen.ds_touch))
            .then(interactionModifier),
        shape = shape,
        color = style.background,
        border = BorderStroke(borderWidth, style.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(dimensionResource(DesignSystemR.dimen.ds_panel_padding)),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignSystemR.dimen.ds_item_gap))
        ) {
            BatchHeaderRow(batch = batch)
            BatchBadgesRow(
                batch = batch,
                showSelected = isSelected && canClick,
                showLockIcon = !canClick && selectionAllowed
            )
        }
    }
}

@Composable
private fun BatchHeaderRow(batch: StockBatchItem) {
    val batchTitle = batch.batchNumber?.takeIf { it.isNotBlank() }?.let { number ->
        stringResource(R.string.inventory_batch_number_format, number)
    } ?: stringResource(R.string.inventory_batch_number_missing)
    val expiryText = batch.expiryDateLabel?.takeIf { it.isNotBlank() }?.let { label ->
        stringResource(R.string.inventory_batch_expiry_format, label)
    } ?: stringResource(R.string.inventory_batch_expiry_missing)
    val qtyColor = when (batch.quantity) {
        is StockQuantity.Exact -> if (batch.quantity.value == 0) palette.danger else palette.ink
        StockQuantity.Unknown -> palette.muted
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignSystemR.dimen.ds_item_gap))
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignSystemR.dimen.ds_xs))
        ) {
            Text(text = batchTitle, style = MaterialTheme.typography.titleSmall, color = palette.ink)
            Text(text = expiryText, style = MaterialTheme.typography.bodySmall, color = palette.muted)
        }
        Text(
            text = formatStockQuantityText(batch.quantity, batch.unit),
            style = MaterialTheme.typography.titleSmall,
            color = qtyColor
        )
    }
}

@Composable
private fun BatchBadgesRow(batch: StockBatchItem, showSelected: Boolean, showLockIcon: Boolean) {
    val statusVisual = expiryStatusVisual(batch.expiryStatus)
    val blockedText = batchBlockedText(batch)
    val gap = dimensionResource(DesignSystemR.dimen.ds_badge)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        InventoryToneBadge(
            label = statusVisual.label,
            background = statusVisual.background,
            border = statusVisual.border,
            contentColor = statusVisual.textColor,
            icon = statusVisual.icon,
            iconTint = statusVisual.iconTint
        )
        if (showSelected) {
            InventoryToneBadge(
                label = stringResource(R.string.inventory_batch_selected_label),
                background = palette.primary,
                border = palette.primary,
                contentColor = palette.primaryInk
            )
        }
        if (blockedText != null) {
            InventoryToneBadge(
                label = blockedText,
                background = palette.surfaceSoft,
                border = palette.lineStrong,
                contentColor = palette.ink,
                icon = Icons.Outlined.Lock,
                iconTint = palette.muted
            )
        } else if (showLockIcon) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(DesignSystemR.dimen.ds_step_icon)),
                tint = palette.muted
            )
        }
    }
}

@Composable
private fun batchContainerStyle(status: BatchExpiryStatus, selectedAndClickable: Boolean): BatchContainerStyle {
    val background = when {
        status == BatchExpiryStatus.EXPIRED -> palette.dangerBg
        selectedAndClickable -> palette.primarySoft
        else -> palette.surface
    }
    val border = when {
        selectedAndClickable -> palette.primary
        status == BatchExpiryStatus.EXPIRED -> palette.danger
        status == BatchExpiryStatus.EXPIRES_TODAY -> palette.addBorder
        else -> palette.line
    }
    return BatchContainerStyle(background = background, border = border, borderIsThick = selectedAndClickable)
}

@Composable
private fun batchBlockedText(batch: StockBatchItem): String? {
    val unavailableReason = batch.unavailableReason?.takeIf { it.isNotBlank() }
    return when {
        batch.expiryStatus == BatchExpiryStatus.EXPIRED -> stringResource(R.string.inventory_batch_expired_blocked)
        unavailableReason != null -> unavailableReason
        !batch.isSelectable -> stringResource(R.string.inventory_batch_blocked_label)
        else -> null
    }
}

@Composable
private fun expiryStatusVisual(status: BatchExpiryStatus): ExpiryStatusVisual = when (status) {
    // В StoreColors нет токенов success/warning: различаем статусы темой, иконкой и текстом.
    BatchExpiryStatus.VALID -> ExpiryStatusVisual(
        label = stringResource(R.string.inventory_batch_status_valid),
        background = palette.surfaceTint,
        border = palette.lineStrong,
        textColor = palette.ink,
        icon = Icons.Outlined.CheckCircle,
        iconTint = palette.ink
    )
    BatchExpiryStatus.EXPIRES_TODAY -> ExpiryStatusVisual(
        label = stringResource(R.string.inventory_batch_status_expires_today),
        background = palette.addBg,
        border = palette.addBorder,
        textColor = palette.addInk,
        icon = Icons.Outlined.Schedule,
        iconTint = palette.addInk
    )
    BatchExpiryStatus.EXPIRED -> ExpiryStatusVisual(
        label = stringResource(R.string.inventory_batch_status_expired),
        background = palette.dangerBg,
        border = palette.danger,
        textColor = palette.danger,
        icon = Icons.Outlined.Block,
        iconTint = palette.danger
    )
    BatchExpiryStatus.UNKNOWN -> ExpiryStatusVisual(
        label = stringResource(R.string.inventory_batch_status_unknown),
        background = palette.surfaceSoft,
        border = palette.line,
        textColor = palette.ink,
        icon = Icons.AutoMirrored.Outlined.HelpOutline,
        iconTint = palette.muted
    )
}

@Composable
private fun BatchRowPreviewContent(longText: Boolean = false) {
    val gap = dimensionResource(DesignSystemR.dimen.ds_item_gap)
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.padding(dimensionResource(DesignSystemR.dimen.ds_screen_padding)),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            BatchRow(
                batch = StockBatchItem(
                    batchId = "batch-valid",
                    batchNumber = if (longText) "SKU-MILK-FARM-2027-0001234567890-LOT-A" else "MLK-001-А",
                    quantity = StockQuantity.Exact(value = PREVIEW_LARGE_QUANTITY),
                    unit = "шт.",
                    expiryDateLabel = "15.01.2027",
                    expiryStatus = BatchExpiryStatus.VALID,
                    isSelectable = true
                ),
                onSelect = {},
                isSelected = true,
                selectionAllowed = true
            )
            BatchRow(
                batch = StockBatchItem(
                    batchId = "batch-today",
                    batchNumber = "MLK-001-Б",
                    quantity = StockQuantity.Exact(value = PREVIEW_SMALL_QUANTITY),
                    unit = "шт.",
                    expiryDateLabel = "01.01.2027",
                    expiryStatus = BatchExpiryStatus.EXPIRES_TODAY,
                    isSelectable = true
                ),
                onSelect = {},
                selectionAllowed = true
            )
            BatchRow(
                batch = StockBatchItem(
                    batchId = "batch-expired",
                    batchNumber = "MLK-001-В",
                    quantity = StockQuantity.Exact(0),
                    unit = "шт.",
                    expiryDateLabel = "25.12.2026",
                    expiryStatus = BatchExpiryStatus.EXPIRED,
                    isSelectable = false
                ),
                onSelect = {},
                selectionAllowed = true
            )
            BatchRow(
                batch = StockBatchItem(
                    batchId = "batch-unknown",
                    batchNumber = null,
                    quantity = StockQuantity.Unknown,
                    unit = null,
                    expiryDateLabel = null,
                    expiryStatus = BatchExpiryStatus.UNKNOWN,
                    isSelectable = false,
                    unavailableReason = if (longText) {
                        "Требуется проверка срока годности перед допуском к сборке"
                    } else {
                        null
                    }
                ),
                onSelect = {},
                selectionAllowed = true
            )
        }
    }
}

@Preview(name = "BatchRow Light", widthDp = 390)
@Composable
private fun BatchRowLightPreview() {
    OneKlassTheme(dark = false) {
        BatchRowPreviewContent()
    }
}

@Preview(name = "BatchRow Dark", widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun BatchRowDarkPreview() {
    OneKlassTheme(dark = true) {
        BatchRowPreviewContent()
    }
}

@Preview(name = "BatchRow Long Text", widthDp = 320, fontScale = 1.5f)
@Composable
private fun BatchRowLongTextPreview() {
    OneKlassTheme(dark = false) {
        BatchRowPreviewContent(longText = true)
    }
}
