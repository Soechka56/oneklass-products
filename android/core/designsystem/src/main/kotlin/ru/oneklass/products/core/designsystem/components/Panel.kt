package ru.oneklass.products.core.designsystem.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette

/** Поверхность с тёплой рамкой и общим ритмом отступов. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val lineWidth = dimensionResource(R.dimen.ds_line)
    val panelPadding = dimensionResource(R.dimen.ds_panel_padding)
    val panelSpacing = dimensionResource(R.dimen.ds_section_gap)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(lineWidth, palette.line),
        shadowElevation = lineWidth
    ) {
        Column(
            modifier = Modifier.padding(panelPadding),
            verticalArrangement = Arrangement.spacedBy(panelSpacing),
            content = content
        )
    }
}

@Composable
private fun PanelPreviewContent() {
    Surface(color = MaterialTheme.colorScheme.background) {
        Panel(modifier = Modifier.padding(dimensionResource(R.dimen.ds_panel_padding))) {
            Text(
                text = "Заказ №1042",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Соберём за 15 минут",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
        }
    }
}

@Preview(name = "Panel Light")
@Composable
private fun PanelLightPreview() {
    OneKlassTheme(dark = false) {
        PanelPreviewContent()
    }
}

@Preview(name = "Panel Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PanelDarkPreview() {
    OneKlassTheme(dark = true) {
        PanelPreviewContent()
    }
}
