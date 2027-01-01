package ru.oneklass.products.feature.catalog.impl.presentation.browse

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R
import ru.oneklass.products.feature.catalog.impl.presentation.shared.CatalogMediaBadgesRow
import ru.oneklass.products.feature.catalog.impl.presentation.shared.DEFAULT_MEDIA_ASPECT_RATIO
import ru.oneklass.products.feature.catalog.impl.presentation.shared.resolveClampedAspectRatio

@Composable
internal fun CatalogTileMedia(
    productName: String,
    thumbnailUrl: String?,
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
    // Не включаем cachedAspectRatio в ключ remember, чтобы запись в LRU-кэш не пересоздавала состояние плитки.
    var resolvedRatio by remember(cleanUrl, previewRatio) {
        mutableStateOf(cachedAspectRatio ?: previewRatio)
    }
    val effectiveRatio = resolvedRatio ?: cachedAspectRatio ?: DEFAULT_MEDIA_ASPECT_RATIO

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
                        if (ratio != null) {
                            resolvedRatio = ratio
                            onAspectRatioResolved?.invoke(cleanUrl, ratio)
                        }
                    },
                    onError = {
                        loadFailed = true
                        resolvedRatio = null
                    }
                )
            }
            else -> CatalogNoPhotoPlaceholder()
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
    val padding = dimensionResource(DsR.dimen.ds_screen_padding)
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
            text = stringResource(R.string.catalog_media_no_photo),
            style = StoreType.unit,
            color = palette.muted,
            textAlign = TextAlign.Center
        )
    }
}
