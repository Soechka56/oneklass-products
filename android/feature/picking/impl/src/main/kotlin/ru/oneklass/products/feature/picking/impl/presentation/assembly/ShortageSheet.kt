package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.components.Quantity
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.picking.impl.R

@Composable
fun ShortageSheet(state: ShortageSheetUiState, onIntent: (ShortageSheetIntent) -> Unit, modifier: Modifier = Modifier) {
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val panelPadding = dimensionResource(DsR.dimen.ds_panel_padding)
    val spaceLg = dimensionResource(R.dimen.assembly_space_lg)
    val touchMin = dimensionResource(DsR.dimen.ds_touch)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val handleWidth = dimensionResource(R.dimen.assembly_sheet_handle_width)
    val handleHeight = dimensionResource(R.dimen.assembly_sheet_handle_height)

    val safeRequired = state.requiredQty.coerceAtLeast(0)
    val safeFact = state.factQty.coerceAtLeast(0)
    val shortageCount = (safeRequired - safeFact).coerceAtLeast(0)
    val isLocked = isShortageSheetLocked(state)
    val quantityMode = resolveQuantityEditMode(
        factQty = safeFact,
        requiredQty = safeRequired,
        stockAvailable = state.stockAvailable,
        isEditingLocked = isLocked
    )
    val saveEnabled = canSaveShortage(state)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .imePadding(),
        color = palette.surface,
        contentColor = palette.ink,
        shape = RoundedCornerShape(topStart = spaceLg, topEnd = spaceLg)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = itemGap, bottom = spaceXs),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(handleWidth)
                        .height(handleHeight)
                        .background(palette.lineStrong, RoundedCornerShape(handleHeight))
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = spaceLg, end = itemGap),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.assembly_shortage_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { onIntent(ShortageSheetIntent.Dismiss) },
                    modifier = Modifier.sizeIn(minWidth = touchMin, minHeight = touchMin)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.assembly_shortage_close),
                        tint = palette.ink
                    )
                }
            }
            HorizontalDivider(thickness = lineWidth, color = palette.line)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spaceLg, vertical = panelPadding),
                verticalArrangement = Arrangement.spacedBy(panelPadding)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(spaceXs)) {
                    Text(
                        text = state.productName,
                        style = MaterialTheme.typography.titleMedium
                    )
                    state.sku?.takeIf { it.isNotBlank() }?.let { sku ->
                        Hint(text = stringResource(R.string.assembly_line_sku, sku))
                    }
                }
                if (state.isAwaitingCustomerReview) {
                    NoticeBanner(
                        title = stringResource(R.string.assembly_task_review_waiting_title),
                        body = stringResource(R.string.assembly_shortage_review_locked_banner),
                        containerColor = palette.addBg,
                        contentColor = palette.addInk,
                        borderColor = palette.addBorder,
                        icon = Icons.Outlined.HourglassTop
                    )
                } else if (state.isSubmitting) {
                    NoticeBanner(
                        title = stringResource(R.string.assembly_shortage_saving),
                        body = stringResource(R.string.assembly_shortage_submitting_banner),
                        containerColor = palette.surfaceTint,
                        contentColor = palette.ink,
                        borderColor = palette.lineStrong,
                        icon = Icons.Outlined.Lock,
                        showProgress = true
                    )
                }
                PairRow(
                    label = stringResource(R.string.assembly_shortage_plan_label),
                    value = stringResource(R.string.assembly_shortage_units, safeRequired)
                )
                Column(verticalArrangement = Arrangement.spacedBy(itemGap)) {
                    Text(
                        text = stringResource(R.string.assembly_shortage_fact_label),
                        style = MaterialTheme.typography.titleSmall
                    )
                    ShortageQuantityControl(
                        factQty = safeFact,
                        requiredQty = safeRequired,
                        mode = quantityMode,
                        isSubmitting = state.isSubmitting,
                        onChange = { nextQty ->
                            val clamped = nextQty.coerceIn(0, safeRequired)
                            onIntent(ShortageSheetIntent.ChangeFactQuantity(state.lineId, clamped))
                        }
                    )
                    if (!isLocked && !state.stockAvailable) {
                        Hint(text = stringResource(R.string.assembly_shortage_out_of_stock_hint))
                    } else if (isLocked) {
                        Hint(text = stringResource(R.string.assembly_shortage_locked_note))
                    }
                }
                if (shortageCount > 0) {
                    ShortageReasonPicker(
                        shortageCount = shortageCount,
                        selectedReason = state.selectedReason,
                        enabled = !isLocked,
                        validationError = state.validationError,
                        onSelectReason = { reason ->
                            onIntent(ShortageSheetIntent.SelectReason(state.lineId, reason))
                        }
                    )
                }
                if (state.uncheckedOtherLinesCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(itemGap)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            modifier = Modifier.size(dimensionResource(DsR.dimen.ds_step_icon)),
                            tint = palette.muted
                        )
                        Hint(
                            text = stringResource(
                                R.string.assembly_shortage_unchecked_other,
                                state.uncheckedOtherLinesCount
                            )
                        )
                    }
                }
            }
            HorizontalDivider(thickness = lineWidth, color = palette.line)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spaceLg, vertical = panelPadding)
            ) {
                Action(
                    title = stringResource(
                        if (state.isSubmitting) {
                            R.string.assembly_shortage_saving
                        } else {
                            R.string.assembly_shortage_save
                        }
                    ),
                    onClick = { onIntent(ShortageSheetIntent.Confirm(state.lineId)) },
                    enabled = saveEnabled,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ShortageQuantityControl(
    factQty: Int,
    requiredQty: Int,
    mode: QuantityEditMode,
    isSubmitting: Boolean,
    onChange: (Int) -> Unit
) {
    val touchMin = dimensionResource(DsR.dimen.ds_touch)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val lockedDescription = stringResource(R.string.assembly_shortage_locked_note)
    when (mode) {
        QuantityEditMode.LOCKED -> if (factQty > 0) {
            Quantity(
                count = factQty,
                onChange = {},
                modifier = Modifier.fillMaxWidth(),
                available = false,
                enabled = false,
                pending = isSubmitting,
                pendingDescription = lockedDescription
            )
        } else {
            // Для factQty == 0 в сборке не используем текст «В корзину» / «Нет в наличии» из витрины.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = touchMin)
                    .background(palette.surfaceSoft, MaterialTheme.shapes.small)
                    .border(lineWidth, palette.lineStrong, MaterialTheme.shapes.small)
                    .semantics(mergeDescendants = true) { stateDescription = lockedDescription },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.assembly_shortage_units, 0),
                    style = StoreType.action,
                    color = palette.muted,
                    textAlign = TextAlign.Center
                )
            }
        }
        // Quantity при count == 0 и available == true показывает «В корзину», что неуместно в экране сборки.
        QuantityEditMode.EDITABLE -> if (factQty == 0 && requiredQty > 0) {
            OutlinedButton(
                onClick = { onChange(1) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = touchMin),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(lineWidth, palette.lineStrong),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = palette.surfaceTint,
                    contentColor = palette.ink
                )
            ) {
                Text(stringResource(R.string.assembly_shortage_add_one))
            }
        } else {
            Quantity(
                count = factQty,
                onChange = onChange,
                available = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        QuantityEditMode.DECREMENT_ONLY,
        QuantityEditMode.ADD_DISABLED_EMPTY
        -> Quantity(
            count = factQty,
            onChange = onChange,
            available = false,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ShortageReasonPicker(
    shortageCount: Int,
    selectedReason: ShortageReason?,
    enabled: Boolean,
    validationError: String?,
    onSelectReason: (ShortageReason) -> Unit
) {
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val touchMin = dimensionResource(DsR.dimen.ds_touch)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val emphasisWidth = dimensionResource(R.dimen.assembly_border_emphasis)
    val errorText = validationError
        ?: if (enabled && selectedReason == null) {
            stringResource(R.string.assembly_shortage_reason_required_error)
        } else {
            null
        }
    Column(verticalArrangement = Arrangement.spacedBy(itemGap)) {
        Text(
            text = stringResource(R.string.assembly_shortage_reason_title, shortageCount),
            style = MaterialTheme.typography.titleSmall
        )
        ShortageReason.entries.forEach { reason ->
            val selected = reason == selectedReason
            val borderColor = when {
                selected -> palette.primary
                !errorText.isNullOrBlank() -> palette.danger
                else -> palette.line
            }
            val bgColor = when {
                selected -> palette.primarySoft
                !enabled -> palette.surfaceSoft
                else -> palette.surface
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = touchMin)
                    .selectable(
                        selected = selected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelectReason(reason) }
                    ),
                shape = MaterialTheme.shapes.small,
                color = bgColor,
                border = BorderStroke(if (selected) emphasisWidth else lineWidth, borderColor)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = itemGap, vertical = spaceXs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(itemGap)
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = null,
                        enabled = enabled,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = palette.primary,
                            unselectedColor = palette.muted,
                            disabledSelectedColor = palette.muted,
                            disabledUnselectedColor = palette.lineStrong
                        )
                    )
                    Text(
                        text = shortageReasonLabel(reason),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.ink
                    )
                }
            }
        }
        if (!errorText.isNullOrBlank()) {
            Row(
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spaceXs)
            ) {
                Icon(
                    imageVector = if (validationError != null) {
                        Icons.Outlined.ErrorOutline
                    } else {
                        Icons.Outlined.WarningAmber
                    },
                    contentDescription = null,
                    modifier = Modifier.size(dimensionResource(DsR.dimen.ds_step_icon)),
                    tint = palette.danger
                )
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.danger
                )
            }
        }
    }
}
