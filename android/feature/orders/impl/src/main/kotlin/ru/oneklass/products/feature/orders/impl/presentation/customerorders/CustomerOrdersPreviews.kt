package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadError
import ru.oneklass.products.feature.orders.impl.presentation.OrderLoadState

private const val PREVIEW_ORIGINAL_TOTAL_KOPEKS = 6305L
private const val PREVIEW_NEW_TOTAL_KOPEKS = 3766L

private fun previewHistoryState(error: OrderLoadError? = null, longText: Boolean = false): OrderHistoryUiState {
    val owner = UserId("buyer-1")
    val store = StoreId("store-central")
    val orders = listOf(
        OrderSummary(
            orderId = "ord-1002",
            ownerId = owner,
            storeId = store,
            fulfillment = FulfillmentType.PICKUP,
            status = OrderStatus.Ready,
            total = Money(minorUnits = 12450L, currency = CurrencyCode.RUB)
        ),
        OrderSummary(
            orderId = "ord-1001",
            ownerId = owner,
            storeId = store,
            fulfillment = FulfillmentType.PICKUP,
            status = OrderStatus.NeedsReview,
            total = Money(minorUnits = 6305L, currency = CurrencyCode.RUB)
        ),
        OrderSummary(
            orderId = "ord-1000",
            ownerId = owner,
            storeId = store,
            fulfillment = FulfillmentType.DELIVERY,
            status = if (longText) OrderStatus.Unknown("PARTNER_SYNC") else OrderStatus.InDelivery,
            total = Money(minorUnits = 24990L, currency = CurrencyCode("USD"))
        )
    )
    val metadata = mapOf(
        "ord-1001" to OrderListMetadata(
            displayNumber = if (longText) "2027-01-01-VERY-LONG-ORDER-NUMBER-991042" else "1042",
            createdAtLabel = "01.01.2027 · 12:40",
            lineCount = 2
        ),
        "ord-1002" to OrderListMetadata(
            displayNumber = "1043",
            createdAtLabel = "01.01.2027 · 14:15",
            lineCount = 5
        ),
        "ord-1000" to OrderListMetadata(
            displayNumber = "1039",
            createdAtLabel = if (longText) "31 декабря 2026 года · 23:55 МСК" else "31.12.2026 · 19:20",
            lineCount = 1
        )
    )
    return OrderHistoryUiState(
        loadState = OrderLoadState(data = orders, loading = false, error = error),
        metadataByOrderId = metadata
    )
}

private fun previewDetailsState(
    status: OrderStatus = OrderStatus.NeedsReview,
    fulfillment: FulfillmentType = FulfillmentType.PICKUP,
    isOwnerVerified: Boolean = false,
    canRequestCode: Boolean = false,
    longText: Boolean = false,
    error: OrderLoadError? = null
): OrderDetailsUiState {
    val totalMinorUnits = if (status == OrderStatus.NeedsReview) {
        PREVIEW_ORIGINAL_TOTAL_KOPEKS
    } else {
        PREVIEW_NEW_TOTAL_KOPEKS
    }
    val summary = OrderSummary(
        orderId = "ord-1042",
        ownerId = UserId("buyer-1"),
        storeId = StoreId("store-central"),
        fulfillment = fulfillment,
        status = status,
        total = Money(minorUnits = totalMinorUnits, currency = CurrencyCode.RUB)
    )
    return OrderDetailsUiState(
        loadState = OrderLoadState(data = if (error == null) summary else null, error = error),
        displayNumber = if (longText) "2027-LONG-1042-ORDER" else "1042",
        createdAtLabel = "01.01.2027 · 12:40",
        storeLabel = "У дома · Центральная, 8",
        deliveryAddress = if (fulfillment == FulfillmentType.DELIVERY) "ул. Ленина, д. 10, кв. 24" else null,
        paymentStatusLabel = "Оплачен",
        partnerLabel = if (fulfillment == FulfillmentType.DELIVERY) "DEMO-1042" else null,
        partnerIsDemo = fulfillment == FulfillmentType.DELIVERY,
        lines = previewDetailsLines(longText),
        review = previewDetailsReview(status),
        pickupHandoff = PickupHandoffPermission(
            isOwnerVerified = isOwnerVerified,
            canRequestCode = canRequestCode
        ),
        statusHistory = listOf(
            OrderStatusHistoryEntryUi(label = "Оформлен", timestampLabel = "01.01.2027 · 12:40"),
            OrderStatusHistoryEntryUi(label = "Собирается", timestampLabel = "01.01.2027 · 12:48")
        )
    )
}

private fun previewDetailsLines(longText: Boolean): List<OrderLineUi> = listOf(
    OrderLineUi(
        lineId = "l1",
        title = if (longText) {
            "Молоко отборное пастеризованное 3,2% из фермерского хозяйства"
        } else {
            "Молоко отборное 3,2%"
        },
        orderedQuantity = 2,
        pickedQuantity = 1,
        unitLabel = "шт.",
        unitPrice = Money(minorUnits = 2539L, currency = CurrencyCode.RUB),
        lineTotal = Money(minorUnits = 5078L, currency = CurrencyCode.RUB),
        isFinalPrice = true
    ),
    OrderLineUi(
        lineId = "l2",
        title = "Батон нарезной",
        orderedQuantity = 1,
        pickedQuantity = 1,
        unitLabel = "шт.",
        unitPrice = Money(minorUnits = 1227L, currency = CurrencyCode.RUB),
        lineTotal = Money(minorUnits = 1227L, currency = CurrencyCode.RUB)
    )
)

private fun previewDetailsReview(status: OrderStatus): OrderShortageReviewUi? = if (status == OrderStatus.NeedsReview) {
    OrderShortageReviewUi(
        changedLines = listOf(
            OrderReviewLineUi(
                lineId = "l1",
                title = "Молоко отборное 3,2%",
                originalQuantity = 2,
                newQuantity = 1,
                originalLineTotal = Money(minorUnits = 5078L, currency = CurrencyCode.RUB),
                newLineTotal = Money(minorUnits = 2539L, currency = CurrencyCode.RUB),
                unitLabel = "шт.",
                reason = "Нет на полке"
            )
        ),
        originalTotal = Money(minorUnits = PREVIEW_ORIGINAL_TOTAL_KOPEKS, currency = CurrencyCode.RUB),
        newTotal = Money(minorUnits = PREVIEW_NEW_TOTAL_KOPEKS, currency = CurrencyCode.RUB),
        canAcceptPermission = true,
        canCancelPermission = true
    )
} else {
    null
}

@Preview(name = "OrderHistory Light", widthDp = 390, heightDp = 720)
@Composable
private fun OrderHistoryLightPreview() {
    OneKlassTheme(dark = false) {
        OrderHistoryScreen(state = previewHistoryState(), onIntent = {})
    }
}

@Preview(name = "OrderHistory Dark", widthDp = 390, heightDp = 720, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OrderHistoryDarkPreview() {
    OneKlassTheme(dark = true) {
        OrderHistoryScreen(state = previewHistoryState(error = OrderLoadError.NETWORK), onIntent = {})
    }
}

@Preview(name = "OrderHistory Long Text 320dp", widthDp = 320, heightDp = 780, fontScale = 1.5f)
@Composable
private fun OrderHistoryLongTextPreview() {
    OneKlassTheme(dark = false) {
        OrderHistoryScreen(state = previewHistoryState(longText = true), onIntent = {})
    }
}

@Preview(name = "OrderDetails Review Light", widthDp = 390, heightDp = 840)
@Composable
private fun OrderDetailsReviewLightPreview() {
    OneKlassTheme(dark = false) {
        OrderDetailsScreen(state = previewDetailsState(), onIntent = {})
    }
}

@Preview(
    name = "OrderDetails Ready Pickup Dark",
    widthDp = 390,
    heightDp = 840,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun OrderDetailsReadyPickupDarkPreview() {
    OneKlassTheme(dark = true) {
        OrderDetailsScreen(
            state = previewDetailsState(
                status = OrderStatus.Ready,
                fulfillment = FulfillmentType.PICKUP,
                isOwnerVerified = true,
                canRequestCode = true
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "OrderDetails Ready Delivery Light", widthDp = 390, heightDp = 840)
@Composable
private fun OrderDetailsReadyDeliveryLightPreview() {
    OneKlassTheme(dark = false) {
        OrderDetailsScreen(
            state = previewDetailsState(
                status = OrderStatus.Ready,
                fulfillment = FulfillmentType.DELIVERY,
                isOwnerVerified = true,
                canRequestCode = true
            ),
            onIntent = {}
        )
    }
}

@Preview(
    name = "OrderDetails Access Denied Dark",
    widthDp = 390,
    heightDp = 640,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun OrderDetailsAccessDeniedDarkPreview() {
    OneKlassTheme(dark = true) {
        OrderDetailsScreen(
            state = previewDetailsState(
                status = OrderStatus.Ready,
                fulfillment = FulfillmentType.PICKUP,
                isOwnerVerified = true,
                canRequestCode = true,
                error = OrderLoadError.ACCESS_DENIED
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "OrderDetails Unknown Long Text 320dp", widthDp = 320, heightDp = 820, fontScale = 1.5f)
@Composable
private fun OrderDetailsUnknownLongTextPreview() {
    OneKlassTheme(dark = false) {
        OrderDetailsScreen(
            state = previewDetailsState(
                status = OrderStatus.Unknown("FUTURE_STAGE"),
                fulfillment = FulfillmentType.DELIVERY,
                longText = true
            ),
            onIntent = {}
        )
    }
}
