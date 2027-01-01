package ru.oneklass.products.feature.catalog.impl.presentation.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.StoreBadge
import ru.oneklass.products.core.designsystem.components.StoreBadgeTone
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R

@Composable
internal fun catalogAvailabilityLabel(availability: CatalogDisplayAvailability): String = stringResource(
    when (availability) {
        CatalogDisplayAvailability.IN_STOCK -> R.string.catalog_status_in_stock
        CatalogDisplayAvailability.OUT_OF_STOCK -> R.string.catalog_status_out_of_stock
        CatalogDisplayAvailability.UNKNOWN_STOCK -> R.string.catalog_status_unknown
        CatalogDisplayAvailability.PRODUCT_UNAVAILABLE -> R.string.catalog_status_product_unavailable
        CatalogDisplayAvailability.NO_VARIANTS -> R.string.catalog_status_no_variants
        CatalogDisplayAvailability.PRICE_UNAVAILABLE -> R.string.catalog_status_price_unavailable
        CatalogDisplayAvailability.STALE -> R.string.catalog_status_stale
        CatalogDisplayAvailability.ORDERING_DISABLED -> R.string.catalog_status_ordering_disabled
        CatalogDisplayAvailability.LIMIT_REACHED -> R.string.catalog_status_limit_reached
    }
)

@Composable
internal fun catalogAvailabilityColor(availability: CatalogDisplayAvailability): Color = when (availability) {
    CatalogDisplayAvailability.IN_STOCK -> palette.ink
    CatalogDisplayAvailability.OUT_OF_STOCK,
    CatalogDisplayAvailability.PRODUCT_UNAVAILABLE,
    CatalogDisplayAvailability.NO_VARIANTS,
    CatalogDisplayAvailability.PRICE_UNAVAILABLE,
    CatalogDisplayAvailability.STALE -> palette.danger
    CatalogDisplayAvailability.UNKNOWN_STOCK,
    CatalogDisplayAvailability.ORDERING_DISABLED,
    CatalogDisplayAvailability.LIMIT_REACHED -> palette.addInk
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogMediaBadgesRow(isFinalPrice: Boolean, isAdultOnly: Boolean, modifier: Modifier = Modifier) {
    if (!isFinalPrice && !isAdultOnly) return
    val gap = dimensionResource(DsR.dimen.ds_compact_gap)
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        if (isFinalPrice) {
            StoreBadge(
                text = stringResource(R.string.catalog_badge_final_price),
                tone = StoreBadgeTone.Primary
            )
        }
        if (isAdultOnly) {
            StoreBadge(
                text = stringResource(R.string.catalog_badge_adult),
                tone = StoreBadgeTone.Dark
            )
        }
    }
}
