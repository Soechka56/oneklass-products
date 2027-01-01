package ru.oneklass.products.feature.catalog.impl.presentation.product

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogMediaBadgesRow

private enum class HeroPhotoState {
    LOADING,
    SUCCESS,
    ERROR
}

@Composable
internal fun ProductTopBar(title: String, onBackClick: () -> Unit, modifier: Modifier = Modifier) {
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)
    val minHeight = dimensionResource(R.dimen.product_top_bar_min_height)
    val horizontalPad = dimensionResource(DsR.dimen.ds_compact_gap)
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
                        .padding(end = dimensionResource(DsR.dimen.ds_item_gap)),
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
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val corner = RoundedCornerShape(dimensionResource(DsR.dimen.ds_small_radius))
    val context = LocalContext.current
    var photoState by remember(normalizedUrl) {
        mutableStateOf(if (normalizedUrl == null) HeroPhotoState.ERROR else HeroPhotoState.LOADING)
    }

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
            if (normalizedUrl != null && photoState != HeroPhotoState.ERROR) {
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
                        photoState = when (state) {
                            is AsyncImagePainter.State.Success -> HeroPhotoState.SUCCESS
                            is AsyncImagePainter.State.Error -> HeroPhotoState.ERROR
                            else -> HeroPhotoState.LOADING
                        }
                    }
                )
            }
            when (photoState) {
                HeroPhotoState.LOADING -> CircularProgressIndicator(
                    modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                    strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke),
                    color = palette.muted
                )
                HeroPhotoState.ERROR -> ProductPhotoFallback()
                HeroPhotoState.SUCCESS -> Unit
            }
            CatalogMediaBadgesRow(
                isFinalPrice = isFinalPrice,
                isAdultOnly = isAdultOnly,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(dimensionResource(DsR.dimen.ds_tag_inset))
            )
        }
    }
}

@Composable
private fun ProductPhotoFallback() {
    Column(
        modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_screen_padding)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_compact_gap))
    ) {
        Icon(
            imageVector = Icons.Outlined.HideImage,
            contentDescription = null,
            modifier = Modifier.size(dimensionResource(R.dimen.product_media_placeholder_icon)),
            tint = palette.muted
        )
        Text(
            text = stringResource(R.string.catalog_media_no_photo),
            style = StoreType.subtitle.copy(fontWeight = FontWeight.Bold),
            color = palette.muted,
            textAlign = TextAlign.Center
        )
    }
}
