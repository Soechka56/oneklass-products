package ru.oneklass.products.account

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.R
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.StoreId

@Composable
private fun StoreSheetPreviewFrame(state: StoreChoiceUiState) {
    val topRadius = dimensionResource(R.dimen.account_sheet_top_radius)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.scrim)
            .padding(top = dimensionResource(DesignR.dimen.ds_screen_padding)),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(topStart = topRadius, topEnd = topRadius),
            color = palette.surface,
            contentColor = palette.ink
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .padding(vertical = dimensionResource(DesignR.dimen.ds_panel_padding))
                        .width(dimensionResource(R.dimen.account_sheet_handle_width))
                        .height(dimensionResource(R.dimen.account_sheet_handle_height))
                        .background(color = palette.lineStrong, shape = CircleShape)
                )
                StoreChoiceSheetContent(state = state, onIntent = {})
            }
        }
    }
}

private fun sampleStores() = listOf(
    StoreOption(
        id = StoreId("store-1"),
        name = "Пример точки №1",
        address = "Пример адреса",
        hours = "08:00–22:00"
    ),
    StoreOption(
        id = StoreId("store-2"),
        name = "Пример точки №2"
    )
)

@Preview(name = "StoreChoice Light 390dp", widthDp = 390)
@Composable
private fun StoreChoiceLightPreview() {
    OneKlassTheme(dark = false) {
        StoreSheetPreviewFrame(
            StoreChoiceUiState(stores = sampleStores(), selectedStoreId = StoreId("store-1"))
        )
    }
}

@Preview(name = "StoreChoice Dark 390dp", widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StoreChoiceDarkPreview() {
    OneKlassTheme(dark = true) {
        StoreSheetPreviewFrame(
            StoreChoiceUiState(stores = sampleStores(), selectedStoreId = StoreId("store-2"))
        )
    }
}

@Preview(name = "StoreChoice Long Text 320dp 1.5x", widthDp = 320, fontScale = 1.5f)
@Composable
private fun StoreChoiceLongTextPreview() {
    OneKlassTheme(dark = false) {
        StoreSheetPreviewFrame(
            StoreChoiceUiState(
                stores = listOf(
                    StoreOption(
                        id = StoreId("store-long"),
                        name = "Очень длинное демонстрационное название магазина для проверки переноса строк",
                        address = "Пример длинного адреса без привязки к реальной карте",
                        hours = "Ежедневно 08:00–23:00"
                    )
                ),
                selectedStoreId = StoreId("store-long")
            )
        )
    }
}

@Preview(name = "StoreChoice Loading 320dp", widthDp = 320)
@Composable
private fun StoreChoiceLoadingPreview() {
    OneKlassTheme(dark = false) {
        StoreSheetPreviewFrame(StoreChoiceUiState(isLoading = true))
    }
}

@Preview(name = "StoreChoice Empty Dark 320dp", widthDp = 320, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StoreChoiceEmptyDarkPreview() {
    OneKlassTheme(dark = true) {
        StoreSheetPreviewFrame(StoreChoiceUiState(stores = emptyList()))
    }
}

@Preview(name = "StoreChoice Error Light 320dp", widthDp = 320)
@Composable
private fun StoreChoiceErrorPreview() {
    OneKlassTheme(dark = false) {
        StoreSheetPreviewFrame(
            StoreChoiceUiState(errorMessage = "Не удалось загрузить список магазинов. Попробуйте позже.")
        )
    }
}
