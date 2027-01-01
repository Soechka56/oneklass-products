package ru.oneklass.products.feature.picking.impl.presentation.assembly

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus

private const val SAMPLE_FIFTEEN_LINES = 15
private const val SAMPLE_WIDE_LINES = 5

private fun sampleFifteenLines(): List<PickingLineUi> = List(SAMPLE_FIFTEEN_LINES) { index ->
    val number = index + 1
    when (index) {
        0 -> PickingLineUi(
            lineId = "line-$number",
            productName = "Молоко пастеризованное 3,2%, 1 л (две подтверждённые упаковки после отклонённого скана)",
            sku = "10042",
            batchLabel = "10042-А",
            batchExpiryLabel = "12.01.2027",
            availableStockQty = 14,
            requiredQty = 3,
            pickedQty = 2
        )
        1 -> PickingLineUi(
            lineId = "line-$number",
            productName = "Йогурт греческий натуральный 2%, 180 г",
            sku = "10043",
            batchLabel = "10043-Б",
            batchExpiryLabel = "25.12.2026",
            batchIsExpired = true,
            availableStockQty = 0,
            requiredQty = 2,
            pickedQty = 0,
            shortageReason = ShortageReason.EXPIRED_BATCH
        )
        2 -> PickingLineUi(
            lineId = "line-$number",
            productName = "Батон нарезной классический в упаковке, 400 г",
            sku = "10044",
            batchLabel = "10044-А",
            batchExpiryLabel = "04.01.2027",
            availableStockQty = 9,
            requiredQty = 1,
            pickedQty = 1
        )
        else -> PickingLineUi(
            lineId = "line-$number",
            productName = "Товар позиции № $number для проверки длинной прокрутки списка сборки",
            sku = "20${number.toString().padStart(3, '0')}",
            availableStockQty = 10,
            requiredQty = 1,
            pickedQty = if (index % 2 == 0) 1 else 0
        )
    }
}

@Preview(name = "Task Scanning 15 Lines Light", widthDp = 390, heightDp = 820)
@Composable
private fun PickingTaskScanningLightPreview() {
    OneKlassTheme(dark = false) {
        PickingTaskScreen(
            state = PickingTaskUiState(
                taskId = "t-1042",
                orderNumber = "1042",
                storeLabel = "Точка на ул. Баумана, 12",
                status = OrderStatus.Picking,
                fulfillmentType = FulfillmentType.PICKUP,
                claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
                lines = sampleFifteenLines(),
                canScan = true,
                barcodeDraft = "2000000100421",
                scanFeedback = ScanFeedbackUi.PackCounted(
                    productName = "Молоко пастеризованное 3,2%, 1 л",
                    confirmedPickedQty = 2,
                    requiredQty = 3
                ),
                finishAction = FinishActionUiState(
                    kind = FinishActionKind.SEND_FOR_REVIEW,
                    enabled = false,
                    disabledReason = "Проверьте все оставшиеся позиции перед завершением."
                )
            ),
            onIntent = {}
        )
    }
}

@Preview(
    name = "Task Expired Batch Dark",
    widthDp = 390,
    heightDp = 820,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PickingTaskExpiredBatchDarkPreview() {
    OneKlassTheme(dark = true) {
        PickingTaskScreen(
            state = PickingTaskUiState(
                taskId = "t-1042",
                orderNumber = "1042",
                storeLabel = "Точка на ул. Баумана, 12",
                status = OrderStatus.Picking,
                fulfillmentType = FulfillmentType.PICKUP,
                claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
                lines = sampleFifteenLines().take(3),
                canScan = true,
                scanFeedback = ScanFeedbackUi.ExpiredBatch(
                    productName = "Йогурт греческий натуральный 2%",
                    batchLabel = "10043-Б",
                    expiryLabel = "25.12.2026"
                )
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Task 599dp Light", widthDp = 599, heightDp = 700)
@Composable
private fun PickingTask599Preview() {
    OneKlassTheme(dark = false) {
        PickingTaskScreen(
            state = PickingTaskUiState(
                taskId = "t-1042",
                orderNumber = "1042",
                storeLabel = "Точка № 1",
                status = OrderStatus.Picking,
                fulfillmentType = FulfillmentType.PICKUP,
                claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
                lines = sampleFifteenLines().take(4),
                canScan = true,
                scanFeedback = ScanFeedbackUi.WrongBarcode(
                    reason = WrongBarcodeReason.NOT_IN_ORDER,
                    barcode = "4600000000001"
                )
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Task 600dp Wide Light", widthDp = 600, heightDp = 700)
@Composable
private fun PickingTask600Preview() {
    OneKlassTheme(dark = false) {
        PickingTaskScreen(
            state = PickingTaskUiState(
                taskId = "t-1042",
                orderNumber = "1042",
                storeLabel = "Точка № 1",
                status = OrderStatus.Picking,
                fulfillmentType = FulfillmentType.PICKUP,
                claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
                lines = sampleFifteenLines().take(SAMPLE_WIDE_LINES),
                canScan = true,
                scanFeedback = ScanFeedbackUi.ExtraItem(
                    productName = "Батон нарезной",
                    confirmedPickedQty = 1,
                    requiredQty = 1
                )
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Task Pending Claim 320dp 1.5x", widthDp = 320, heightDp = 720, fontScale = 1.5f)
@Composable
private fun PickingTaskPendingClaimPreview() {
    OneKlassTheme(dark = false) {
        PickingTaskScreen(
            state = PickingTaskUiState(
                taskId = "t-1043",
                orderNumber = "1043",
                status = OrderStatus.Placed,
                fulfillmentType = FulfillmentType.DELIVERY,
                claimState = PickingClaimState.PENDING,
                canClaim = false,
                lines = sampleFifteenLines().take(2)
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Task Claim Conflict Dark", widthDp = 390, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PickingTaskConflictDarkPreview() {
    OneKlassTheme(dark = true) {
        PickingTaskScreen(
            state = PickingTaskUiState(
                taskId = "t-1044",
                orderNumber = "1044",
                status = OrderStatus.Picking,
                fulfillmentType = FulfillmentType.PICKUP,
                claimState = PickingClaimState.CLAIMED_BY_OTHER,
                claimErrorMessage = "Задание было закреплено за другим сотрудником.",
                lines = sampleFifteenLines().take(2)
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Task Awaiting Review Light", widthDp = 390, heightDp = 640)
@Composable
private fun PickingTaskAwaitingReviewPreview() {
    OneKlassTheme(dark = false) {
        PickingTaskScreen(
            state = PickingTaskUiState(
                taskId = "t-1045",
                orderNumber = "1045",
                status = OrderStatus.NeedsReview,
                fulfillmentType = FulfillmentType.PICKUP,
                claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
                lines = sampleFifteenLines().take(2)
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Task Pickup Code Error Light", widthDp = 390, heightDp = 680)
@Composable
private fun PickingTaskPickupErrorPreview() {
    OneKlassTheme(dark = false) {
        PickingTaskScreen(
            state = PickingTaskUiState(
                taskId = "t-1046",
                orderNumber = "1046",
                status = OrderStatus.Ready,
                fulfillmentType = FulfillmentType.PICKUP,
                claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
                lines = sampleFifteenLines().take(2),
                handover = PickingHandoverUiState(
                    canVerifyPickupCode = true,
                    verificationError = "Неверный код выдачи. Проверьте цифры у покупателя."
                )
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Task Pickup Forbidden Dark", widthDp = 390, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PickingTaskPickupForbiddenDarkPreview() {
    OneKlassTheme(dark = true) {
        PickingTaskScreen(
            state = PickingTaskUiState(
                taskId = "t-1047",
                orderNumber = "1047",
                status = OrderStatus.Ready,
                fulfillmentType = FulfillmentType.PICKUP,
                claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
                lines = sampleFifteenLines().take(2),
                handover = PickingHandoverUiState(
                    canVerifyPickupCode = false,
                    pickupBlockedReason = "Выдача запрещена политикой доступа для текущей сессии."
                )
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Task Partner Delivery Light", widthDp = 390, heightDp = 640)
@Composable
private fun PickingTaskPartnerDeliveryPreview() {
    OneKlassTheme(dark = false) {
        PickingTaskScreen(
            state = PickingTaskUiState(
                taskId = "t-1048",
                orderNumber = "1048",
                status = OrderStatus.InDelivery,
                fulfillmentType = FulfillmentType.DELIVERY,
                claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
                lines = sampleFifteenLines().take(2),
                handover = PickingHandoverUiState(
                    partnerClaimId = "PARTNER-40812",
                    partnerStatusLabel = "В пути",
                    canHandoverToPartner = false
                )
            ),
            onIntent = {}
        )
    }
}
