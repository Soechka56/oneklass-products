package ru.oneklass.products.feature.cart.impl.presentation.basket

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.cart.impl.R

private const val DARK_LUMINANCE_THRESHOLD = 0.5f
private const val DOCK_SUBTITLE_ALPHA = 0.78f
private const val DOCK_DISABLED_BG_ALPHA = 0.14f
private const val DOCK_DISABLED_FG_ALPHA = 0.62f

@Composable
internal fun CartPromoInfoPanel(summary: CartSummaryUiModel) {
    Panel {
        Text(
            text = stringResource(R.string.basket_promo_title),
            style = MaterialTheme.typography.titleSmall,
            color = palette.ink
        )
        val promoLabel = summary.promoLabel?.takeIf { it.isNotBlank() }
        if (promoLabel != null) {
            Text(
                text = promoLabel,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.addInk
            )
        }
        val notice = summary.promoNotice?.takeIf { it.isNotBlank() }
        if (notice != null) {
            Hint(text = notice)
        }
    }
}

@Composable
internal fun CartSummaryPanel(summary: CartSummaryUiModel, fulfillmentType: FulfillmentType) {
    val unknown = stringResource(R.string.basket_amount_unknown)
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    Panel {
        Text(
            text = stringResource(R.string.basket_summary_title),
            style = MaterialTheme.typography.titleSmall,
            color = palette.ink,
            modifier = Modifier.semantics { heading() }
        )

        val goodsLabel = if (summary.discountAmount != null) {
            stringResource(R.string.basket_summary_goods_no_discount, summary.itemCount)
        } else {
            stringResource(R.string.basket_summary_goods, summary.itemCount)
        }
        PairRow(
            label = goodsLabel,
            value = summary.goodsSubtotal?.let(MoneyFormatter::formatPlain) ?: unknown
        )

        val discount = summary.discountAmount
        if (discount != null) {
            val label = summary.promoLabel?.takeIf { it.isNotBlank() }
                ?.let { stringResource(R.string.basket_promo_discount_label, it) }
                ?: stringResource(R.string.basket_promo_title)
            PairRow(
                label = label,
                value = MoneyFormatter.formatPlain(discount)
            )
        }

        if (fulfillmentType == FulfillmentType.DELIVERY) {
            val feeText = when (val fee = summary.deliveryFee) {
                null -> unknown
                else -> if (isZeroAmount(fee)) {
                    stringResource(R.string.basket_delivery_free)
                } else {
                    MoneyFormatter.formatPlain(fee)
                }
            }
            PairRow(
                label = stringResource(R.string.basket_summary_delivery),
                value = feeText
            )
        }

        HorizontalDivider(thickness = lineWidth, color = palette.line)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.basket_summary_total),
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = summary.total?.let(MoneyFormatter::formatPlain) ?: unknown,
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink,
                textAlign = TextAlign.End
            )
        }

        val baseNote = stringResource(R.string.basket_summary_note)
        val noteText = summary.note?.takeIf { it.isNotBlank() } ?: if (
            fulfillmentType == FulfillmentType.DELIVERY && summary.deliveryFee == null
        ) {
            "$baseNote ${stringResource(R.string.basket_summary_note_delivery_unknown)}"
        } else {
            baseNote
        }
        Hint(
            text = noteText,
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceTint, RoundedCornerShape(dimensionResource(DesignR.dimen.ds_small_radius)))
                .padding(dimensionResource(DesignR.dimen.ds_item_gap))
        )
    }
}

@Composable
internal fun CartStickyDock(state: CartUiState, onIntent: (CartIntent) -> Unit) {
    // StoreColors пока не содержит отдельные токены dockBg/dockInk; используем эспрессо-токены темы.
    val isDark = MaterialTheme.colorScheme.background.luminance() < DARK_LUMINANCE_THRESHOLD
    val dockBg = if (isDark) palette.surfaceSoft else palette.ink
    val dockInk = if (isDark) palette.ink else palette.surface
    val dockBorder = if (isDark) BorderStroke(dimensionResource(DesignR.dimen.ds_line), palette.lineStrong) else null
    val blockReason = resolveCheckoutBlockReason(state)
    val canProceed = blockReason == null
    val unknown = stringResource(R.string.basket_amount_unknown)
    val countText = pluralStringResource(
        R.plurals.basket_items_count,
        state.summary.itemCount,
        state.summary.itemCount
    )
    val helperText = when (blockReason) {
        CartCheckoutBlockReason.UPDATING -> stringResource(R.string.basket_dock_updating)
        CartCheckoutBlockReason.LINE_ISSUES -> stringResource(R.string.basket_dock_blocked_issues)
        CartCheckoutBlockReason.STORE_MISSING -> stringResource(R.string.basket_dock_blocked_store)
        CartCheckoutBlockReason.CAPABILITY_DISABLED,
        CartCheckoutBlockReason.OWNER_DISABLED
        -> stringResource(R.string.basket_dock_blocked_unavailable)
        CartCheckoutBlockReason.EMPTY,
        CartCheckoutBlockReason.REVIEW_OPEN,
        null
        -> countText
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.background
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = dimensionResource(DesignR.dimen.ds_screen_padding),
                    vertical = dimensionResource(DesignR.dimen.ds_item_gap)
                ),
            shape = RoundedCornerShape(dimensionResource(R.dimen.basket_dock_corner)),
            color = dockBg,
            contentColor = dockInk,
            border = dockBorder,
            shadowElevation = dimensionResource(R.dimen.basket_dock_elevation)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = dimensionResource(R.dimen.basket_dock_padding_start),
                        top = dimensionResource(R.dimen.basket_dock_padding_v),
                        end = dimensionResource(R.dimen.basket_dock_padding_end),
                        bottom = dimensionResource(R.dimen.basket_dock_padding_v)
                    ),
                horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_thin))
                ) {
                    Text(
                        text = helperText,
                        style = MaterialTheme.typography.bodySmall,
                        color = dockInk.copy(alpha = DOCK_SUBTITLE_ALPHA)
                    )
                    Text(
                        text = state.summary.total?.let(MoneyFormatter::formatPlain) ?: unknown,
                        style = MaterialTheme.typography.titleMedium,
                        color = dockInk
                    )
                }

                Button(
                    onClick = {
                        if (canProceed) {
                            onIntent(CartIntent.ProceedToCheckout)
                        }
                    },
                    enabled = canProceed,
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.brand,
                        contentColor = palette.brandInk,
                        disabledContainerColor = dockInk.copy(alpha = DOCK_DISABLED_BG_ALPHA),
                        disabledContentColor = dockInk.copy(alpha = DOCK_DISABLED_FG_ALPHA)
                    ),
                    modifier = Modifier.heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
                ) {
                    if (blockReason == CartCheckoutBlockReason.UPDATING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(dimensionResource(DesignR.dimen.ds_progress_small)),
                            strokeWidth = dimensionResource(DesignR.dimen.ds_progress_stroke),
                            color = dockInk
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.basket_dock_cta),
                            style = StoreType.control,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
