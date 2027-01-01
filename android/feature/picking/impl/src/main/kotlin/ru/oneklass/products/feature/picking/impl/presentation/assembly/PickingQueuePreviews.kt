package ru.oneklass.products.feature.picking.impl.presentation.assembly

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.OrderStatus

private fun sampleQueueItems(): List<PickingQueueItemUi> = listOf(
    PickingQueueItemUi(
        taskId = "t-1042",
        orderNumber = "1042",
        status = OrderStatus.Placed,
        fulfillmentType = FulfillmentType.PICKUP,
        lineCount = 3,
        claimState = PickingClaimState.AVAILABLE,
        primaryAction = PickingQueueActionUi(PickingQueueActionKind.CLAIM)
    ),
    PickingQueueItemUi(
        taskId = "t-1043",
        orderNumber = "1043",
        status = OrderStatus.Placed,
        fulfillmentType = FulfillmentType.DELIVERY,
        lineCount = 5,
        claimState = PickingClaimState.PENDING,
        primaryAction = PickingQueueActionUi(PickingQueueActionKind.CLAIM, enabled = false)
    ),
    PickingQueueItemUi(
        taskId = "t-1044",
        orderNumber = "1044",
        status = OrderStatus.Picking,
        fulfillmentType = FulfillmentType.PICKUP,
        lineCount = 2,
        claimState = PickingClaimState.CLAIMED_BY_OTHER,
        primaryAction = PickingQueueActionUi(PickingQueueActionKind.CLAIM, enabled = false)
    ),
    PickingQueueItemUi(
        taskId = "t-1045",
        orderNumber = "1045",
        status = OrderStatus.NeedsReview,
        fulfillmentType = FulfillmentType.DELIVERY,
        lineCount = 4,
        claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
        primaryAction = PickingQueueActionUi(PickingQueueActionKind.OPEN_TASK)
    ),
    PickingQueueItemUi(
        taskId = "t-1046",
        orderNumber = "1046",
        status = OrderStatus.Ready,
        fulfillmentType = FulfillmentType.PICKUP,
        lineCount = null,
        claimState = PickingClaimState.CLAIMED_BY_CURRENT_EMPLOYEE,
        primaryAction = PickingQueueActionUi(PickingQueueActionKind.OPEN_HANDOVER)
    )
)

@Preview(name = "Queue Populated Light 390dp", widthDp = 390, heightDp = 760)
@Composable
private fun PickingQueueLightPreview() {
    OneKlassTheme(dark = false) {
        PickingQueueScreen(
            state = PickingQueueUiState(
                storeLabel = "Точка на ул. Баумана, 12",
                content = PickingQueueContentState.Ready(sampleQueueItems())
            ),
            onIntent = {}
        )
    }
}

@Preview(
    name = "Queue Populated Dark 390dp",
    widthDp = 390,
    heightDp = 760,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PickingQueueDarkPreview() {
    OneKlassTheme(dark = true) {
        PickingQueueScreen(
            state = PickingQueueUiState(
                storeLabel = "Точка на ул. Баумана, 12",
                content = PickingQueueContentState.Ready(sampleQueueItems())
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Queue Narrow 320dp 1.5x", widthDp = 320, heightDp = 700, fontScale = 1.5f)
@Composable
private fun PickingQueueLongTextPreview() {
    OneKlassTheme(dark = false) {
        PickingQueueScreen(
            state = PickingQueueUiState(
                storeLabel = "Учебный продуктовый магазин на проспекте Победы, корпус 2",
                content = PickingQueueContentState.Ready(sampleQueueItems())
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Queue 599dp Light", widthDp = 599, heightDp = 640)
@Composable
private fun PickingQueue599Preview() {
    OneKlassTheme(dark = false) {
        PickingQueueScreen(
            state = PickingQueueUiState(
                storeLabel = "Точка № 1",
                content = PickingQueueContentState.Ready(sampleQueueItems())
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Queue 600dp Wide Light", widthDp = 600, heightDp = 640)
@Composable
private fun PickingQueue600Preview() {
    OneKlassTheme(dark = false) {
        PickingQueueScreen(
            state = PickingQueueUiState(
                storeLabel = "Точка № 1",
                content = PickingQueueContentState.Ready(sampleQueueItems())
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Queue Empty Light", widthDp = 390, heightDp = 520)
@Composable
private fun PickingQueueEmptyPreview() {
    OneKlassTheme(dark = false) {
        PickingQueueScreen(
            state = PickingQueueUiState(
                storeLabel = "Точка № 1",
                content = PickingQueueContentState.Ready(emptyList())
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Queue Access Revoked Dark", widthDp = 390, heightDp = 520, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PickingQueueRevokedDarkPreview() {
    OneKlassTheme(dark = true) {
        PickingQueueScreen(
            state = PickingQueueUiState(
                storeLabel = null,
                content = PickingQueueContentState.AccessRevoked(canRefresh = false)
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Queue Unknown Store Light", widthDp = 390, heightDp = 520)
@Composable
private fun PickingQueueUnknownStorePreview() {
    OneKlassTheme(dark = false) {
        PickingQueueScreen(
            state = PickingQueueUiState(
                storeLabel = null,
                content = PickingQueueContentState.UnknownStore,
                canSelectStore = true
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Queue Service Unavailable Light", widthDp = 390, heightDp = 520)
@Composable
private fun PickingQueueUnavailablePreview() {
    OneKlassTheme(dark = false) {
        PickingQueueScreen(
            state = PickingQueueUiState(
                storeLabel = "Точка № 1",
                content = PickingQueueContentState.ServiceUnavailable(canRetry = true)
            ),
            onIntent = {}
        )
    }
}
