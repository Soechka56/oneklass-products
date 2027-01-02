package ru.oneklass.products.feature.cart.impl.presentation.checkout

import android.content.res.Configuration
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money

private val previewRubCurrency = CurrencyCode.RUB
private val previewSampleLines = listOf(
    CheckoutLineItem(
        lineId = "line-1",
        title = "Молоко пастеризованное 3,2%",
        variantName = "1 л",
        quantity = 2,
        totalPrice = Money.ofMinor(minorUnits = 15980L, currency = previewRubCurrency)
    ),
    CheckoutLineItem(
        lineId = "line-2",
        title = "Хлеб пшеничный нарезной",
        quantity = 1,
        totalPrice = Money.ofMinor(minorUnits = 4550L, currency = previewRubCurrency)
    )
)

private val previewSamplePoints = listOf(
    CheckoutPickupPoint(
        id = "pt-1",
        name = "Магазин на Пушкина",
        address = "ул. Пушкина, д. 12",
        workingHours = "Ежедневно 08:00–22:00"
    ),
    CheckoutPickupPoint(
        id = "pt-2",
        name = "Магазин на Кремлёвской",
        address = "ул. Кремлёвская, д. 5"
    )
)

private val previewPickupState = CheckoutUiState(
    fulfillment = FulfillmentType.PICKUP,
    recipientName = "Алексей",
    contactDetails = "buyer@example.com",
    pickupPoints = previewSamplePoints,
    selectedPickupPointId = "pt-1",
    lines = previewSampleLines,
    summary = CheckoutSummary(
        subtotal = Money.ofMinor(minorUnits = 20530L, currency = previewRubCurrency),
        total = Money.ofMinor(minorUnits = 20530L, currency = previewRubCurrency)
    ),
    paymentStatus = CheckoutPaymentStatus.Available("При получении"),
    canSubmit = true
)

private val previewDeliveryState = previewPickupState.copy(
    fulfillment = FulfillmentType.DELIVERY,
    delivery = DeliveryAddressFormState(
        address = "ул. Баумана, д. 10, кв. 4",
        comment = "Домофон 4",
        leaveAtDoor = true,
        assemblyStoreName = "Магазин на Пушкина",
        ratesState = CheckoutDeliveryRatesState.Loaded(
            listOf(
                CheckoutDeliveryRate(
                    id = "r-1",
                    name = "Стандартная доставка",
                    price = Money.ofMinor(minorUnits = 15000L, currency = previewRubCurrency)
                )
            )
        ),
        selectedRateId = "r-1"
    ),
    summary = CheckoutSummary(
        subtotal = Money.ofMinor(minorUnits = 20530L, currency = previewRubCurrency),
        deliveryPrice = Money.ofMinor(minorUnits = 15000L, currency = previewRubCurrency),
        total = Money.ofMinor(minorUnits = 35530L, currency = previewRubCurrency)
    )
)

private val previewUsdRates = listOf(
    CheckoutDeliveryRate(
        id = "rate-standard",
        name = "Стандартная доставка",
        price = Money.ofMinor(minorUnits = 500L, currency = CurrencyCode("USD")),
        description = "Подтверждённый тариф магазина"
    ),
    CheckoutDeliveryRate(
        id = "rate-express",
        name = "Ускоренная доставка",
        price = Money.ofMinor(minorUnits = 950L, currency = CurrencyCode("USD"))
    )
)

@Preview(name = "Checkout Pickup Light 390", widthDp = 390, heightDp = 844)
@Composable
private fun CheckoutPickupLightPreview() {
    OneKlassTheme(dark = false) {
        CheckoutScreen(state = previewPickupState, onIntent = {})
    }
}

@Preview(
    name = "Checkout Pickup Dark 390",
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun CheckoutPickupDarkPreview() {
    OneKlassTheme(dark = true) {
        CheckoutScreen(state = previewPickupState, onIntent = {})
    }
}

@Preview(name = "Checkout Delivery Light 320 Long", widthDp = 320, heightDp = 800, fontScale = 1.5f)
@Composable
private fun CheckoutDeliveryLongTextPreview() {
    val longState = previewDeliveryState.copy(
        lines = listOf(
            CheckoutLineItem(
                lineId = "line-long",
                title = "Очень длинное название молочного продукта повышенной жирности в семейной упаковке",
                variantName = "Пластиковая бутылка, 1,5 л",
                quantity = 3,
                totalPrice = Money.ofMinor(minorUnits = 41970L, currency = previewRubCurrency),
                priceChanged = true
            )
        ),
        priceReview = CheckoutPriceReviewState.Required(),
        canSubmit = false
    )
    OneKlassTheme(dark = false) {
        CheckoutScreen(state = longState, onIntent = {})
    }
}

@Preview(name = "Checkout Compact 599", widthDp = 599, heightDp = 760)
@Composable
private fun CheckoutCompact599Preview() {
    OneKlassTheme(dark = false) {
        CheckoutScreen(state = previewDeliveryState, onIntent = {})
    }
}

@Preview(name = "Checkout Wide 600", widthDp = 600, heightDp = 760)
@Composable
private fun CheckoutWide600Preview() {
    OneKlassTheme(dark = false) {
        CheckoutScreen(state = previewDeliveryState, onIntent = {})
    }
}

@Preview(name = "Checkout Verifying Result", widthDp = 390, heightDp = 760)
@Composable
private fun CheckoutVerifyingResultPreview() {
    OneKlassTheme(dark = false) {
        CheckoutScreen(
            state = previewPickupState.copy(
                submissionState = CheckoutSubmissionState.VerifyingResult()
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Checkout Submitting", widthDp = 390, heightDp = 760)
@Composable
private fun CheckoutSubmittingPreview() {
    OneKlassTheme(dark = false) {
        CheckoutScreen(
            state = previewPickupState.copy(
                submissionState = CheckoutSubmissionState.Submitting
            ),
            onIntent = {}
        )
    }
}

@Preview(
    name = "Checkout Payment Unavailable Dark",
    widthDp = 390,
    heightDp = 760,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun CheckoutPaymentUnavailableDarkPreview() {
    OneKlassTheme(dark = true) {
        CheckoutScreen(
            state = previewPickupState.copy(
                paymentStatus = CheckoutPaymentStatus.Unavailable(),
                submissionState = CheckoutSubmissionState.PaymentUnavailable(),
                canSubmit = false
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Checkout Confirmed", widthDp = 390, heightDp = 760)
@Composable
private fun CheckoutConfirmedPreview() {
    OneKlassTheme(dark = false) {
        CheckoutScreen(
            state = previewPickupState.copy(
                submissionState = CheckoutSubmissionState.Confirmed(
                    orderNumber = "1042",
                    orderId = "T3JkZXI6MTA0Mg==",
                    fulfillment = FulfillmentType.PICKUP,
                    total = Money.ofMinor(minorUnits = 20530L, currency = previewRubCurrency),
                    placeLabel = "Магазин на Пушкина · ул. Пушкина, д. 12",
                    itemCount = 3
                )
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Checkout Confirmation Required", widthDp = 390, heightDp = 760)
@Composable
private fun CheckoutConfirmationRequiredPreview() {
    OneKlassTheme(dark = false) {
        CheckoutScreen(
            state = previewPickupState.copy(
                submissionState = CheckoutSubmissionState.ConfirmationRequired()
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Checkout Unpaid Allowed Dark", widthDp = 390, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CheckoutUnpaidAllowedDarkPreview() {
    OneKlassTheme(dark = true) {
        CheckoutScreen(
            state = previewPickupState.copy(
                paymentStatus = CheckoutPaymentStatus.Available(isUnpaidAllowed = true),
                submissionState = CheckoutSubmissionState.Failed()
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "DeliveryAddressForm Light")
@Composable
private fun DeliveryAddressFormLightPreview() {
    OneKlassTheme(dark = false) {
        Surface(color = palette.bg) {
            DeliveryAddressForm(
                state = DeliveryAddressFormState(
                    address = "ул. Баумана, д. 15, кв. 42",
                    comment = "Домофон 42",
                    leaveAtDoor = true,
                    assemblyStoreName = "Центральный",
                    ratesState = CheckoutDeliveryRatesState.Loaded(previewUsdRates),
                    selectedRateId = "rate-standard"
                ),
                onIntent = {},
                modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_panel_padding))
            )
        }
    }
}

@Preview(name = "DeliveryAddressForm Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DeliveryAddressFormDarkPreview() {
    OneKlassTheme(dark = true) {
        Surface(color = palette.bg) {
            DeliveryAddressForm(
                state = DeliveryAddressFormState(
                    address = "ул. Баумана, д. 15, кв. 42",
                    assemblyStoreName = "Центральный",
                    ratesState = CheckoutDeliveryRatesState.Loaded(previewUsdRates),
                    selectedRateId = "rate-express"
                ),
                onIntent = {},
                modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_panel_padding))
            )
        }
    }
}

@Preview(name = "DeliveryAddressForm Error & Empty Rates", widthDp = 320, fontScale = 1.5f)
@Composable
private fun DeliveryAddressFormLongTextErrorPreview() {
    OneKlassTheme(dark = false) {
        Surface(color = palette.bg) {
            DeliveryAddressForm(
                state = DeliveryAddressFormState(
                    address = "",
                    addressError = DeliveryFieldError.ADDRESS_REQUIRED,
                    comment = "Очень длинный комментарий курьеру с указанием проезда и кода домофона",
                    assemblyStoreName = "Магазин с очень длинным названием для проверки переноса строк",
                    ratesState = CheckoutDeliveryRatesState.Empty,
                    localError = "Проверьте адрес перед отправкой заказа."
                ),
                onIntent = {},
                modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_panel_padding))
            )
        }
    }
}

@Preview(name = "DeliveryAddressForm Checking")
@Composable
private fun DeliveryAddressFormCheckingPreview() {
    OneKlassTheme(dark = false) {
        Surface(color = palette.bg) {
            DeliveryAddressForm(
                state = DeliveryAddressFormState(
                    address = "ул. Пушкина, д. 7",
                    ratesState = CheckoutDeliveryRatesState.Checking
                ),
                onIntent = {},
                modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_panel_padding))
            )
        }
    }
}
