package ru.oneklass.products.core.designsystem.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme

@PreviewTest
@Preview(name = "Light", widthDp = 178, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Dark", widthDp = 178, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun quantityStates() {
    OneKlassTheme {
        Surface {
            Column {
                Quantity(count = 0, onChange = {})
                Quantity(count = 2, onChange = {})
                Quantity(count = 0, onChange = {}, available = false)
                Quantity(count = 2, onChange = {}, available = false)
            }
        }
    }
}
