package ru.oneklass.products.feature.catalog.impl.presentation.product

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariant
import ru.oneklass.products.feature.catalog.impl.R
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogDisplayAvailability
import ru.oneklass.products.feature.catalog.impl.presentation.shared.catalogAvailabilityColor
import ru.oneklass.products.feature.catalog.impl.presentation.shared.catalogAvailabilityLabel
import ru.oneklass.products.feature.catalog.impl.presentation.shared.resolveCatalogVariantAvailability

@Composable
fun ProductVariantSelector(
    variants: List<CatalogVariant>,
    selectedVariantId: String?,
    productAvailability: CatalogAvailability,
    onSelectVariant: (String) -> Unit,
    modifier: Modifier = Modifier,
    quantitiesByVariantId: Map<String, Int> = emptyMap(),
    isStale: Boolean = false,
    allowsOrdering: Boolean = true
) {
    if (variants.size <= 1) return

    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val compactGap = dimensionResource(DsR.dimen.ds_compact_gap)

    Column(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(itemGap)
    ) {
        GroupTitle(text = stringResource(R.string.product_variants_title))
        if (selectedVariantId == null || variants.none { it.variantId == selectedVariantId }) {
            Hint(text = stringResource(R.string.product_variants_hint))
        }
        Column(verticalArrangement = Arrangement.spacedBy(compactGap)) {
            variants.forEachIndexed { index, variant ->
                key(variant.variantId) {
                    val isSelected = variant.variantId == selectedVariantId
                    val availability = resolveCatalogVariantAvailability(
                        productAvailability = productAvailability,
                        variant = variant,
                        isStale = isStale,
                        allowsOrdering = allowsOrdering
                    )
                    val cartQuantity = (quantitiesByVariantId[variant.variantId] ?: 0).coerceAtLeast(0)
                    ProductVariantOption(
                        title = variant.name.trim().ifEmpty {
                            stringResource(R.string.product_variant_unnamed, index + 1)
                        },
                        priceText = variant.price?.let(MoneyFormatter::formatPlain)
                            ?: stringResource(R.string.product_price_unconfirmed),
                        isPriceUnconfirmed = !variant.hasFreshPrice || variant.price == null,
                        availability = availability,
                        cartQuantity = cartQuantity,
                        selected = isSelected,
                        onClick = { onSelectVariant(variant.variantId) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProductVariantOption(
    title: String,
    priceText: String,
    isPriceUnconfirmed: Boolean,
    availability: CatalogDisplayAvailability,
    cartQuantity: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)
    val padH = dimensionResource(R.dimen.product_variant_padding_h)
    val padV = dimensionResource(R.dimen.product_variant_padding_v)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val containerColor = when {
        selected -> palette.addBg
        availability == CatalogDisplayAvailability.OUT_OF_STOCK -> palette.surfaceSoft
        else -> palette.surfaceTint
    }
    val borderColor = if (selected) palette.primary else palette.line
    val statusText = catalogAvailabilityLabel(availability)
    val selectedStateText = stringResource(
        if (selected) R.string.product_variant_selected_state else R.string.product_variant_not_selected_state
    )
    val statusColor = catalogAvailabilityColor(availability)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = touchTarget)
            .semantics {
                stateDescription = "$selectedStateText, $statusText"
            }
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick
            ),
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        border = BorderStroke(
            width = if (selected) lineWidth * 2 else lineWidth,
            color = borderColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = padH, vertical = padV),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
                colors = RadioButtonDefaults.colors(
                    selectedColor = palette.primary,
                    unselectedColor = palette.muted
                )
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs))
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.ink
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(itemGap),
                    verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs))
                ) {
                    Text(
                        text = statusText,
                        style = StoreType.subtitle,
                        color = statusColor
                    )
                    if (cartQuantity > 0) {
                        Text(
                            text = stringResource(R.string.product_variant_in_cart, cartQuantity),
                            style = StoreType.subtitle.copy(fontWeight = FontWeight.Bold),
                            color = palette.primary
                        )
                    }
                }
            }
            Text(
                text = priceText,
                style = MaterialTheme.typography.titleSmall,
                color = if (isPriceUnconfirmed) palette.muted else palette.ink,
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
private fun VariantSelectorPreviewContent(selectedId: String?, variants: List<CatalogVariant>) {
    Surface(color = MaterialTheme.colorScheme.background) {
        ProductVariantSelector(
            variants = variants,
            selectedVariantId = selectedId,
            productAvailability = CatalogAvailability.AVAILABLE,
            quantitiesByVariantId = mapOf("var-1" to 2),
            onSelectVariant = {},
            modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_screen_padding))
        )
    }
}

private val previewVariants = listOf(
    CatalogVariant(
        variantId = "var-1",
        name = "500 г, мягкая упаковка",
        price = Money.ofMinor(8950L, CurrencyCode.RUB),
        stockState = CatalogStockState.InStock(12)
    ),
    CatalogVariant(
        variantId = "var-2",
        name = "1 кг, семейная упаковка",
        price = Money.ofMinor(16490L, CurrencyCode.RUB),
        stockState = CatalogStockState.OutOfStock
    ),
    CatalogVariant(
        variantId = "var-3",
        name = "250 г, безглютеновая серия с длинным названием",
        price = null,
        stockState = CatalogStockState.Unknown,
        hasFreshPrice = false
    )
)

@Preview(name = "ProductVariantSelector Light", widthDp = 390)
@Composable
private fun ProductVariantSelectorLightPreview() {
    OneKlassTheme(dark = false) {
        VariantSelectorPreviewContent(selectedId = "var-1", variants = previewVariants)
    }
}

@Preview(name = "ProductVariantSelector Dark", widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ProductVariantSelectorDarkPreview() {
    OneKlassTheme(dark = true) {
        VariantSelectorPreviewContent(selectedId = "var-1", variants = previewVariants)
    }
}
