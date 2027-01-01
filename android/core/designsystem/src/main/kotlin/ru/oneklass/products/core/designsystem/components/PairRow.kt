package ru.oneklass.products.core.designsystem.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ru.oneklass.products.core.designsystem.R
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette

// Локальное значение 8 dp (Space.sm из alpha): в main отсутствует ds_sm, а dimens.xml зафиксирован в OneKlassThemeTest.
private val pairRowSpacing = 8.dp

/**
 * Строка пары «подпись — значение» на всю ширину с равным распределением места между колонками.
 * Оба текста переносятся по строкам и не выталкивают друг друга за границы строки.
 */
@Composable
fun PairRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(pairRowSpacing)
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = palette.muted,
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.titleSmall
        )
    }
}

@Composable
private fun PairRowPreviewContent() {
    val gap = dimensionResource(R.dimen.ds_radius)
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(gap),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            PairRow(label = "Доставка", value = "Бесплатно")
            PairRow(
                label = "Ожидаемое время доставки курьером до двери",
                value = "Сегодня с 18:30 до 19:30, подъезд 2, домофон 42"
            )
            PairRow(
                label = "Идентификатор заказа",
                value = "OK-20261231-00001234567890ABCDEFGHIJKLMNOP"
            )
        }
    }
}

@Preview(name = "PairRow Light", widthDp = 320)
@Composable
private fun PairRowLightPreview() {
    OneKlassTheme(dark = false) {
        PairRowPreviewContent()
    }
}

@Preview(name = "PairRow Dark", widthDp = 320, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PairRowDarkPreview() {
    OneKlassTheme(dark = true) {
        PairRowPreviewContent()
    }
}
