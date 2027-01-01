package ru.oneklass.products.feature.cart.impl.presentation.basket

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.components.Quantity
import ru.oneklass.products.core.designsystem.components.StoreBadge
import ru.oneklass.products.core.designsystem.components.StoreBadgeTone
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.cart.impl.R

private const val PRODUCT_TITLE_MAX_LINES = 3

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CartLineRow(
    line: CartLineUiModel,
    onIntent: (CartIntent) -> Unit,
    modifier: Modifier = Modifier,
    canEditLines: Boolean = true,
    isClearingCart: Boolean = false
) {
    val effectiveCanEdit = canEditLines && !isClearingCart
    val control = resolveQuantityControlState(line, effectiveCanEdit)
    val accessibilityTitle = resolveLineAccessibilityTitle(line)
    val removeEnabled = canRemoveLine(line, canEditLines, isClearingCart)
    val retryEnabled = canRetryLineSave(line, canEditLines, isClearingCart)
    val removeDescription = stringResource(R.string.basket_line_remove_cd, accessibilityTitle)
    val pendingDescription = if (line.isUpdating) {
        stringResource(R.string.basket_line_updating_cd, accessibilityTitle, control.displayCount)
    } else {
        null
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap)),
            verticalAlignment = Alignment.Top
        ) {
            CartLineThumbnail(
                thumbnailUrl = line.thumbnailUrl,
                productName = accessibilityTitle
            )
            CartLineDetails(
                line = line,
                modifier = Modifier.weight(1f)
            )
        }

        CartLineNotices(
            line = line,
            retryEnabled = retryEnabled,
            accessibilityTitle = accessibilityTitle,
            onIntent = onIntent
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs))
        ) {
            if (canEditLines && line.canEdit) {
                TextButton(
                    onClick = {
                        if (removeEnabled) {
                            onIntent(CartIntent.RemoveLine(line.lineId, line.variantId))
                        }
                    },
                    enabled = removeEnabled,
                    modifier = Modifier
                        .heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
                        .semantics {
                            contentDescription = removeDescription
                        }
                ) {
                    Text(
                        text = stringResource(R.string.basket_line_remove),
                        style = MaterialTheme.typography.labelMedium.copy(
                            textDecoration = TextDecoration.Underline
                        ),
                        color = if (removeEnabled) palette.muted else palette.lineStrong
                    )
                }
            } else {
                Box(modifier = Modifier.heightIn(min = dimensionResource(DesignR.dimen.ds_touch)))
            }

            Quantity(
                count = control.displayCount,
                onChange = { target ->
                    onIntent(CartIntent.SetLineQuantity(line.lineId, line.variantId, target))
                },
                modifier = Modifier.width(dimensionResource(R.dimen.basket_quantity_min_width)),
                available = control.canIncrease,
                enabled = !control.isLocked,
                pending = line.isUpdating,
                pendingDescription = pendingDescription
            )
        }
    }
}

@Composable
private fun CartLineThumbnail(thumbnailUrl: String?, productName: String, modifier: Modifier = Modifier) {
    val size = dimensionResource(R.dimen.basket_thumb_size)
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val shape = RoundedCornerShape(dimensionResource(DesignR.dimen.ds_small_radius))
    var loadFailed by remember(thumbnailUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(palette.surfaceTint)
            .border(lineWidth, palette.line, shape)
            .padding(dimensionResource(R.dimen.basket_thumb_padding)),
        contentAlignment = Alignment.Center
    ) {
        if (!thumbnailUrl.isNullOrBlank() && !loadFailed) {
            AsyncImage(
                model = thumbnailUrl,
                contentDescription = productName,
                contentScale = ContentScale.Fit,
                onError = { loadFailed = true },
                onSuccess = { loadFailed = false },
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(dimensionResource(DesignR.dimen.ds_badge)))
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.ImageNotSupported,
                    contentDescription = null,
                    tint = palette.muted,
                    modifier = Modifier.size(dimensionResource(R.dimen.basket_inline_icon))
                )
                Text(
                    text = stringResource(R.string.basket_line_no_photo),
                    style = StoreType.tag,
                    color = palette.muted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CartLineDetails(line: CartLineUiModel, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs))
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_compact_gap)),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs))
        ) {
            Text(
                text = line.productName,
                style = MaterialTheme.typography.titleSmall,
                color = palette.ink,
                maxLines = PRODUCT_TITLE_MAX_LINES,
                overflow = TextOverflow.Ellipsis
            )
            if (line.isAdultOnly) {
                StoreBadge(
                    text = stringResource(R.string.basket_line_adult),
                    tone = StoreBadgeTone.Dark
                )
            }
            if (line.isFinalPrice) {
                StoreBadge(
                    text = stringResource(R.string.basket_line_final_price),
                    tone = StoreBadgeTone.Primary
                )
            }
        }

        val variantParts = listOfNotNull(
            line.variantTitle?.takeIf { it.isNotBlank() },
            line.unitLabel?.takeIf { it.isNotBlank() }
        )
        if (variantParts.isNotEmpty()) {
            Text(
                text = variantParts.joinToString(separator = " · "),
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted
            )
        }

        CartLinePriceSummary(line = line)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CartLinePriceSummary(line: CartLineUiModel) {
    val formattedUnit = MoneyFormatter.formatPlain(line.unitPrice)
    val formattedTotal = MoneyFormatter.formatPlain(line.lineTotal)
    val previousUnit = line.previousUnitPrice?.takeIf { line.hasPriceChange }?.let(MoneyFormatter::formatPlain)
    val previousTotal = line.previousLineTotal?.takeIf { it != line.lineTotal }?.let(MoneyFormatter::formatPlain)

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs)),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_thin))
    ) {
        if (previousUnit != null) {
            Text(
                text = previousUnit,
                style = MaterialTheme.typography.bodySmall.copy(
                    textDecoration = TextDecoration.LineThrough
                ),
                color = palette.muted
            )
        }
        Text(
            text = stringResource(
                R.string.basket_line_price_multiply,
                formattedUnit,
                line.confirmedQuantity,
                formattedTotal
            ),
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (line.hasPriceChange) FontWeight.Bold else FontWeight.Normal
            ),
            color = if (line.hasPriceChange) palette.ink else palette.muted
        )
        if (previousTotal != null) {
            Text(
                text = previousTotal,
                style = MaterialTheme.typography.bodySmall.copy(
                    textDecoration = TextDecoration.LineThrough
                ),
                color = palette.muted
            )
        }
    }
}
