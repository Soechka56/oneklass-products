package ru.oneklass.products.core.designsystem.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme

/** Основная кнопка действия с минимальной зоной нажатия 48 dp. */
@Composable
fun Action(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = dimensionResource(R.dimen.ds_touch)),
        enabled = enabled,
        shape = MaterialTheme.shapes.small
    ) {
        Text(title, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ActionPreviewContent() {
    val gap = dimensionResource(R.dimen.ds_radius)
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.padding(gap),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            Action(title = "Оформить заказ", onClick = {}, enabled = true)
            Action(title = "Недоступно", onClick = {}, enabled = false)
        }
    }
}

@Preview(name = "Action Light")
@Composable
private fun ActionLightPreview() {
    OneKlassTheme(dark = false) {
        ActionPreviewContent()
    }
}

@Preview(name = "Action Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ActionDarkPreview() {
    OneKlassTheme(dark = true) {
        ActionPreviewContent()
    }
}
