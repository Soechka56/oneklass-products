package ru.oneklass.products.feature.catalog.impl.presentation.product

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.format.formatAnnotatedMoney
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayAvailability
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayPrice
import ru.oneklass.products.feature.catalog.impl.presentation.shared.catalogAvailabilityLabel

@Composable
internal fun ProductMainInfoPanel(
    state: ProductDetailsUiState.Content,
    snapshot: ProductDetailsSnapshot,
    onSelectVariant: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val info = snapshot.normalizedInfo
    val product = snapshot.product
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)

    Panel(modifier = modifier) {
        Text(
            text = product.name,
            style = MaterialTheme.typography.headlineSmall,
            color = palette.ink
        )
        ProductPriceBlock(
            priceDisplay = snapshot.priceDisplay,
            unitLabel = info.unitLabel
        )
        ProductAvailabilityBanner(availability = snapshot.availability)
        ProductStatusNotices(snapshot = snapshot, info = info)

        if (snapshot.showVariantSelector) {
            ProductVariantSelector(
                variants = product.variants,
                selectedVariantId = state.selectedVariantId,
                productAvailability = product.availability,
                quantitiesByVariantId = state.quantitiesByVariantId,
                isStale = state.isStale,
                allowsOrdering = state.allowsOrdering,
                onSelectVariant = onSelectVariant
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(itemGap)) {
            GroupTitle(text = stringResource(R.string.product_details_title))
            PairRow(
                label = stringResource(R.string.product_row_availability),
                value = catalogAvailabilityLabel(snapshot.availability)
            )
            if (snapshot.showSingleVariantLabel && snapshot.effectiveVariant != null) {
                PairRow(
                    label = stringResource(R.string.product_row_variant),
                    value = snapshot.effectiveVariant.name.trim()
                )
            }
            info.unitLabel?.let { unit ->
                PairRow(label = stringResource(R.string.product_row_unit), value = unit)
            }
            info.sku?.let { sku ->
                PairRow(label = stringResource(R.string.product_row_sku), value = sku)
            }
            info.categoryLabel?.let { category ->
                PairRow(label = stringResource(R.string.product_row_category), value = category)
            }
        }
    }
}

@Composable
private fun ProductStatusNotices(snapshot: ProductDetailsSnapshot, info: NormalizedProductInfo) {
    when {
        snapshot.showStaleBanner -> ProductInfoNotice(
            text = stringResource(R.string.product_price_stale_note),
            containerColor = palette.addBg,
            borderColor = palette.addBorder,
            contentColor = palette.addInk
        )
        snapshot.showOrderingDisabledBanner -> ProductInfoNotice(
            text = stringResource(R.string.product_ordering_disabled_note),
            containerColor = palette.addBg,
            borderColor = palette.addBorder,
            contentColor = palette.addInk
        )
        snapshot.showUnconfirmedPriceNote -> ProductInfoNotice(
            text = stringResource(R.string.product_price_unconfirmed_note),
            containerColor = palette.addBg,
            borderColor = palette.addBorder,
            contentColor = palette.addInk
        )
    }
    if (info.isFinalPrice) {
        ProductInfoNotice(
            text = stringResource(R.string.product_note_final_price),
            containerColor = palette.primarySoft,
            borderColor = palette.primarySoft,
            contentColor = palette.primary
        )
    }
    if (info.isAdultOnly) {
        ProductInfoNotice(
            text = stringResource(R.string.product_note_adult),
            containerColor = palette.addBg,
            borderColor = palette.addBorder,
            contentColor = palette.addInk
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProductPriceBlock(priceDisplay: CatalogDisplayPrice, unitLabel: String?) {
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(itemGap),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs)),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        val priceStyle = MaterialTheme.typography.headlineMedium
        when (priceDisplay) {
            is CatalogDisplayPrice.Exact -> Text(
                text = formatAnnotatedMoney(priceDisplay.money, priceStyle),
                style = priceStyle,
                color = if (priceDisplay.isFresh) palette.ink else palette.muted
            )
            is CatalogDisplayPrice.Range -> Text(
                text = MoneyFormatter.formatRange(priceDisplay.min, priceDisplay.max),
                style = MaterialTheme.typography.titleLarge,
                color = if (priceDisplay.isFresh) palette.ink else palette.muted
            )
            CatalogDisplayPrice.Unconfirmed -> Text(
                text = stringResource(R.string.product_price_unconfirmed),
                style = MaterialTheme.typography.titleLarge,
                color = palette.muted
            )
        }
        if (unitLabel != null) {
            Text(
                text = stringResource(R.string.product_price_per_unit, unitLabel),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
        }
    }
}

@Composable
private fun ProductAvailabilityBanner(availability: CatalogDisplayAvailability) {
    val banner = when (availability) {
        CatalogDisplayAvailability.IN_STOCK -> BannerColors(
            icon = Icons.Outlined.CheckCircle,
            container = palette.surfaceTint,
            border = palette.lineStrong,
            content = palette.ink
        )
        CatalogDisplayAvailability.OUT_OF_STOCK,
        CatalogDisplayAvailability.PRODUCT_UNAVAILABLE,
        CatalogDisplayAvailability.NO_VARIANTS,
        CatalogDisplayAvailability.PRICE_UNAVAILABLE -> BannerColors(
            icon = Icons.Outlined.Block,
            container = palette.dangerBg,
            border = palette.dangerBg,
            content = palette.danger
        )
        CatalogDisplayAvailability.UNKNOWN_STOCK,
        CatalogDisplayAvailability.STALE,
        CatalogDisplayAvailability.ORDERING_DISABLED,
        CatalogDisplayAvailability.LIMIT_REACHED -> BannerColors(
            icon = Icons.Outlined.WarningAmber,
            container = palette.addBg,
            border = palette.addBorder,
            content = palette.addInk
        )
    }
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    Surface(
        shape = MaterialTheme.shapes.small,
        color = banner.container,
        border = BorderStroke(lineWidth, banner.border)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = dimensionResource(R.dimen.product_info_block_padding),
                vertical = dimensionResource(DsR.dimen.ds_compact_gap)
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_compact_gap))
        ) {
            Icon(
                imageVector = banner.icon,
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(R.dimen.product_status_icon)),
                tint = banner.content
            )
            Text(
                text = catalogAvailabilityLabel(availability),
                style = MaterialTheme.typography.titleSmall,
                color = banner.content
            )
        }
    }
}

private data class BannerColors(val icon: ImageVector, val container: Color, val border: Color, val content: Color)

@Composable
private fun ProductInfoNotice(text: String, containerColor: Color, borderColor: Color, contentColor: Color) {
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        border = BorderStroke(lineWidth, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(dimensionResource(R.dimen.product_info_block_padding)),
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap)),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(R.dimen.product_status_icon)),
                tint = contentColor
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor
            )
        }
    }
}
