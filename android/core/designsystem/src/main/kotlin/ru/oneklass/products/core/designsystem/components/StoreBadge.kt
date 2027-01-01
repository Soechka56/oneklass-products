package ru.oneklass.products.core.designsystem.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette

private data class StoreBadgeColors(val container: Color, val border: Color, val content: Color)

/** Единый компактный бейдж для карточек витрины, деталей товара и корзины. */
@Composable
fun StoreBadge(text: String, tone: StoreBadgeTone, modifier: Modifier = Modifier) {
    val colors = when (tone) {
        StoreBadgeTone.Primary -> StoreBadgeColors(palette.primary, palette.primary, palette.primaryInk)
        StoreBadgeTone.Accent -> StoreBadgeColors(palette.addBg, palette.addBorder, palette.addInk)
        StoreBadgeTone.Dark -> StoreBadgeColors(palette.ink, palette.ink, palette.surface)
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(dimensionResource(R.dimen.ds_badge_radius)),
        color = colors.container,
        border = BorderStroke(dimensionResource(R.dimen.ds_line), colors.border)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(
                horizontal = dimensionResource(R.dimen.ds_badge_padding_h),
                vertical = dimensionResource(R.dimen.ds_badge_padding_v)
            ),
            style = StoreType.tag,
            color = colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StoreBadgePreviewContent() {
    Surface(color = palette.bg) {
        Row(
            modifier = Modifier.padding(dimensionResource(R.dimen.ds_screen_padding)),
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.ds_compact_gap))
        ) {
            StoreBadge(text = "Финальная цена", tone = StoreBadgeTone.Primary)
            StoreBadge(text = "18+", tone = StoreBadgeTone.Dark)
            StoreBadge(text = "Скидка", tone = StoreBadgeTone.Accent)
        }
    }
}

@Preview(name = "StoreBadge Light")
@Composable
private fun StoreBadgeLightPreview() {
    OneKlassTheme(dark = false) {
        StoreBadgePreviewContent()
    }
}

@Preview(name = "StoreBadge Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StoreBadgeDarkPreview() {
    OneKlassTheme(dark = true) {
        StoreBadgePreviewContent()
    }
}
