package ru.oneklass.products.feature.cart.impl.presentation.basket

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.cart.impl.R

private const val HANDLE_CORNER_PERCENT = 50

@Composable
internal fun CartChangesSheet(
    state: CartChangesUiState,
    onIntent: (CartIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val sheetHorizontalPadding = dimensionResource(R.dimen.basket_space_lg)
    val sheetCorner = dimensionResource(R.dimen.basket_sheet_corner)
    val sheetShape = RoundedCornerShape(topStart = sheetCorner, topEnd = sheetCorner)
    val itemGap = dimensionResource(DesignR.dimen.ds_item_gap)
    val canToggleConsent = canInvokeChangesConsent(state)
    val canSubmit = canSubmitChanges(state)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = sheetShape,
        color = palette.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = sheetHorizontalPadding,
                    top = dimensionResource(R.dimen.basket_sheet_padding_top),
                    end = sheetHorizontalPadding,
                    bottom = dimensionResource(R.dimen.basket_sheet_padding_bottom)
                ),
            verticalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(dimensionResource(R.dimen.basket_sheet_handle_width))
                    .height(dimensionResource(R.dimen.basket_sheet_handle_height))
                    .clip(RoundedCornerShape(percent = HANDLE_CORNER_PERCENT))
                    .background(palette.lineStrong)
            )

            GroupTitle(text = stringResource(R.string.basket_changes_title))
            Hint(text = stringResource(R.string.basket_changes_subtitle))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(itemGap)
            ) {
                state.items.forEach { item ->
                    CartChangeLineCard(item = item)
                }

                CartChangesTotalsBlock(state = state)

                if (state.isConsentInvalidated) {
                    ChangesNoticeBox(
                        text = stringResource(R.string.basket_changes_consent_invalidated),
                        isError = false
                    )
                }

                if (state.hasBlockingChanges) {
                    ChangesNoticeBox(
                        text = stringResource(R.string.basket_changes_blocked),
                        isError = true
                    )
                }

                val errorMessage = state.errorMessage?.takeIf { it.isNotBlank() }
                if (errorMessage != null) {
                    ChangesNoticeBox(
                        text = errorMessage,
                        isError = true
                    )
                }
            }

            ConsentRow(
                checked = state.isConsentCurrent,
                enabled = canToggleConsent,
                onCheckedChange = { checked ->
                    onIntent(formatChangesConsentToggle(state, checked))
                }
            )

            CartChangesActions(
                state = state,
                canSubmit = canSubmit,
                onIntent = onIntent
            )
        }
    }
}

@Composable
private fun CartChangesActions(state: CartChangesUiState, canSubmit: Boolean, onIntent: (CartIntent) -> Unit) {
    val itemGap = dimensionResource(DesignR.dimen.ds_item_gap)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(itemGap)
    ) {
        if (state.isSubmitting) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = dimensionResource(DesignR.dimen.ds_touch)),
                horizontalArrangement = Arrangement.spacedBy(
                    space = itemGap,
                    alignment = Alignment.CenterHorizontally
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(dimensionResource(DesignR.dimen.ds_progress_small)),
                    strokeWidth = dimensionResource(DesignR.dimen.ds_progress_stroke),
                    color = palette.primary
                )
                Text(
                    text = stringResource(R.string.basket_changes_submitting),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.muted
                )
            }
        } else {
            Action(
                title = stringResource(R.string.basket_changes_confirm),
                onClick = {
                    if (canSubmit) {
                        onIntent(CartIntent.ConfirmChanges(state.revision))
                    }
                },
                enabled = canSubmit,
                modifier = Modifier.fillMaxWidth()
            )
        }

        OutlinedButton(
            onClick = {
                if (!state.isSubmitting) {
                    onIntent(CartIntent.DismissChanges)
                }
            },
            enabled = !state.isSubmitting,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
        ) {
            Text(
                text = stringResource(R.string.basket_changes_back),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun CartChangeLineCard(item: CartChangeLineUiModel) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val shape = RoundedCornerShape(dimensionResource(DesignR.dimen.ds_small_radius))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceTint, shape)
            .border(lineWidth, palette.line, shape)
            .padding(dimensionResource(R.dimen.basket_error_banner_padding)),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs))
    ) {
        Text(
            text = item.productName,
            style = MaterialTheme.typography.titleSmall,
            color = palette.ink
        )
        val variantTitle = item.variantTitle?.takeIf { it.isNotBlank() }
        if (variantTitle != null) {
            Hint(text = variantTitle)
        }

        if (item.isRemoved || item.updatedQuantity == 0) {
            Text(
                text = stringResource(R.string.basket_changes_line_removed),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                color = palette.danger
            )
        }

        if (
            item.previousUnitPrice != null &&
            item.updatedUnitPrice != null &&
            item.previousUnitPrice != item.updatedUnitPrice
        ) {
            Text(
                text = stringResource(
                    R.string.basket_changes_price_pair,
                    MoneyFormatter.formatPlain(item.previousUnitPrice),
                    MoneyFormatter.formatPlain(item.updatedUnitPrice)
                ),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                color = palette.addInk
            )
        }

        if (
            item.previousQuantity != null &&
            item.updatedQuantity != null &&
            item.previousQuantity != item.updatedQuantity
        ) {
            Text(
                text = stringResource(
                    R.string.basket_changes_qty_pair,
                    item.previousQuantity,
                    item.updatedQuantity
                ),
                style = MaterialTheme.typography.bodySmall,
                color = palette.ink
            )
        }

        if (
            item.previousLineTotal != null &&
            item.updatedLineTotal != null &&
            item.previousLineTotal != item.updatedLineTotal
        ) {
            Text(
                text = stringResource(
                    R.string.basket_changes_line_total_pair,
                    MoneyFormatter.formatPlain(item.previousLineTotal),
                    MoneyFormatter.formatPlain(item.updatedLineTotal)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted
            )
        }

        val reason = item.reason?.takeIf { it.isNotBlank() }
        if (reason != null) {
            Hint(text = stringResource(R.string.basket_changes_reason_prefix, reason))
        }
    }
}

@Composable
private fun CartChangesTotalsBlock(state: CartChangesUiState) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val unknown = stringResource(R.string.basket_amount_unknown)
    val showDeliveryDiff = state.previousDeliveryFee != null || state.updatedDeliveryFee != null
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = dimensionResource(DesignR.dimen.ds_xs)),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_compact_gap))
    ) {
        HorizontalDivider(thickness = lineWidth, color = palette.line)
        if (showDeliveryDiff) {
            val prevFee = state.previousDeliveryFee?.let { formatDeliveryFeeOrFree(it) } ?: unknown
            val newFee = state.updatedDeliveryFee?.let { formatDeliveryFeeOrFree(it) } ?: unknown
            PairRow(
                label = stringResource(R.string.basket_changes_delivery_label),
                value = if (prevFee == newFee) {
                    newFee
                } else {
                    stringResource(R.string.basket_changes_pair_value, prevFee, newFee)
                }
            )
        }
        val prevTotal = state.previousTotal?.let(MoneyFormatter::formatPlain) ?: unknown
        val newTotal = state.updatedTotal?.let(MoneyFormatter::formatPlain) ?: unknown
        PairRow(
            label = stringResource(R.string.basket_changes_total_label),
            value = if (prevTotal == newTotal) {
                newTotal
            } else {
                stringResource(R.string.basket_changes_pair_value, prevTotal, newTotal)
            }
        )
    }
}

@Composable
private fun formatDeliveryFeeOrFree(fee: Money): String = if (isZeroAmount(fee)) {
    stringResource(R.string.basket_delivery_free)
} else {
    MoneyFormatter.formatPlain(fee)
}

@Composable
private fun ConsentRow(checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val shape = RoundedCornerShape(dimensionResource(DesignR.dimen.ds_small_radius))
    val itemGap = dimensionResource(DesignR.dimen.ds_item_gap)
    val rowModifier = if (enabled) {
        Modifier
            .fillMaxWidth()
            .heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
            .clip(shape)
            .background(if (checked) palette.addBg else palette.surfaceTint, shape)
            .border(lineWidth, if (checked) palette.addBorder else palette.line, shape)
            .toggleable(
                value = checked,
                role = Role.Checkbox,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = itemGap)
    } else {
        Modifier
            .fillMaxWidth()
            .heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
            .clip(shape)
            .background(palette.surfaceSoft, shape)
            .border(lineWidth, palette.line, shape)
            .semantics(mergeDescendants = true) { disabled() }
            .padding(horizontal = itemGap)
    }

    Row(
        modifier = rowModifier,
        horizontalArrangement = Arrangement.spacedBy(itemGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled
        )
        Text(
            text = stringResource(R.string.basket_changes_consent),
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) palette.ink else palette.muted,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ChangesNoticeBox(text: String, isError: Boolean) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val shape = RoundedCornerShape(dimensionResource(DesignR.dimen.ds_small_radius))
    val bg = if (isError) palette.dangerBg else palette.addBg
    val border = if (isError) palette.danger else palette.addBorder
    val fg = if (isError) palette.danger else palette.addInk
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, shape)
            .border(lineWidth, border, shape)
            .padding(dimensionResource(R.dimen.basket_error_banner_padding)),
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap)),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.WarningAmber,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(dimensionResource(R.dimen.basket_inline_icon))
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = fg
        )
    }
}
