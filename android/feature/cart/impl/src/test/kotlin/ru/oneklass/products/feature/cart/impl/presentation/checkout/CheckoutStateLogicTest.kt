package ru.oneklass.products.feature.cart.impl.presentation.checkout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartLine
import ru.oneklass.products.feature.cart.api.domain.model.CartLineIssue
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException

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
            CheckoutSubmissionState.Deferred() to true,
            CheckoutSubmissionState.Failed("err") to true,
            CheckoutSubmissionState.Submitting to false,
            CheckoutSubmissionState.ConfirmationRequired() to false,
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
    fun `when evaluating submit availability then external flag price and stock guards are enforced`() {
        val cases = listOf(
            basePickupState() to true,
            baseDeliveryState() to true,
            basePickupState().copy(canSubmit = false) to false,
            basePickupState().copy(paymentStatus = CheckoutPaymentStatus.Unavailable()) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.PaymentUnavailable()) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.Deferred()) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.ConfirmationRequired()) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.Failed("retry")) to true,
            basePickupState().copy(priceReview = CheckoutPriceReviewState.Required()) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.Submitting) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.VerifyingResult()) to false,
            basePickupState().copy(
                submissionState = CheckoutSubmissionState.VerifyingResult(isChecking = true)
            ) to false,
            basePickupState().copy(submissionState = CheckoutSubmissionState.Confirmed("100")) to false,
            basePickupState().copy(lines = emptyList()) to false,
            basePickupState().copy(lines = listOf(sampleLine.copy(isUnavailable = true))) to false,
            basePickupState().copy(lines = listOf(sampleLine.copy(availabilityChanged = true))) to false,
            basePickupState().copy(lines = listOf(sampleLine.copy(priceChanged = true))) to false,
            basePickupState().copy(recipientNameError = RecipientFieldError.NAME_REQUIRED) to false
        )

        cases.forEach { (state, expected) ->
            assertEquals("Submit check failed for $state", expected, canSubmitOrder(state))
        }
    }

    @Test
    fun `when resolving dock state then submission and recovery statuses map cleanly`() {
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
                submissionState = CheckoutSubmissionState.ConfirmationRequired()
            ) to CheckoutDockState(
                action = CheckoutDockAction.VERIFY_RESULT,
                enabled = true,
                showProgress = false,
                totalText = "3,98\u00A0USD"
            ),
            basePickupState().copy(
                submissionState = CheckoutSubmissionState.Failed("Error")
            ) to CheckoutDockState(
                action = CheckoutDockAction.SUBMIT,
                enabled = true,
                showProgress = false,
                totalText = "3,98\u00A0USD"
            ),
            basePickupState().copy(
                priceReview = CheckoutPriceReviewState.Required(),
                submissionState = CheckoutSubmissionState.Failed("Stock changed")
            ) to CheckoutDockState(
                action = CheckoutDockAction.RETURN_TO_CART,
                enabled = true,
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

    @Test
    fun `when resolving dock state then price stock payment and deferred blockers map cleanly`() {
        val cases = listOf(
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
                lines = listOf(sampleLine.copy(availabilityChanged = true)),
                submissionState = CheckoutSubmissionState.PaymentUnavailable()
            ) to CheckoutDockState(
                action = CheckoutDockAction.RETURN_TO_CART,
                enabled = true,
                showProgress = false,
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
                submissionState = CheckoutSubmissionState.Deferred()
            ) to CheckoutDockState(
                action = CheckoutDockAction.SUBMIT,
                enabled = false,
                showProgress = false,
                totalText = "3,98\u00A0USD"
            )
        )

        cases.forEach { (state, expected) ->
            assertEquals("Dock mismatch for $state", expected, resolveCheckoutDockState(state))
        }
    }

    @Test
    fun `when parsing address input then city postal code country and recipient are resolved cleanly`() {
        val usFull = parseCheckoutAddressInput(
            rawAddress = "123 Main St, New York, 10001, US",
            recipientName = "Jane Doe",
            defaultCity = "Kazan",
            defaultPostalCode = "420000",
            defaultCountryCode = "US",
            fallbackCountryCode = "RU"
        )
        assertEquals("123 Main St", usFull.streetAddress1)
        assertEquals("New York", usFull.city)
        assertEquals("10001", usFull.postalCode)
        assertEquals("US", usFull.countryCode)
        assertEquals("Jane", usFull.firstName)
        assertEquals("Doe", usFull.lastName)

        val usStreetOnly = parseCheckoutAddressInput(
            rawAddress = "500 Broadway",
            recipientName = "",
            defaultCity = "Kazan",
            defaultPostalCode = "420000",
            defaultCountryCode = "US",
            fallbackCountryCode = "RU"
        )
        assertEquals("500 Broadway", usStreetOnly.streetAddress1)
        assertEquals("US", usStreetOnly.countryCode)
        assertEquals("", usStreetOnly.postalCode)

        val ruAddress = parseCheckoutAddressInput(
            rawAddress = "ул. Баумана, д. 10, г. Казань, 420111, RU",
            recipientName = "Алексей",
            defaultCity = "Москва",
            defaultPostalCode = "101000",
            defaultCountryCode = null,
            fallbackCountryCode = "RU"
        )
        assertEquals("ул. Баумана, д. 10", ruAddress.streetAddress1)
        assertEquals("Казань", ruAddress.city)
        assertEquals("420111", ruAddress.postalCode)
        assertEquals("RU", ruAddress.countryCode)

        val ruStreetAndHouse = parseCheckoutAddressInput(
            rawAddress = "ул. Баумана, д. 10, кв. 4",
            recipientName = "",
            defaultCity = "Kazan",
            defaultPostalCode = "420000",
            defaultCountryCode = null,
            fallbackCountryCode = "RU"
        )
        assertEquals("ул. Баумана, д. 10, кв. 4", ruStreetAndHouse.streetAddress1)
        assertEquals("Kazan", ruStreetAndHouse.city)
        assertEquals("420000", ruStreetAndHouse.postalCode)
    }

    @Test
    fun `when mapping cart lines and delivery errors then stock and not-applicable codes are preserved`() {
        val stockLine = mapCheckoutLineItem(
            CartLine(
                lineId = "l1",
                productId = "p1",
                variantId = "v1",
                productName = "Apple Juice",
                variantName = "1L",
                quantity = 3,
                unitPrice = Money.ofMinor(199L, usd),
                totalPrice = Money.ofMinor(597L, usd),
                quantityAvailable = 1,
                issues = listOf(CartLineIssue.InsufficientStock(availableQuantity = 1))
            )
        )
        assertTrue(stockLine.availabilityChanged)
        assertEquals(1, stockLine.availableQuantity)

        val adjustedLine = mapCheckoutLineItem(
            CartLine(
                lineId = "l2",
                productId = "p2",
                variantId = "v2",
                productName = "Bread",
                variantName = "",
                quantity = 2,
                unitPrice = Money.ofMinor(100L, usd),
                totalPrice = Money.ofMinor(200L, usd),
                issues = listOf(CartLineIssue.QuantityAdjusted(requestedQuantity = 5, confirmedQuantity = 2))
            )
        )
        assertTrue(adjustedLine.availabilityChanged)
        assertEquals(5, adjustedLine.adjustedFromQuantity)

        assertTrue(
            isDeliveryMethodNotApplicableError(
                CartOperationException(
                    reason = CartErrorReason.GRAPHQL_ERROR,
                    message = "err",
                    errorCode = "SHIPPING_METHOD_NOT_APPLICABLE"
                )
            )
        )
        assertTrue(
            isDeliveryMethodNotApplicableError(
                CartOperationException(
                    reason = CartErrorReason.GRAPHQL_ERROR,
                    message = "err",
                    errorCode = "DELIVERY_METHOD_NOT_APPLICABLE"
                )
            )
        )
        assertFalse(
            isDeliveryMethodNotApplicableError(
                CartOperationException(CartErrorReason.TIMEOUT, "timeout")
            )
        )
    }

    @Test
    fun `when building confirmed submission state then pickup and delivery facts and dock total resolve cleanly`() {
        val pickupConfirmed = buildConfirmedSubmissionState(
            state = basePickupState(),
            flow = null,
            orderId = "T3JkZXI6MTA0Mg==",
            orderNumber = " 1042 "
        )
        assertEquals("T3JkZXI6MTA0Mg==", pickupConfirmed.orderId)
        assertEquals("1042", pickupConfirmed.orderNumber)
        assertEquals(FulfillmentType.PICKUP, pickupConfirmed.fulfillment)
        assertEquals(Money.ofMinor(398L, usd), pickupConfirmed.total)
        assertEquals("Точка на Большой Красной · ул. Большая Красная, д. 12", pickupConfirmed.placeLabel)
        assertEquals(2, pickupConfirmed.itemCount)

        val deliveryConfirmed = buildConfirmedSubmissionState(
            state = baseDeliveryState(),
            flow = null,
            orderId = "T3JkZXI6MTA0Mw==",
            orderNumber = "1043"
        )
        assertEquals("T3JkZXI6MTA0Mw==", deliveryConfirmed.orderId)
        assertEquals(FulfillmentType.DELIVERY, deliveryConfirmed.fulfillment)
        assertEquals("ул. Баумана, д. 10, кв. 4", deliveryConfirmed.placeLabel)

        val dockFromConfirmedTotal = resolveCheckoutDockState(
            basePickupState().copy(
                summary = CheckoutSummary(total = null),
                submissionState = pickupConfirmed
            )
        )
        assertEquals(CheckoutDockAction.OPEN_ORDER, dockFromConfirmedTotal.action)
        assertTrue(dockFromConfirmedTotal.enabled)
        assertEquals("3,98\u00A0USD", dockFromConfirmedTotal.totalText)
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
