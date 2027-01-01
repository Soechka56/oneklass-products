package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.style.TextAlign
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Quantity
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.format.formatAnnotatedMoney
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayAvailability
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayPrice
import ru.oneklass.products.feature.catalog.impl.presentation.shared.catalogAvailabilityColor
import ru.oneklass.products.feature.catalog.impl.presentation.shared.catalogAvailabilityLabel
import ru.oneklass.products.feature.catalog.impl.presentation.shared.resolveCatalogPriceDisplay

@Composable
fun CatalogProductTile(
    item: CatalogTileUiModel,
    allowsOrdering: Boolean,
    isStale: Boolean,
    cartQuantitiesByVariantId: Map<String, Int>,
    pendingVariantIds: Set<String>,
    onIntent: (CatalogBrowseIntent) -> Unit,
    modifier: Modifier = Modifier,
    cachedAspectRatio: Float? = null,
    onAspectRatioResolved: ((String, Float) -> Unit)? = null
) {
    val actionState = resolveTileActionState(
        product = item.product,
        allowsOrdering = allowsOrdering,
        isStale = isStale,
        cartQuantitiesByVariantId = cartQuantitiesByVariantId,
        pendingVariantIds = pendingVariantIds
    )
    CatalogProductTileContent(
        item = item,
        actionState = actionState,
        allowsOrdering = allowsOrdering && !isStale,
        onIntent = onIntent,
        modifier = modifier,
        cachedAspectRatio = cachedAspectRatio,
        onAspectRatioResolved = onAspectRatioResolved,
        previewPainter = null
    )
}

@Composable
internal fun CatalogProductTileContent(
    item: CatalogTileUiModel,
    actionState: CatalogTileActionState,
    allowsOrdering: Boolean,
    onIntent: (CatalogBrowseIntent) -> Unit,
    modifier: Modifier = Modifier,
    cachedAspectRatio: Float? = null,
    onAspectRatioResolved: ((String, Float) -> Unit)? = null,
    previewPainter: Painter? = null
) {
    val product = item.product
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val cardPadding = dimensionResource(R.dimen.browse_card_padding)
    val bodyGap = dimensionResource(DsR.dimen.ds_compact_gap)
    val openCd = stringResource(R.string.browse_action_open_product_cd, product.name)
    val priceDisplay = resolveCatalogPriceDisplay(
        product = product,
        effectiveVariant = null,
        effectiveAllowsOrdering = allowsOrdering
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = palette.surface,
        border = BorderStroke(lineWidth, palette.line),
        shadowElevation = lineWidth
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Область открытия карточки отделена от нижней кнопки, чтобы тап по степперу не открывал товар.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        role = Role.Button,
                        onClickLabel = openCd,
                        onClick = { onIntent(CatalogBrowseIntent.OpenProduct(product.productId)) }
                    )
            ) {
                CatalogTileMedia(
                    productName = product.name,
                    thumbnailUrl = product.thumbnailUrl,
                    cachedAspectRatio = cachedAspectRatio,
                    isFinalPrice = item.isFinalPrice,
                    isAdultOnly = item.isAdultOnly,
                    onAspectRatioResolved = onAspectRatioResolved,
                    previewPainter = previewPainter
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = cardPadding, end = cardPadding, top = cardPadding),
                    verticalArrangement = Arrangement.spacedBy(bodyGap)
                ) {
                    CatalogPriceRow(priceDisplay = priceDisplay, unit = item.unit)
                    Text(
                        text = product.name,
                        style = StoreType.name,
                        color = palette.ink
                    )
                    Text(
                        text = catalogAvailabilityLabel(actionState.availability),
                        style = StoreType.unit,
                        color = catalogAvailabilityColor(actionState.availability)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = cardPadding, vertical = bodyGap)
            ) {
                CatalogTileActionSlot(
                    productId = product.productId,
                    productName = product.name,
                    actionState = actionState,
                    onIntent = onIntent
                )
            }
        }
    }
}

@Composable
private fun CatalogPriceRow(priceDisplay: CatalogDisplayPrice, unit: String?) {
    val cleanUnit = unit?.trim()?.takeIf { it.isNotEmpty() }
    val gap = dimensionResource(DsR.dimen.ds_compact_gap)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        CatalogPriceLabel(
            priceDisplay = priceDisplay,
            modifier = Modifier.weight(1f)
        )
        if (cleanUnit != null) {
            Spacer(modifier = Modifier.size(gap))
            Text(
                text = cleanUnit,
                style = StoreType.unit,
                color = palette.muted,
                maxLines = 2,
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
private fun CatalogPriceLabel(priceDisplay: CatalogDisplayPrice, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val mainSize = with(density) { dimensionResource(R.dimen.browse_price_text_size).toSp() }
    val rangeSize = with(density) { dimensionResource(R.dimen.browse_price_range_text_size).toSp() }
    val fractionSize = with(density) { dimensionResource(R.dimen.browse_price_fraction_size).toSp() }
    val currencySize = with(density) { dimensionResource(R.dimen.browse_price_currency_size).toSp() }

    when (priceDisplay) {
        CatalogDisplayPrice.Unconfirmed -> {
            Text(
                text = stringResource(R.string.browse_price_unavailable),
                modifier = modifier,
                style = StoreType.control,
                color = palette.muted
            )
        }
        is CatalogDisplayPrice.Exact -> {
            val annotated = formatAnnotatedMoney(
                money = priceDisplay.money,
                mainSize = mainSize,
                fractionSize = fractionSize,
                currencySize = currencySize
            )
            val cd = stringResource(R.string.browse_price_exact_cd, MoneyFormatter.formatPlain(priceDisplay.money))
            Text(
                text = annotated,
                modifier = modifier.clearAndSetSemantics { contentDescription = cd },
                color = if (priceDisplay.isFresh) palette.ink else palette.muted,
                style = MaterialTheme.typography.titleMedium
            )
        }
        is CatalogDisplayPrice.Range -> {
            val text = MoneyFormatter.formatRange(priceDisplay.min, priceDisplay.max)
            val cd = stringResource(
                R.string.browse_price_range_cd,
                MoneyFormatter.formatPlain(priceDisplay.min),
                MoneyFormatter.formatPlain(priceDisplay.max)
            )
            Text(
                text = text,
                modifier = modifier.clearAndSetSemantics { contentDescription = cd },
                color = if (priceDisplay.isFresh) palette.ink else palette.muted,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = rangeSize)
            )
        }
    }
}

@Composable
private fun CatalogTileActionSlot(
    productId: String,
    productName: String,
    actionState: CatalogTileActionState,
    onIntent: (CatalogBrowseIntent) -> Unit
) {
    when (actionState) {
        is CatalogTileActionState.SingleVariantQuantity -> {
            CatalogSingleVariantSlot(
                productId = productId,
                productName = productName,
                action = actionState,
                onIntent = onIntent
            )
        }
        is CatalogTileActionState.MultiVariantChoice -> {
            val labelRes = if (actionState.canChoose) {
                R.string.browse_action_select_variant
            } else {
                disabledActionLabelRes(actionState.availability)
            }
            val cd = if (actionState.canChoose) {
                stringResource(R.string.browse_action_select_variant_cd, productName)
            } else {
                stringResource(labelRes)
            }
            CatalogTilePillButton(
                text = stringResource(labelRes),
                contentDescription = cd,
                enabled = actionState.canChoose,
                onClick = { onIntent(CatalogBrowseIntent.SelectProductVariants(productId)) }
            )
        }
        is CatalogTileActionState.Unavailable -> {
            val label = stringResource(disabledActionLabelRes(actionState.availability))
            CatalogTilePillButton(
                text = label,
                contentDescription = label,
                enabled = false,
                onClick = {}
            )
        }
    }
}

@Composable
private fun CatalogSingleVariantSlot(
    productId: String,
    productName: String,
    action: CatalogTileActionState.SingleVariantQuantity,
    onIntent: (CatalogBrowseIntent) -> Unit
) {
    val showNonStockBlockedPill = action.quantity == 0 &&
        !action.isPending &&
        !action.canIncrease &&
        action.availability != CatalogDisplayAvailability.OUT_OF_STOCK
    if (showNonStockBlockedPill) {
        val label = stringResource(disabledActionLabelRes(action.availability))
        CatalogTilePillButton(
            text = label,
            contentDescription = label,
            enabled = false,
            onClick = {}
        )
    } else {
        val pendingCd = stringResource(R.string.browse_action_pending_cd, productName)
        Quantity(
            count = action.quantity,
            available = action.canIncrease,
            enabled = !action.isPending,
            pending = action.isPending,
            pendingDescription = pendingCd,
            onChange = { nextQty ->
                if (shouldDispatchQuantityChange(action, nextQty)) {
                    onIntent(
                        CatalogBrowseIntent.ChangeVariantQuantity(
                            productId = productId,
                            variantId = action.variantId,
                            quantity = nextQty
                        )
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private fun disabledActionLabelRes(availability: CatalogDisplayAvailability): Int = when (availability) {
    CatalogDisplayAvailability.STALE -> R.string.browse_action_stale
    CatalogDisplayAvailability.PRICE_UNAVAILABLE -> R.string.browse_action_price_unavailable
    CatalogDisplayAvailability.ORDERING_DISABLED -> R.string.browse_action_ordering_disabled
    CatalogDisplayAvailability.UNKNOWN_STOCK -> R.string.catalog_status_unknown
    else -> R.string.browse_action_unavailable
}

@Composable
private fun CatalogTilePillButton(text: String, contentDescription: String, enabled: Boolean, onClick: () -> Unit) {
    val touch = dimensionResource(DsR.dimen.ds_touch)
    val corner = dimensionResource(DsR.dimen.ds_control_corner)
    val visualHeight = dimensionResource(DsR.dimen.ds_card_action)
    val shape = RoundedCornerShape(corner)
    val containerModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = touch)
        .clip(shape)
        .let { base ->
            if (enabled) {
                base.clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick)
            } else {
                base.clearAndSetSemantics {
                    this.contentDescription = contentDescription
                    disabled()
                }
            }
        }

    Box(modifier = containerModifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = visualHeight)
                .background(if (enabled) palette.addBg else palette.surfaceSoft, shape)
                .border(
                    width = dimensionResource(DsR.dimen.ds_line),
                    color = if (enabled) palette.addBorder else palette.line,
                    shape = shape
                )
                .padding(dimensionResource(DsR.dimen.ds_xs)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = if (enabled) palette.addInk else palette.muted,
                style = StoreType.action,
                textAlign = TextAlign.Center
            )
        }
    }
}
