package ru.oneklass.products.feature.cart.impl.presentation.checkout

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money

class CheckoutStateLogicTest {
    private val usd = CurrencyCode("USD")
    private val pln = CurrencyCode("PLN")
    private val samplePoint = CheckoutPickupPoint(
        id = "pt-1",
        name = "Точка на Большой Красной",
        address = "ул. Большая Красная, д. 12"
    )
    private val sampleRate = CheckoutDeliveryRate(
        id = "rate-1",
        name = "Стандартная",
        price = Money.ofMinor(minorUnits = 500L, currency = usd)
    )
    private val sampleLine = CheckoutLineItem(
        lineId = "line-1",
        title = "Яблочный сок",
        quantity = 2,
        totalPrice = Money.ofMinor(minorUnits = 398L, currency = usd)
    )

    @Test
    fun `when formatting money then exact currency and scale are preserved`() {
        val cases = listOf(
            Money.ofMinor(minorUnits = 0L, currency = CurrencyCode.RUB) to "0,00\u00A0₽",
            Money.ofMinor(minorUnits = 2539L, currency = CurrencyCode.RUB) to "25,39\u00A0₽",
            Money.ofMinor(minorUnits = 12345678L, currency = CurrencyCode.RUB) to "123\u00A0456,78\u00A0₽",
            Money.ofMinor(minorUnits = 199L, currency = usd) to "1,99\u00A0USD",
            Money.ofMinor(minorUnits = 1500L, currency = pln) to "15,00\u00A0PLN",
            Money.ofMinor(minorUnits = -398L, currency = usd) to "−3,98\u00A0USD",
            Money.ofMinor(minorUnits = 42L, currency = usd, scale = 0) to "42\u00A0USD",
            Money.ofMinor(minorUnits = 1250L, currency = usd, scale = 3) to "1,250\u00A0USD"
        )

        cases.forEach { (money, expected) ->
            assertEquals("Unexpected formatting for $money", expected, MoneyFormatter.formatPlain(money))
        }
    }

    @Test
    fun `when counting items then negative quantities are clamped and overflow is bounded`() {
        val cases = listOf(
            emptyList<CheckoutLineItem>() to 0,
            listOf(sampleLine.copy(quantity = -3), sampleLine.copy(lineId = "line-2", quantity = 4)) to 4,
            listOf(
                sampleLine.copy(quantity = Int.MAX_VALUE),
                sampleLine.copy(lineId = "line-2", quantity = 5)
            ) to Int.MAX_VALUE
        )

        cases.forEach { (lines, expected) ->
            assertEquals(expected, totalItemCount(lines))
        }
    }

    @Test
    fun `when checking editability then active submission states lock the form`() {
        val cases = listOf(
            CheckoutSubmissionState.Idle to true,
            CheckoutSubmissionState.PaymentUnavailable() to true,
            CheckoutSubmissionState.Submitting to false,
            CheckoutSubmissionState.VerifyingResult(isChecking = false) to false,
            CheckoutSubmissionState.VerifyingResult(isChecking = true) to false,
            CheckoutSubmissionState.Confirmed(orderNumber = "1042") to false
        )

        cases.forEach { (submission, expectedEditable) ->
            val state = basePickupState().copy(submissionState = submission)
            assertEquals("Editability mismatch for $submission", expectedEditable, isCheckoutEditable(state))
        }
    }

    @Test
    fun `when confirming pickup point then only existing editable pending selection is allowed`() {
        val cases = listOf(
            PickupPointSheetState(points = listOf(samplePoint), pendingPointId = "pt-1") to true,
            PickupPointSheetState(points = listOf(samplePoint), pendingPointId = null) to false,
            PickupPointSheetState(points = listOf(samplePoint), pendingPointId = "missing") to false,
            PickupPointSheetState(points = emptyList(), pendingPointId = "pt-1") to false,
            PickupPointSheetState(points = listOf(samplePoint), pendingPointId = "pt-1", isLoading = true) to false,
            PickupPointSheetState(points = listOf(samplePoint), pendingPointId = "pt-1", isEditable = false) to false
        )

        cases.forEach { (sheet, expected) ->
            assertEquals("Confirm check failed for $sheet", expected, canConfirmPickupSelection(sheet))
        }
    }

    @Test
    fun `when evaluating fulfillment readiness then pickup and delivery rules are enforced`() {
        val cases = listOf(
            basePickupState() to true,
            basePickupState().copy(selectedPickupPointId = null) to false,
            basePickupState().copy(selectedPickupPointId = "unknown") to false,
            basePickupState().copy(pickupPoints = emptyList()) to false,
            baseDeliveryState() to true,
            baseDeliveryState().copy(delivery = validDeliveryForm().copy(address = "   ")) to false,
            baseDeliveryState().copy(
                delivery = validDeliveryForm().copy(addressError = DeliveryFieldError.ADDRESS_REQUIRED)
            ) to false,
            baseDeliveryState().copy(
                delivery = validDeliveryForm().copy(ratesState = CheckoutDeliveryRatesState.AwaitingAddress)
            ) to false,
            baseDeliveryState().copy(
                delivery = validDeliveryForm().copy(ratesState = CheckoutDeliveryRatesState.Checking)
            ) to false,
            baseDeliveryState().copy(
                delivery = validDeliveryForm().copy(ratesState = CheckoutDeliveryRatesState.Empty)
            ) to false,
            baseDeliveryState().copy(
                delivery = validDeliveryForm().copy(ratesState = CheckoutDeliveryRatesState.Error())
            ) to false,
            baseDeliveryState().copy(delivery = validDeliveryForm().copy(selectedRateId = null)) to false,
            baseDeliveryState().copy(delivery = validDeliveryForm().copy(selectedRateId = "missing")) to false
        )

        cases.forEach { (state, expected) ->
            assertEquals("Fulfillment readiness mismatch for $state", expected, isFulfillmentReady(state))
        }
    }

    @Test
    fun `when evaluating submit availability then external flag and safety guards are enforced`() {
        val cases = listOf(
            basePickupState() to true,
            baseDeliveryState() to true,
            basePickupState().copy(canSubmit = false) to false,
            basePickupState().copy(paymentStatus = CheckoutPaymentStatus.Unavailable()) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.PaymentUnavailable()) to false,
            basePickupState().copy(priceReview = CheckoutPriceReviewState.Required()) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.Submitting) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.VerifyingResult()) to false,
            basePickupState().copy(
                submissionState = CheckoutSubmissionState.VerifyingResult(isChecking = true)
            ) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.Confirmed("100")) to false,
            basePickupState().copy(lines = emptyList()) to false,
            basePickupState().copy(lines = listOf(sampleLine.copy(isUnavailable = true))) to false,
            basePickupState().copy(recipientNameError = RecipientFieldError.NAME_REQUIRED) to false
        )

        cases.forEach { (state, expected) ->
            assertEquals("Submit check failed for $state", expected, canSubmitOrder(state))
        }
    }

    @Test
    fun `when resolving dock state then statuses map cleanly without repeat submit`() {
        val cases = listOf(
            basePickupState().copy(summary = CheckoutSummary(total = null)) to CheckoutDockState(
                action = CheckoutDockAction.SUBMIT,
                enabled = true,
                showProgress = false,
                totalText = null
            ),
            basePickupState().copy(canSubmit = false) to CheckoutDockState(
                action = CheckoutDockAction.SUBMIT,
                enabled = false,
                showProgress = false,
                totalText = "3,98\u00A0USD"
            ),
            basePickupState().copy(
                priceReview = CheckoutPriceReviewState.Required(),
                canSubmit = false
            ) to CheckoutDockState(
                action = CheckoutDockAction.RETURN_TO_CART,
                enabled = true,
                showProgress = false,
                totalText = "3,98\u00A0USD"
            ),
            basePickupState().copy(
                submissionState = CheckoutSubmissionState.Submitting
            ) to CheckoutDockState(
                action = CheckoutDockAction.SUBMITTING,
                enabled = false,
                showProgress = true,
                totalText = "3,98\u00A0USD"
            ),
            basePickupState().copy(
                priceReview = CheckoutPriceReviewState.Required(),
                submissionState = CheckoutSubmissionState.VerifyingResult(isChecking = false)
            ) to CheckoutDockState(
                action = CheckoutDockAction.VERIFY_RESULT,
                enabled = true,
                showProgress = false,
                totalText = "3,98\u00A0USD"
            ),
            basePickupState().copy(
                submissionState = CheckoutSubmissionState.VerifyingResult(isChecking = true)
            ) to CheckoutDockState(
                action = CheckoutDockAction.VERIFY_RESULT,
                enabled = false,
                showProgress = true,
                totalText = "3,98\u00A0USD"
            ),
            basePickupState().copy(
                submissionState = CheckoutSubmissionState.PaymentUnavailable()
            ) to CheckoutDockState(
                action = CheckoutDockAction.SUBMIT,
                enabled = false,
                showProgress = false,
                totalText = "3,98\u00A0USD"
            ),
            basePickupState().copy(
                submissionState = CheckoutSubmissionState.Confirmed("1042")
            ) to CheckoutDockState(
                action = CheckoutDockAction.OPEN_ORDER,
                enabled = true,
                showProgress = false,
                totalText = "3,98\u00A0USD"
            )
        )

        cases.forEach { (state, expected) ->
            assertEquals("Dock mismatch for $state", expected, resolveCheckoutDockState(state))
        }
    }

    private fun validDeliveryForm() = DeliveryAddressFormState(
        address = "ул. Баумана, д. 10, кв. 4",
        ratesState = CheckoutDeliveryRatesState.Loaded(listOf(sampleRate)),
        selectedRateId = sampleRate.id
    )

    private fun basePickupState() = CheckoutUiState(
        fulfillment = FulfillmentType.PICKUP,
        recipientName = "Алексей",
        pickupPoints = listOf(samplePoint),
        selectedPickupPointId = samplePoint.id,
        lines = listOf(sampleLine),
        summary = CheckoutSummary(
            subtotal = Money.ofMinor(minorUnits = 398L, currency = usd),
            total = Money.ofMinor(minorUnits = 398L, currency = usd)
        ),
        paymentStatus = CheckoutPaymentStatus.Available("Тестовый способ"),
        canSubmit = true
    )

    private fun baseDeliveryState() = basePickupState().copy(
        fulfillment = FulfillmentType.DELIVERY,
        delivery = validDeliveryForm()
    )
}
