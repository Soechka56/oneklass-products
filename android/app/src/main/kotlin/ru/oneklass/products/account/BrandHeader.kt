package ru.oneklass.products.account

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.R
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette

private const val DARK_LUMINANCE_THRESHOLD = 0.5f
private const val HEADER_ACTION_BG_ALPHA = 0.09f

@Composable
internal fun BrandHeader(
    modifier: Modifier = Modifier,
    onBackClick: (() -> Unit)? = null,
    onThemeClick: (() -> Unit)? = null,
    onProfileClick: (() -> Unit)? = null
) {
    // Определяем тёмную тему по фону палитры, чтобы не дублировать флаги темы и не хардкодить цвета.
    val isDark = palette.bg.luminance() < DARK_LUMINANCE_THRESHOLD
    val headerBackground = if (isDark) palette.surface else palette.brand
    val headerInk = if (isDark) palette.ink else palette.brandInk
    val badgeBackground = if (isDark) palette.brand else palette.surface
    // В тёмной теме красный знак на жёлтом бейдже даёт недостаточный контраст, поэтому берём brandInk.
    val badgeInk = if (isDark) palette.brandInk else palette.primary
    val actionBackground = headerInk.copy(alpha = HEADER_ACTION_BG_ALPHA)
    val horizontalPadding = dimensionResource(DesignR.dimen.ds_item_gap)
    val verticalPadding = dimensionResource(DesignR.dimen.ds_xs)
    val itemGap = dimensionResource(DesignR.dimen.ds_item_gap)
    val brandTitle = stringResource(R.string.account_brand_full)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = headerBackground,
        contentColor = headerInk
    ) {
        Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(itemGap)
            ) {
                if (onBackClick != null) {
                    HeaderIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        description = stringResource(R.string.account_header_back),
                        containerColor = actionBackground,
                        iconTint = headerInk,
                        onClick = onBackClick
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = verticalPadding)
                        .clearAndSetSemantics {
                            contentDescription = brandTitle
                            heading()
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(itemGap)
                ) {
                    BrandMonogramBadge(
                        background = badgeBackground,
                        tint = badgeInk
                    )
                    Text(
                        text = stringResource(R.string.account_brand_wordmark),
                        style = MaterialTheme.typography.titleMedium,
                        color = headerInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (onThemeClick != null || onProfileClick != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs))
                    ) {
                        if (onThemeClick != null) {
                            HeaderIconButton(
                                icon = Icons.Outlined.Brightness6,
                                description = stringResource(R.string.account_header_theme),
                                containerColor = actionBackground,
                                iconTint = headerInk,
                                onClick = onThemeClick
                            )
                        }
                        if (onProfileClick != null) {
                            HeaderIconButton(
                                icon = Icons.Outlined.Person,
                                description = stringResource(R.string.account_header_profile),
                                containerColor = actionBackground,
                                iconTint = headerInk,
                                onClick = onProfileClick
                            )
                        }
                    }
                }
            }
            HorizontalDivider(
                thickness = dimensionResource(DesignR.dimen.ds_thin),
                color = palette.primary
            )
        }
    }
}

@Composable
private fun BrandMonogramBadge(background: Color, tint: Color) {
    val badgeShape = RoundedCornerShape(dimensionResource(R.dimen.account_brand_badge_radius))
    Box(
        modifier = Modifier
            .size(
                width = dimensionResource(R.dimen.account_brand_badge_width),
                height = dimensionResource(R.dimen.account_brand_badge_height)
            )
            .background(color = background, shape = badgeShape),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.account_brand_monogram),
            contentDescription = null,
            modifier = Modifier.size(
                width = dimensionResource(R.dimen.account_brand_logo_width),
                height = dimensionResource(R.dimen.account_brand_logo_height)
            ),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(tint)
        )
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    description: String,
    containerColor: Color,
    iconTint: Color,
    onClick: () -> Unit
) {
    val touchSize = dimensionResource(DesignR.dimen.ds_touch)
    val visualSize = dimensionResource(R.dimen.account_header_action_visual)
    val iconSize = dimensionResource(DesignR.dimen.ds_nav_icon)
    val shape = MaterialTheme.shapes.small
    Box(
        modifier = Modifier
            .size(touchSize)
            .clip(shape)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(visualSize)
                .background(color = containerColor, shape = shape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = iconTint
            )
        }
    }
}

@Preview(name = "BrandHeader Light 390dp", widthDp = 390)
@Composable
private fun BrandHeaderLightPreview() {
    OneKlassTheme(dark = false) {
        BrandHeader(onThemeClick = {}, onProfileClick = {})
    }
}

@Preview(name = "BrandHeader Dark 390dp", widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun BrandHeaderDarkPreview() {
    OneKlassTheme(dark = true) {
        BrandHeader(onThemeClick = {}, onProfileClick = {})
    }
}

@Preview(name = "BrandHeader Light 320dp 1.5x", widthDp = 320, fontScale = 1.5f)
@Composable
private fun BrandHeaderCompactLargeFontLightPreview() {
    OneKlassTheme(dark = false) {
        BrandHeader(onBackClick = {}, onProfileClick = {})
    }
}

@Preview(
    name = "BrandHeader Dark 320dp 1.5x",
    widthDp = 320,
    fontScale = 1.5f,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun BrandHeaderCompactLargeFontDarkPreview() {
    OneKlassTheme(dark = true) {
        BrandHeader(onBackClick = {}, onThemeClick = {}, onProfileClick = {})
    }
}
