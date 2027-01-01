package ru.oneklass.products

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.account.AccountIntent
import ru.oneklass.products.account.AccountScreen
import ru.oneklass.products.account.AccountUiState
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme

@Composable
internal fun AppRoot(mode: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    AccountScreen(
        state = AccountUiState(themeMode = mode),
        onIntent = { intent ->
            if (intent is AccountIntent.ThemeSelected) {
                onSelect(intent.mode)
            }
        }
    )
}

@Preview(widthDp = 320, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(widthDp = 320, fontScale = 1.5f, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(widthDp = 840, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ThemePreview() {
    OneKlassTheme {
        AppRoot(mode = ThemeMode.SYSTEM, onSelect = {})
    }
}
