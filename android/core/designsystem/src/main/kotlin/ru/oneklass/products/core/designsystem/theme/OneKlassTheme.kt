package ru.oneklass.products.core.designsystem.theme

import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R

private val localColors = staticCompositionLocalOf<StoreColors> { error("OneKlassTheme") }

/** Палитра для фирменных элементов за пределами Material. */
val palette: StoreColors @Composable get() = localColors.current

private val ptSans = FontFamily(
    Font(R.font.pt_sans_regular),
    Font(R.font.pt_sans_bold, FontWeight.Bold)
)

@Composable
private fun type(size: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = ptSans,
    fontSize = with(LocalDensity.current) { dimensionResource(size).toSp() },
    fontWeight = weight,
    fontFeatureSettings = "tnum"
)

/** Компактные подписи витрины в масштабе шрифта пользователя. */
object StoreType {
    val name @Composable get() = type(R.dimen.ds_catalog_name, FontWeight.Bold)
    val unit @Composable get() = type(R.dimen.ds_catalog_unit)
    val cents @Composable get() = type(R.dimen.ds_catalog_cents, FontWeight.Bold)
    val tag @Composable get() = type(R.dimen.ds_catalog_tag, FontWeight.Bold)
    val action @Composable get() = type(R.dimen.ds_catalog_action, FontWeight.Bold)
    val subtitle @Composable get() = type(R.dimen.ds_catalog_subtitle)
    val control @Composable get() = type(R.dimen.ds_catalog_control, FontWeight.Bold)
    val search @Composable get() = type(R.dimen.ds_catalog_search)
    val navLabel @Composable get() = type(R.dimen.ds_nav_label, FontWeight.Bold)
}

@Composable
private fun typography() = Typography(
    displayLarge = type(R.dimen.ds_code, FontWeight.Bold),
    displayMedium = type(R.dimen.ds_code, FontWeight.Bold),
    displaySmall = type(R.dimen.ds_code, FontWeight.Bold),
    headlineLarge = type(R.dimen.ds_heading, FontWeight.Bold),
    headlineMedium = type(R.dimen.ds_heading, FontWeight.Bold),
    headlineSmall = type(R.dimen.ds_heading, FontWeight.Bold),
    titleLarge = type(R.dimen.ds_title, FontWeight.Bold),
    titleMedium = type(R.dimen.ds_body, FontWeight.Bold),
    titleSmall = type(R.dimen.ds_label, FontWeight.Bold),
    bodyLarge = type(R.dimen.ds_body),
    bodyMedium = type(R.dimen.ds_label),
    bodySmall = type(R.dimen.ds_caption),
    labelLarge = type(R.dimen.ds_body, FontWeight.Bold),
    labelMedium = type(R.dimen.ds_label, FontWeight.Bold),
    labelSmall = type(R.dimen.ds_caption, FontWeight.Bold)
)

internal fun colorSchemeFor(dark: Boolean, colors: StoreColors = storeColorsFor(dark)): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = colors.primary,
        onPrimary = colors.primaryInk,
        primaryContainer = colors.primarySoft,
        onPrimaryContainer = colors.primary,
        secondary = colors.brand,
        onSecondary = colors.brandInk,
        secondaryContainer = colors.addBg,
        onSecondaryContainer = colors.addInk,
        background = colors.bg,
        onBackground = colors.ink,
        surface = colors.surface,
        scrim = colors.scrim,
        surfaceTint = colors.surface,
        surfaceVariant = colors.surfaceSoft,
        surfaceContainer = colors.surface,
        surfaceContainerHigh = colors.surfaceTint,
        onSurface = colors.ink,
        onSurfaceVariant = colors.muted,
        outline = colors.lineStrong,
        outlineVariant = colors.line,
        error = colors.danger,
        errorContainer = colors.dangerBg
    )
}

/** Тема магазина с независимым от системных настроек переключением режима. */
@Composable
fun OneKlassTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = storeColorsFor(dark)
    CompositionLocalProvider(localColors provides colors) {
        MaterialTheme(
            colorScheme = colorSchemeFor(dark, colors),
            shapes = Shapes(
                extraSmall = RoundedCornerShape(dimensionResource(R.dimen.ds_badge)),
                small = RoundedCornerShape(dimensionResource(R.dimen.ds_small_radius)),
                medium = RoundedCornerShape(dimensionResource(R.dimen.ds_radius))
            ),
            typography = typography(),
            content = content
        )
    }
}

@Composable
private fun ThemePalettePreviewContent() {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.padding(dimensionResource(R.dimen.ds_radius)),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.ds_badge))
        ) {
            Text("1К · Продукты", style = MaterialTheme.typography.titleLarge)
            Text("149,90 ₽", style = MaterialTheme.typography.bodyLarge)
            Text("Светлая / тёмная палитра", style = StoreType.subtitle, color = palette.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.ds_badge))) {
                Swatch(palette.brand)
                Swatch(palette.primary)
                Swatch(palette.surface)
                Swatch(palette.danger)
            }
        }
    }
}

@Composable
private fun Swatch(color: Color) {
    Surface(
        modifier = Modifier.size(dimensionResource(R.dimen.ds_radius)),
        color = color,
        shape = MaterialTheme.shapes.extraSmall,
        content = {}
    )
}

@Preview(name = "OneKlassTheme Light")
@Composable
private fun OneKlassThemeLightPreview() {
    OneKlassTheme(dark = false) {
        ThemePalettePreviewContent()
    }
}

@Preview(name = "OneKlassTheme Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OneKlassThemeDarkPreview() {
    OneKlassTheme(dark = true) {
        ThemePalettePreviewContent()
    }
}
