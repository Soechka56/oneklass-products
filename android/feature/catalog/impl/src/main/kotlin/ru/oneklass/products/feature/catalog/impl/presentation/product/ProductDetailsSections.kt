package ru.oneklass.products.feature.catalog.impl.presentation.product

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import ru.oneklass.products.core.designsystem.GroupTitle
import ru.oneklass.products.core.designsystem.Hint
import ru.oneklass.products.core.designsystem.PairRow
import ru.oneklass.products.core.designsystem.Panel
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R

@Composable
internal fun ProductTopBar(title: String, onBackClick: () -> Unit, modifier: Modifier = Modifier) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val touchTarget = dimensionResource(DesignR.dimen.ds_touch)
    val minHeight = dimensionResource(R.dimen.product_top_bar_min_height)
    val horizontalPad = dimensionResource(R.dimen.product_compact_gap)
    val insets = WindowInsets.statusBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = palette.surface
    ) {
        Column(modifier = Modifier.windowInsetsPadding(insets)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight)
                    .padding(horizontal = horizontalPad),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.sizeIn(minWidth = touchTarget, minHeight = touchTarget)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.product_back_description),
                        tint = palette.ink
                    )
                }
                Text(
                    text = title,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = dimensionResource(R.dimen.product_item_gap)),
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            HorizontalDivider(thickness = lineWidth, color = palette.line)
        }
    }
}

@Composable
internal fun ProductHeroPhotoPanel(
    productName: String,
    thumbnailUrl: String?,
    isFinalPrice: Boolean,
    isAdultOnly: Boolean,
    modifier: Modifier = Modifier
) {
    val normalizedUrl = thumbnailUrl?.trim()?.takeIf { it.isNotEmpty() }
    val minHeight = dimensionResource(R.dimen.product_media_min_height)
    val maxHeight = dimensionResource(R.dimen.product_media_max_height)
    val mediaPad = dimensionResource(R.dimen.product_media_padding)
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val corner = RoundedCornerShape(dimensionResource(DesignR.dimen.ds_small_radius))
    val context = LocalContext.current
    var imageLoaded by remember(normalizedUrl) { mutableStateOf(false) }

    Panel(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight, max = maxHeight)
                .clip(corner)
                .background(palette.surfaceSoft, corner)
                .border(lineWidth, palette.line, corner),
            contentAlignment = Alignment.Center
        ) {
            if (!imageLoaded) {
                ProductPhotoFallback()
            }
            if (normalizedUrl != null) {
                val request = remember(normalizedUrl, context) {
                    ImageRequest.Builder(context)
                        .data(normalizedUrl)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.product_photo_description, productName),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = minHeight, max = maxHeight)
                        .padding(mediaPad),
                    contentScale = ContentScale.Fit,
                    onState = { state ->
                        imageLoaded = state is AsyncImagePainter.State.Success
                    }
                )
            }
            if (isFinalPrice || isAdultOnly) {
                ProductMediaBadges(
                    isFinalPrice = isFinalPrice,
                    isAdultOnly = isAdultOnly,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(dimensionResource(R.dimen.product_item_gap))
                )
            }
        }
    }
}

@Composable
private fun ProductPhotoFallback() {
    Column(
        modifier = Modifier.padding(dimensionResource(R.dimen.product_screen_padding)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.product_compact_gap))
    ) {
        Icon(
            imageVector = Icons.Outlined.HideImage,
            contentDescription = null,
            modifier = Modifier.size(dimensionResource(R.dimen.product_media_placeholder_icon)),
            tint = palette.muted
        )
        Text(
            text = stringResource(R.string.product_photo_placeholder),
            style = StoreType.subtitle.copy(fontWeight = FontWeight.Bold),
            color = palette.muted,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProductMediaBadges(isFinalPrice: Boolean, isAdultOnly: Boolean, modifier: Modifier = Modifier) {
    val gap = dimensionResource(R.dimen.product_compact_gap)
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        if (isFinalPrice) {
            ProductTag(
                text = stringResource(R.string.product_badge_final_price),
                containerColor = palette.primary,
                borderColor = palette.primary,
                contentColor = palette.primaryInk
            )
        }
        if (isAdultOnly) {
            ProductTag(
                text = stringResource(R.string.product_badge_adult),
                containerColor = palette.addBg,
                borderColor = palette.addBorder,
                contentColor = palette.addInk
            )
        }
    }
}

@Composable
private fun ProductTag(text: String, containerColor: Color, borderColor: Color, contentColor: Color) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor,
        border = BorderStroke(dimensionResource(DesignR.dimen.ds_line), borderColor)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(
                horizontal = dimensionResource(R.dimen.product_badge_padding_h),
                vertical = dimensionResource(R.dimen.product_badge_padding_v)
            ),
            style = StoreType.tag,
            color = contentColor
        )
    }
}

@Composable
internal fun ProductMainInfoPanel(
    snapshot: ProductDetailsSnapshot,
    selectedVariantId: String?,
    quantitiesByVariantId: Map<String, Int>,
    onSelectVariant: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val info = snapshot.normalizedInfo
    val product = snapshot.product
    val compactGap = dimensionResource(R.dimen.product_compact_gap)
    val itemGap = dimensionResource(R.dimen.product_item_gap)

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
        ProductAvailabilityBanner(kind = snapshot.availabilityKind)
        if (snapshot.showStaleBanner) {
            ProductInfoNotice(
                text = stringResource(R.string.product_price_stale_note),
                containerColor = palette.addBg,
                borderColor = palette.addBorder,
                contentColor = palette.addInk
            )
        } else if (snapshot.showUnconfirmedPriceNote) {
            ProductInfoNotice(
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

        if (snapshot.showVariantSelector) {
            Spacer(modifier = Modifier.height(compactGap))
            ProductVariantSelector(
                variants = product.variants,
                selectedVariantId = selectedVariantId,
                productAvailability = product.availability,
                quantitiesByVariantId = quantitiesByVariantId,
                isStale = snapshot.showStaleBanner,
                onSelectVariant = onSelectVariant
            )
        }

        Spacer(modifier = Modifier.height(compactGap))
        Column(verticalArrangement = Arrangement.spacedBy(itemGap)) {
            GroupTitle(text = stringResource(R.string.product_details_title))
            PairRow(
                label = stringResource(R.string.product_row_availability),
                value = availabilityLabel(snapshot.availabilityKind)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProductPriceBlock(priceDisplay: ProductPriceDisplay, unitLabel: String?) {
    val itemGap = dimensionResource(R.dimen.product_item_gap)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(itemGap),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.product_compact_gap) / 2),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        val priceStyle = MaterialTheme.typography.headlineMedium
        when (priceDisplay) {
            is ProductPriceDisplay.Exact -> Text(
                text = formatAnnotatedMoney(priceDisplay.money, priceStyle),
                style = priceStyle,
                color = if (priceDisplay.isFresh) palette.ink else palette.muted
            )
            is ProductPriceDisplay.Range -> Text(
                text = stringResource(
                    R.string.product_price_range,
                    ProductMoneyFormatter.formatPlain(priceDisplay.min),
                    ProductMoneyFormatter.formatPlain(priceDisplay.max)
                ),
                style = MaterialTheme.typography.titleLarge,
                color = palette.ink
            )
            ProductPriceDisplay.Unconfirmed -> Text(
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
private fun ProductAvailabilityBanner(kind: ProductAvailabilityKind) {
    val banner = when (kind) {
        ProductAvailabilityKind.IN_STOCK -> BannerColors(
            icon = Icons.Outlined.CheckCircle,
            container = palette.surfaceTint,
            border = palette.lineStrong,
            content = palette.ink
        )
        ProductAvailabilityKind.OUT_OF_STOCK,
        ProductAvailabilityKind.PRODUCT_UNAVAILABLE,
        ProductAvailabilityKind.NO_VARIANTS -> BannerColors(
            icon = Icons.Outlined.Block,
            container = palette.dangerBg,
            border = palette.dangerBg,
            content = palette.danger
        )
        ProductAvailabilityKind.UNKNOWN,
        ProductAvailabilityKind.STALE -> BannerColors(
            icon = Icons.Outlined.WarningAmber,
            container = palette.addBg,
            border = palette.addBorder,
            content = palette.addInk
        )
    }
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    Surface(
        shape = MaterialTheme.shapes.small,
        color = banner.container,
        border = BorderStroke(lineWidth, banner.border)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = dimensionResource(R.dimen.product_info_block_padding),
                vertical = dimensionResource(R.dimen.product_compact_gap)
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.product_compact_gap))
        ) {
            Icon(
                imageVector = banner.icon,
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(R.dimen.product_status_icon)),
                tint = banner.content
            )
            Text(
                text = availabilityLabel(kind),
                style = MaterialTheme.typography.titleSmall,
                color = banner.content
            )
        }
    }
}

private data class BannerColors(val icon: ImageVector, val container: Color, val border: Color, val content: Color)

@Composable
private fun ProductInfoNotice(text: String, containerColor: Color, borderColor: Color, contentColor: Color) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        border = BorderStroke(lineWidth, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(dimensionResource(R.dimen.product_info_block_padding)),
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.product_item_gap)),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProductNutritionPanel(section: NormalizedNutritionSection, modifier: Modifier = Modifier) {
    val compactGap = dimensionResource(R.dimen.product_compact_gap)
    val minCellWidth = dimensionResource(R.dimen.product_nutrition_min_cell_width)
    val cellPadding = dimensionResource(R.dimen.product_nutrition_cell_padding)
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)

    Panel(modifier = modifier) {
        GroupTitle(text = stringResource(R.string.product_nutrition_title))
        section.basisLabel?.let { basis ->
            Hint(text = basis)
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(compactGap),
            verticalArrangement = Arrangement.spacedBy(compactGap)
        ) {
            section.items.forEach { item ->
                val label = when (item.kind) {
                    NutritionKind.CALORIES -> stringResource(R.string.product_nutrition_calories)
                    NutritionKind.PROTEIN -> stringResource(R.string.product_nutrition_protein)
                    NutritionKind.FAT -> stringResource(R.string.product_nutrition_fat)
                    NutritionKind.CARBS -> stringResource(R.string.product_nutrition_carbs)
                }
                Surface(
                    modifier = Modifier.sizeIn(minWidth = minCellWidth),
                    shape = MaterialTheme.shapes.small,
                    color = palette.surfaceTint,
                    border = BorderStroke(lineWidth, palette.line)
                ) {
                    Column(
                        modifier = Modifier.padding(cellPadding),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_thin))
                    ) {
                        Text(
                            text = item.value,
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.ink,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = label,
                            style = StoreType.subtitle,
                            color = palette.muted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProductExpandableInfoPanel(
    title: String,
    initiallyExpanded: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    val touchTarget = dimensionResource(DesignR.dimen.ds_touch)
    val stateText = stringResource(
        if (expanded) R.string.product_section_expanded else R.string.product_section_collapsed
    )

    Panel(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = touchTarget)
                .clip(MaterialTheme.shapes.small)
                .semantics { stateDescription = stateText }
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = dimensionResource(R.dimen.product_compact_gap)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.product_item_gap))
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = palette.muted
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(
                    start = dimensionResource(R.dimen.product_compact_gap),
                    end = dimensionResource(R.dimen.product_compact_gap),
                    bottom = dimensionResource(R.dimen.product_compact_gap)
                ),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.product_item_gap))
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun availabilityLabel(kind: ProductAvailabilityKind): String = stringResource(
    when (kind) {
        ProductAvailabilityKind.IN_STOCK -> R.string.product_stock_in_stock
        ProductAvailabilityKind.OUT_OF_STOCK -> R.string.product_stock_out_of_stock
        ProductAvailabilityKind.UNKNOWN -> R.string.product_stock_unknown
        ProductAvailabilityKind.PRODUCT_UNAVAILABLE -> R.string.product_stock_product_unavailable
        ProductAvailabilityKind.NO_VARIANTS -> R.string.product_stock_no_variants
        ProductAvailabilityKind.STALE -> R.string.product_stock_stale_status
    }
)

@Composable
internal fun availabilityTextColor(kind: ProductAvailabilityKind): Color = when (kind) {
    ProductAvailabilityKind.IN_STOCK -> palette.ink
    ProductAvailabilityKind.OUT_OF_STOCK,
    ProductAvailabilityKind.PRODUCT_UNAVAILABLE,
    ProductAvailabilityKind.NO_VARIANTS -> palette.danger
    ProductAvailabilityKind.UNKNOWN,
    ProductAvailabilityKind.STALE -> palette.addInk
}
