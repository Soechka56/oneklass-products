package ru.oneklass.products.core.designsystem.components

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette

/** Заголовок группы или секции экрана. */
@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.titleLarge
    )
}

/** Вспомогательная подпись приглушённым цветом. */
@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = palette.muted
    )
}

@Preview(name = "GroupTitle Light")
@Composable
private fun GroupTitleLightPreview() {
    OneKlassTheme(dark = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            GroupTitle(text = "Популярные товары")
        }
    }
}

@Preview(name = "GroupTitle Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun GroupTitleDarkPreview() {
    OneKlassTheme(dark = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            GroupTitle(text = "Популярные товары")
        }
    }
}

@Preview(name = "Hint Light")
@Composable
private fun HintLightPreview() {
    OneKlassTheme(dark = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Hint(text = "Доставка с 09:00 до 21:00")
        }
    }
}

@Preview(name = "Hint Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HintDarkPreview() {
    OneKlassTheme(dark = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Hint(text = "Доставка с 09:00 до 21:00")
        }
    }
}
