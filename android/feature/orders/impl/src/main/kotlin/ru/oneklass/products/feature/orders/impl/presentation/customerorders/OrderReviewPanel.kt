package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.feature.orders.impl.R

@Composable
internal fun OrderReviewPanel(
    review: OrderShortageReviewUi,
    actionInProgress: Boolean,
    onAccept: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    lines: List<OrderLineUi> = emptyList()
) {
    val display = buildOrderReviewDisplay(
        review = review,
        status = OrderStatus.NeedsReview,
        lines = lines,
        actionInProgress = actionInProgress
    )
    OrderReviewPanelContent(
        display = display,
        actionInProgress = actionInProgress,
        onAccept = onAccept,
        onCancel = onCancel,
        modifier = modifier
    )
}

@Composable
internal fun OrderReviewPanelContent(
    display: OrderReviewDisplay,
    actionInProgress: Boolean,
    onAccept: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spaceSm = dimensionResource(DsR.dimen.ds_item_gap)
    val spaceMd = dimensionResource(DsR.dimen.ds_panel_padding)
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = palette.addBg,
        border = BorderStroke(dimensionResource(R.dimen.customerorders_urgent_border), palette.addBorder)
    ) {
        Column(
            modifier = Modifier.padding(spaceMd),
            verticalArrangement = Arrangement.spacedBy(spaceSm)
        ) {
            Text(
                text = stringResource(R.string.customerorders_review_title),
                style = MaterialTheme.typography.titleMedium,
                color = palette.addInk
            )
            Text(
                text = stringResource(R.string.customerorders_review_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = palette.addInk
            )
            display.changedLines.forEach { line ->
                ReviewChangedLineCard(line = line)
            }
            HorizontalDivider(
                thickness = dimensionResource(DsR.dimen.ds_line),
                color = palette.addBorder
            )
            PairRow(
                label = stringResource(R.string.customerorders_review_old_total),
                value = display.originalTotalFormatted
            )
            PairRow(
                label = stringResource(R.string.customerorders_review_new_total),
                value = display.newTotalFormatted
            )
            display.deltaFormatted?.let { delta ->
                PairRow(
                    label = stringResource(R.string.customerorders_review_delta),
                    value = delta
                )
            }
            if (display.isCompositionEmpty) {
                Text(
                    text = stringResource(R.string.customerorders_review_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.danger
                )
            }
            if (actionInProgress) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spaceSm)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                        color = palette.primary,
                        strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke)
                    )
                    Hint(text = stringResource(R.string.customerorders_details_loading))
                }
            }
            if (display.showAcceptAction) {
                Action(
                    title = stringResource(R.string.customerorders_review_accept, display.newTotalFormatted),
                    onClick = onAccept,
                    enabled = display.acceptEnabled,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (display.showCancelAction) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = display.cancelEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = touchTarget),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.danger)
                ) {
                    Text(
                        text = stringResource(R.string.customerorders_review_cancel),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (display.cancelEnabled) palette.danger else palette.muted,
                        textAlign = TextAlign.Center
                    )
                }
            }
            if (!display.showAcceptAction && !display.showCancelAction && !display.isCompositionEmpty) {
                Text(
                    text = stringResource(R.string.customerorders_review_no_actions_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.addInk
                )
            }
        }
    }
}

@Composable
private fun ReviewChangedLineCard(line: OrderReviewLineUi) {
    val unit = line.unitLabel?.trim()?.takeIf { it.isNotEmpty() }
    val qtyText = if (unit != null) {
        stringResource(
            R.string.customerorders_review_qty_diff_unit,
            line.originalQuantity,
            line.newQuantity,
            unit
        )
    } else {
        stringResource(
            R.string.customerorders_review_qty_diff,
            line.originalQuantity,
            line.newQuantity
        )
    }
    val lineAmountDiff = if (line.originalLineTotal != null && line.newLineTotal != null) {
        stringResource(
            R.string.customerorders_review_amount_diff,
            formatOrderMoney(line.originalLineTotal),
            formatOrderMoney(line.newLineTotal)
        )
    } else {
        null
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = palette.surface,
        border = BorderStroke(dimensionResource(DsR.dimen.ds_line), palette.line)
    ) {
        Column(
            modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_item_gap)),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs))
        ) {
            Text(
                text = line.title,
                style = MaterialTheme.typography.titleSmall,
                color = palette.ink
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = qtyText,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.addInk
                )
                if (lineAmountDiff != null) {
                    Text(
                        text = lineAmountDiff,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.ink
                    )
                }
            }
            line.reason?.trim()?.takeIf { it.isNotEmpty() }?.let { reason ->
                Hint(text = stringResource(R.string.customerorders_review_reason, reason))
            }
        }
    }
}

private fun previewReview(emptyComposition: Boolean = false, longText: Boolean = false): OrderShortageReviewUi {
    val lineTitle = if (longText) {
        "Молоко пастеризованное отборное фермерское в бутылке без заменителей молочного жира"
    } else {
        "Молоко отборное 3,2%, 1 л"
    }
    val newQty = if (emptyComposition) 0 else 1
    val oldTotal = Money(minorUnits = 6305L, currency = CurrencyCode.RUB)
    val newTotal = if (emptyComposition) {
        Money(minorUnits = 0L, currency = CurrencyCode.RUB)
    } else {
        Money(minorUnits = 3766L, currency = CurrencyCode.RUB)
    }
    return OrderShortageReviewUi(
        changedLines = listOf(
            OrderReviewLineUi(
                lineId = "line-milk",
                title = lineTitle,
                originalQuantity = 2,
                newQuantity = newQty,
                originalLineTotal = Money(minorUnits = 5078L, currency = CurrencyCode.RUB),
                newLineTotal = Money(minorUnits = if (emptyComposition) 0L else 2539L, currency = CurrencyCode.RUB),
                unitLabel = "шт.",
                reason = if (longText) "Последняя упаковка повреждена при выкладке на витрину" else "Нет на полке"
            )
        ),
        originalTotal = oldTotal,
        newTotal = newTotal,
        canAcceptPermission = true,
        canCancelPermission = true
    )
}

@Preview(name = "OrderReviewPanel Light", widthDp = 390)
@Composable
private fun OrderReviewPanelLightPreview() {
    OneKlassTheme(dark = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            OrderReviewPanel(
                review = previewReview(),
                actionInProgress = false,
                onAccept = {},
                onCancel = {},
                modifier = Modifier.padding(dimensionResource(R.dimen.customerorders_space_lg))
            )
        }
    }
}

@Preview(name = "OrderReviewPanel Dark Empty", widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OrderReviewPanelDarkEmptyPreview() {
    OneKlassTheme(dark = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            OrderReviewPanel(
                review = previewReview(emptyComposition = true),
                actionInProgress = false,
                onAccept = {},
                onCancel = {},
                modifier = Modifier.padding(dimensionResource(R.dimen.customerorders_space_lg))
            )
        }
    }
}

@Preview(name = "OrderReviewPanel Long Text 320dp", widthDp = 320, fontScale = 1.5f)
@Composable
private fun OrderReviewPanelLongTextPreview() {
    OneKlassTheme(dark = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            OrderReviewPanel(
                review = previewReview(longText = true),
                actionInProgress = false,
                onAccept = {},
                onCancel = {},
                modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_screen_padding))
            )
        }
    }
}
