package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import ru.oneklass.products.core.designsystem.Quantity
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R

private const val PENDING_CONTROL_ALPHA = 0.55f
private const val FRACTION_BASELINE_SHIFT = 0.28f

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
    onIntent: (CatalogBrowseIntent) -> Unit,
    modifier: Modifier = Modifier,
    cachedAspectRatio: Float? = null,
    onAspectRatioResolved: ((String, Float) -> Unit)? = null,
    previewPainter: Painter? = null
) {
    val product = item.product
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val cardPadding = dimensionResource(R.dimen.browse_card_padding)
    val bodyGap = dimensionResource(R.dimen.browse_card_body_gap)
    val openCd = stringResource(R.string.browse_action_open_product_cd, product.name)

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
                    explicitAspectRatio = item.imageAspectRatio,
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
                    CatalogPriceRow(
                        priceDisplay = formatPriceSummary(product.priceSummary),
                        unit = item.unit
                    )
                    Text(
                        text = product.name,
                        style = StoreType.name,
                        color = palette.ink
                    )
                    CatalogStatusLine(status = tileStatusFor(actionState))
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
private fun CatalogTileMedia(
    productName: String,
    thumbnailUrl: String?,
    explicitAspectRatio: Float?,
    cachedAspectRatio: Float?,
    isFinalPrice: Boolean,
    isAdultOnly: Boolean,
    onAspectRatioResolved: ((String, Float) -> Unit)?,
    previewPainter: Painter?
) {
    val cleanUrl = thumbnailUrl?.trim()?.takeIf { it.isNotEmpty() }
    var loadFailed by remember(cleanUrl) { mutableStateOf(false) }
    val previewRatio = remember(previewPainter) {
        previewPainter?.intrinsicSize?.let { resolveClampedAspectRatio(it.width, it.height) }
    }
    var resolvedRatio by remember(cleanUrl, explicitAspectRatio, cachedAspectRatio, previewRatio) {
        mutableStateOf(explicitAspectRatio ?: cachedAspectRatio ?: previewRatio)
    }
    val effectiveRatio = resolvedRatio ?: DEFAULT_MEDIA_ASPECT_RATIO

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(effectiveRatio)
            .background(palette.surfaceSoft)
    ) {
        when {
            previewPainter != null -> {
                Image(
                    painter = previewPainter,
                    contentDescription = stringResource(R.string.browse_media_photo_cd, productName),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
            cleanUrl != null && !loadFailed -> {
                CatalogAsyncPhoto(
                    url = cleanUrl,
                    productName = productName,
                    onSuccess = { size ->
                        loadFailed = false
                        val ratio = resolveClampedAspectRatio(size.width, size.height)
                        if (ratio != null && explicitAspectRatio == null) {
                            resolvedRatio = ratio
                            onAspectRatioResolved?.invoke(cleanUrl, ratio)
                        }
                    },
                    onError = {
                        loadFailed = true
                        if (explicitAspectRatio == null) {
                            resolvedRatio = null
                        }
                    }
                )
            }
            else -> CatalogNoPhotoPlaceholder()
        }
        CatalogMediaBadges(isFinalPrice = isFinalPrice, isAdultOnly = isAdultOnly)
    }
}

@Composable
private fun CatalogAsyncPhoto(
    url: String,
    productName: String,
    onSuccess: (androidx.compose.ui.geometry.Size) -> Unit,
    onError: () -> Unit
) {
    val context = LocalPlatformContext.current
    val request = remember(context, url) {
        ImageRequest.Builder(context)
            .data(url)
            .crossfade(true)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = stringResource(R.string.browse_media_photo_cd, productName),
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Fit,
        onState = { state ->
            when (state) {
                is AsyncImagePainter.State.Success -> onSuccess(state.painter.intrinsicSize)
                is AsyncImagePainter.State.Error -> onError()
                else -> Unit
            }
        }
    )
}

@Composable
private fun CatalogNoPhotoPlaceholder() {
    val padding = dimensionResource(R.dimen.browse_media_fallback_padding)
    val iconSize = dimensionResource(R.dimen.browse_media_fallback_icon)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs), Alignment.CenterVertically)
    ) {
        Icon(
            imageVector = Icons.Outlined.ImageNotSupported,
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = palette.muted
        )
        Text(
            text = stringResource(R.string.browse_media_no_photo),
            style = StoreType.unit,
            color = palette.muted,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun CatalogMediaBadges(isFinalPrice: Boolean, isAdultOnly: Boolean) {
    if (!isFinalPrice && !isAdultOnly) return
    val inset = dimensionResource(DsR.dimen.ds_tag_inset)
    val padH = dimensionResource(R.dimen.browse_badge_padding_h)
    val padV = dimensionResource(R.dimen.browse_badge_padding_v)
    val radius = dimensionResource(R.dimen.browse_badge_radius)
    val shape = RoundedCornerShape(radius)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(inset),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        if (isFinalPrice) {
            Box(
                modifier = Modifier
                    .background(palette.primary, shape)
                    .padding(horizontal = padH, vertical = padV)
            ) {
                Text(
                    text = stringResource(R.string.browse_badge_final_price),
                    style = StoreType.tag,
                    color = palette.primaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Spacer(modifier = Modifier.size(dimensionResource(DsR.dimen.ds_line)))
        }
        if (isAdultOnly) {
            Box(
                modifier = Modifier
                    .background(palette.ink, shape)
                    .padding(horizontal = padH, vertical = padV)
            ) {
                Text(
                    text = stringResource(R.string.browse_badge_adult),
                    style = StoreType.tag,
                    color = palette.surface,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun CatalogPriceRow(priceDisplay: CatalogPriceDisplay, unit: String?) {
    val cleanUnit = unit?.trim()?.takeIf { it.isNotEmpty() }
    val gap = dimensionResource(R.dimen.browse_card_price_gap)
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
private fun CatalogPriceLabel(priceDisplay: CatalogPriceDisplay, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val mainSize = with(density) { dimensionResource(R.dimen.browse_price_text_size).toSp() }
    val rangeSize = with(density) { dimensionResource(R.dimen.browse_price_range_text_size).toSp() }
    val fractionSize = with(density) { dimensionResource(R.dimen.browse_price_fraction_size).toSp() }
    val currencySize = with(density) { dimensionResource(R.dimen.browse_price_currency_size).toSp() }

    when (priceDisplay) {
        CatalogPriceDisplay.Unavailable -> {
            Text(
                text = stringResource(R.string.browse_price_unavailable),
                modifier = modifier,
                style = StoreType.control,
                color = palette.muted
            )
        }
        is CatalogPriceDisplay.Exact -> {
            val amount = priceDisplay.amount
            val annotated = buildAnnotatedString {
                withStyle(SpanStyle(fontSize = mainSize, fontWeight = FontWeight.Bold)) {
                    append(amount.sign)
                    append(amount.integerPart)
                }
                if (amount.fractionPart != null) {
                    withStyle(SpanStyle(fontSize = mainSize, fontWeight = FontWeight.Bold)) {
                        append(',')
                    }
                    withStyle(
                        SpanStyle(
                            fontSize = fractionSize,
                            fontWeight = FontWeight.Bold,
                            baselineShift = BaselineShift(FRACTION_BASELINE_SHIFT)
                        )
                    ) {
                        append(amount.fractionPart)
                    }
                }
                withStyle(SpanStyle(fontSize = currencySize, fontWeight = FontWeight.Bold)) {
                    append(' ')
                    append(amount.currencySymbol)
                }
            }
            val cd = stringResource(R.string.browse_price_exact_cd, amount.fullText)
            Text(
                text = annotated,
                modifier = modifier.clearAndSetSemantics { contentDescription = cd },
                color = palette.ink,
                style = MaterialTheme.typography.titleMedium
            )
        }
        is CatalogPriceDisplay.Range -> {
            val text = if (priceDisplay.min.currencyCode == priceDisplay.max.currencyCode) {
                stringResource(
                    R.string.browse_price_range,
                    priceDisplay.min.decimalText,
                    priceDisplay.max.fullText
                )
            } else {
                stringResource(
                    R.string.browse_price_range,
                    priceDisplay.min.fullText,
                    priceDisplay.max.fullText
                )
            }
            val cd = stringResource(
                R.string.browse_price_range_cd,
                priceDisplay.min.fullText,
                priceDisplay.max.fullText
            )
            Text(
                text = text,
                modifier = modifier.clearAndSetSemantics { contentDescription = cd },
                color = palette.ink,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = rangeSize)
            )
        }
    }
}

@Composable
private fun CatalogStatusLine(status: CatalogTileStatus) {
    val labelRes = when (status) {
        CatalogTileStatus.IN_STOCK -> R.string.browse_status_in_stock
        CatalogTileStatus.OUT_OF_STOCK -> R.string.browse_status_out_of_stock
        CatalogTileStatus.UNKNOWN_STOCK -> R.string.browse_status_unknown
        CatalogTileStatus.PRICE_UNAVAILABLE -> R.string.browse_status_price_unavailable
        CatalogTileStatus.STALE_PRICE -> R.string.browse_status_stale
        CatalogTileStatus.LIMIT_REACHED -> R.string.browse_status_limit_reached
        CatalogTileStatus.NO_VARIANTS -> R.string.browse_status_no_variants
    }
    val textColor = when (status) {
        CatalogTileStatus.OUT_OF_STOCK,
        CatalogTileStatus.STALE_PRICE,
        CatalogTileStatus.PRICE_UNAVAILABLE,
        CatalogTileStatus.NO_VARIANTS -> palette.danger
        CatalogTileStatus.IN_STOCK,
        CatalogTileStatus.UNKNOWN_STOCK,
        CatalogTileStatus.LIMIT_REACHED -> palette.muted
    }
    Text(
        text = stringResource(labelRes),
        style = StoreType.unit,
        color = textColor
    )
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
            CatalogQuantityControl(
                productId = productId,
                productName = productName,
                action = actionState,
                onIntent = onIntent
            )
        }
        is CatalogTileActionState.MultiVariantChoice -> {
            val labelRes = when {
                actionState.canChoose -> R.string.browse_action_select_variant
                actionState.isStale -> R.string.browse_action_stale
                actionState.status == CatalogTileStatus.PRICE_UNAVAILABLE -> R.string.browse_action_price_unavailable
                else -> R.string.browse_action_unavailable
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
            val labelRes = when (actionState.status) {
                CatalogTileStatus.STALE_PRICE -> R.string.browse_action_stale
                CatalogTileStatus.PRICE_UNAVAILABLE -> R.string.browse_action_price_unavailable
                else -> R.string.browse_action_unavailable
            }
            CatalogTilePillButton(
                text = stringResource(labelRes),
                contentDescription = stringResource(labelRes),
                enabled = false,
                onClick = {}
            )
        }
    }
}

@Composable
private fun CatalogQuantityControl(
    productId: String,
    productName: String,
    action: CatalogTileActionState.SingleVariantQuantity,
    onIntent: (CatalogBrowseIntent) -> Unit
) {
    val pendingCd = stringResource(R.string.browse_action_pending_cd, productName)
    val spinnerSize = dimensionResource(R.dimen.browse_pending_spinner_size)
    val spinnerStroke = dimensionResource(R.dimen.browse_pending_spinner_stroke)
    val touch = dimensionResource(DsR.dimen.ds_touch)
    val boxModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = touch)
        .let { base ->
            if (action.isPending) {
                base.clearAndSetSemantics {
                    contentDescription = pendingCd
                    disabled()
                }
            } else {
                base
            }
        }

    Box(modifier = boxModifier, contentAlignment = Alignment.Center) {
        Quantity(
            count = action.quantity,
            available = action.canIncrease,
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
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (action.isPending) PENDING_CONTROL_ALPHA else 1f)
        )
        if (action.isPending) {
            // Quantity не имеет параметра enabled для кнопки «−», поэтому блокируем оба направления поверх него.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(spinnerSize),
                    color = palette.ink,
                    strokeWidth = spinnerStroke
                )
            }
        }
    }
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

private fun tileStatusFor(actionState: CatalogTileActionState): CatalogTileStatus = when (actionState) {
    is CatalogTileActionState.SingleVariantQuantity -> actionState.status
    is CatalogTileActionState.MultiVariantChoice -> actionState.status
    is CatalogTileActionState.Unavailable -> actionState.status
}
