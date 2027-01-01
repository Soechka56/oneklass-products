package ru.oneklass.products.feature.picking.impl.presentation.assembly

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme

@Preview(name = "ShortageSheet Missing Reason Light", widthDp = 390)
@Composable
private fun ShortageSheetMissingReasonLightPreview() {
    OneKlassTheme(dark = false) {
        ShortageSheet(
            state = ShortageSheetUiState(
                taskId = "task-1042",
                lineId = "line-1",
                productName = "Молоко пастеризованное 3,2%, 1 л",
                sku = "10042",
                requiredQty = 2,
                factQty = 1,
                stockAvailable = false,
                selectedReason = null,
                uncheckedOtherLinesCount = 2,
                canSave = true
            ),
            onIntent = {}
        )
    }
}

@Preview(
    name = "ShortageSheet Missing Reason Dark",
    widthDp = 390,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun ShortageSheetMissingReasonDarkPreview() {
    OneKlassTheme(dark = true) {
        ShortageSheet(
            state = ShortageSheetUiState(
                taskId = "task-1042",
                lineId = "line-1",
                productName = "Молоко пастеризованное 3,2%, 1 л",
                sku = "10042",
                requiredQty = 2,
                factQty = 1,
                stockAvailable = false,
                selectedReason = null,
                validationError = "Укажите причину недобора.",
                uncheckedOtherLinesCount = 2,
                canSave = true
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "ShortageSheet Review Locked 320dp", widthDp = 320, fontScale = 1.5f)
@Composable
private fun ShortageSheetReviewLockedPreview() {
    OneKlassTheme(dark = false) {
        ShortageSheet(
            state = ShortageSheetUiState(
                taskId = "task-1042",
                lineId = "line-2",
                productName = "Хлеб пшеничный нарезной классический семейная упаковка 500 г",
                sku = "20089",
                requiredQty = 3,
                factQty = 1,
                selectedReason = ShortageReason.OUT_OF_STOCK,
                isAwaitingCustomerReview = true,
                canEdit = false,
                canSave = false
            ),
            onIntent = {}
        )
    }
}

@Preview(
    name = "ShortageSheet Submitting Dark 320dp",
    widthDp = 320,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun ShortageSheetSubmittingDarkPreview() {
    OneKlassTheme(dark = true) {
        ShortageSheet(
            state = ShortageSheetUiState(
                taskId = "task-1042",
                lineId = "line-3",
                productName = "Йогурт греческий натуральный 2%, стакан 180 г",
                sku = "30115",
                requiredQty = 4,
                factQty = 0,
                stockAvailable = true,
                selectedReason = ShortageReason.EXPIRED_BATCH,
                isSubmitting = true,
                canSave = false
            ),
            onIntent = {}
        )
    }
}
