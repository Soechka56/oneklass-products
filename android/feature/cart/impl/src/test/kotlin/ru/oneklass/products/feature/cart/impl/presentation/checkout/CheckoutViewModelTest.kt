package ru.oneklass.products.feature.cart.impl.presentation.checkout

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.analytics.AnalyticsTracker
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartLine
import ru.oneklass.products.feature.cart.api.domain.model.CartLineIssue
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutAddressInput
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutCollectionPoint
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutCompletionOutcome
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentGateway
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutShippingRate
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutConfirmationHandler
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository

@OptIn(ExperimentalCoroutinesApi::class)
class CheckoutViewModelTest {
    private val store = StoreId("store-1")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val scopeKey = CartScopeKey(buyer.userId, store, "default-channel")
    private val usd = CurrencyCode("USD")

    @Test
    fun `when payment gateway is unavailable then submission is blocked and handler is never called`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val repo = FakeCheckoutRepository(baseFlow(paymentReadiness = CheckoutPaymentReadiness.Unavailable))
        var handlerCalls = 0
        val handler = CheckoutConfirmationHandler { _, _ ->
            handlerCalls += 1
            CheckoutConfirmationResult.DeferredForWave3()
        }
        val vm = createViewModel(sessionFlow, repo, handler)
        try {
            runCurrent()
            assertTrue(vm.state.value.paymentStatus is CheckoutPaymentStatus.Unavailable)
            assertTrue(vm.state.value.submissionState is CheckoutSubmissionState.PaymentUnavailable)
            assertFalse(vm.state.value.canSubmit)

            vm.onIntent(CheckoutIntent.UpdateRecipientName("Алексей"))
            vm.onIntent(CheckoutIntent.SubmitOrder)
            runCurrent()
            assertEquals(0, handlerCalls)
            assertTrue(vm.state.value.submissionState is CheckoutSubmissionState.PaymentUnavailable)

            vm.onIntent(CheckoutIntent.VerifyOrderResult)
            runCurrent()
            val confirmed = vm.state.value.submissionState as CheckoutSubmissionState.Confirmed
            assertEquals("1001", confirmed.orderNumber)
            assertEquals("ord-1", confirmed.orderId)
            assertEquals(FulfillmentType.PICKUP, confirmed.fulfillment)
            assertEquals(Money.ofMinor(398L, usd), confirmed.total)
            assertEquals("1K Central · Kazan, Baumana 1", confirmed.placeLabel)
            assertEquals(2, confirmed.itemCount)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when selecting pickup point then real warehouse updates server totals and empty points block pickup`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val emptyFlow = baseFlow(
                collectionPoints = emptyList(),
                selectedDeliveryMethodId = null,
                paymentReadiness = availablePayment()
            )
            val repo = FakeCheckoutRepository(emptyFlow)
            val vm = createViewModel(sessionFlow, repo)
            try {
                runCurrent()
                vm.onIntent(CheckoutIntent.SelectFulfillment(FulfillmentType.PICKUP))
                assertTrue(vm.state.value.pickupPoints.isEmpty())
                assertNull(vm.state.value.selectedPickupPointId)
                assertFalse(vm.state.value.canSubmit)

                repo.nextLoadFlow = baseFlow(
                    selectedDeliveryMethodId = null,
                    paymentReadiness = availablePayment()
                )
                vm.onIntent(CheckoutIntent.RetryPickupPoints)
                runCurrent()
                assertEquals(2, vm.state.value.pickupPoints.size)

                vm.onIntent(CheckoutIntent.OpenPickupSheet)
                vm.onIntent(CheckoutIntent.SelectPendingPickupPoint("wh-2"))
                repo.nextSelectMethodFlow = baseFlow(
                    selectedDeliveryMethodId = "wh-2",
                    discountAmount = Money.ofMinor(50L, usd),
                    totalAmountMinor = 348L,
                    paymentReadiness = availablePayment()
                )
                vm.onIntent(CheckoutIntent.ConfirmPickupPoint("wh-2"))
                runCurrent()

                assertEquals(FulfillmentType.PICKUP, vm.state.value.fulfillment)
                assertEquals("wh-2", vm.state.value.selectedPickupPointId)
                assertFalse(vm.state.value.pickupSheet.isVisible)
                assertEquals(Money.ofMinor(50L, usd), vm.state.value.summary.discount)
                assertEquals(Money.ofMinor(348L, usd), vm.state.value.summary.total)
                assertTrue(vm.state.value.canSubmit)
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when user switches to delivery and edits address then tab stays delivery debounces and recalculates total`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val initialFlow = baseFlow(
                selectedDeliveryMethodId = "wh-1",
                paymentReadiness = availablePayment(),
                defaultCountryCode = "US"
            )
            val repo = FakeCheckoutRepository(initialFlow)
            val vm = createViewModel(sessionFlow, repo)
            try {
                runCurrent()
                assertEquals(FulfillmentType.PICKUP, vm.state.value.fulfillment)

                vm.onIntent(CheckoutIntent.SelectFulfillment(FulfillmentType.DELIVERY))
                assertEquals(FulfillmentType.DELIVERY, vm.state.value.fulfillment)

                // Быстрый ввод нескольких символов должен срабатывать один раз после debounce 400 мс.
                vm.onIntent(CheckoutIntent.UpdateDeliveryAddress("123 Main"))
                advanceTimeBy(200L)
                vm.onIntent(CheckoutIntent.UpdateDeliveryAddress("123 Main St, New York, 10001"))
                advanceTimeBy(399L)
                runCurrent()
                assertEquals(0, repo.addressUpdates.size)

                // Сервер возвращает непустые collectionPoints и прежний wh-1 — вкладка обязана остаться DELIVERY!
                repo.nextAddressFlow = initialFlow.copy(
                    shippingAddressSummary = "New York, 123 Main St",
                    shippingRates = listOf(CheckoutShippingRate("sm-1", "Courier", Money.ofMinor(300L, usd)))
                )
                advanceTimeBy(1L)
                runCurrent()

                assertEquals(1, repo.addressUpdates.size)
                assertEquals("US", repo.addressUpdates.single().countryCode)
                assertEquals("New York", repo.addressUpdates.single().city)
                assertEquals("10001", repo.addressUpdates.single().postalCode)
                assertEquals(FulfillmentType.DELIVERY, vm.state.value.fulfillment)
                assertTrue(vm.state.value.delivery.ratesState is CheckoutDeliveryRatesState.Loaded)

                // Выбор тарифа пересчитывает shippingPrice и total строго из ответа сервера.
                repo.nextSelectMethodFlow = repo.nextAddressFlow!!.copy(
                    activeFulfillment = FulfillmentType.DELIVERY,
                    selectedDeliveryMethodId = "sm-1",
                    snapshot = initialFlow.snapshot.copy(
                        shippingPrice = Money.ofMinor(300L, usd),
                        totalPrice = Money.ofMinor(698L, usd)
                    )
                )
                vm.onIntent(CheckoutIntent.SelectDeliveryRate("sm-1"))
                runCurrent()

                assertEquals("sm-1", vm.state.value.delivery.selectedRateId)
                assertEquals(Money.ofMinor(300L, usd), vm.state.value.summary.deliveryPrice)
                assertEquals(Money.ofMinor(698L, usd), vm.state.value.summary.total)
                assertTrue(vm.state.value.canSubmit)

                // При изменении адреса устаревший selectedRateId сбрасывается немедленно до ответа сервера.
                vm.onIntent(CheckoutIntent.UpdateDeliveryAddress("500 Broadway, New York, 10012"))
                assertNull(vm.state.value.delivery.selectedRateId)
                assertNull(vm.state.value.summary.deliveryPrice)
                assertFalse(vm.state.value.canSubmit)

                // Повторная проверка через RetryDeliveryRates запускается немедленно без ожидания debounce.
                repo.nextAddressFlow = initialFlow.copy(
                    shippingAddressSummary = "New York, 500 Broadway",
                    shippingRates = emptyList(),
                    selectedDeliveryMethodId = null
                )
                vm.onIntent(CheckoutIntent.RetryDeliveryRates)
                runCurrent()
                assertEquals(2, repo.addressUpdates.size)
                assertEquals(CheckoutDeliveryRatesState.Empty, vm.state.value.delivery.ratesState)
                assertFalse(vm.state.value.canSubmit)
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when switching delivery to pickup or delivery method not applicable then totals and blocks update`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val deliveryFlow = baseFlow(
                activeFulfillment = FulfillmentType.DELIVERY,
                selectedDeliveryMethodId = "sm-1",
                shippingAddressSummary = "New York, 123 Main St",
                shippingRates = listOf(CheckoutShippingRate("sm-1", "Courier", Money.ofMinor(300L, usd))),
                shippingAmountMinor = 300L,
                totalAmountMinor = 698L,
                paymentReadiness = availablePayment()
            )
            val repo = FakeCheckoutRepository(deliveryFlow)
            val vm = createViewModel(sessionFlow, repo)
            try {
                runCurrent()
                assertEquals("sm-1", vm.state.value.delivery.selectedRateId)
                assertEquals(Money.ofMinor(698L, usd), vm.state.value.summary.total)

                repo.nextSelectMethodError = CartOperationException(
                    reason = CartErrorReason.GRAPHQL_ERROR,
                    message = "Delivery method is not applicable",
                    errorCode = "DELIVERY_METHOD_NOT_APPLICABLE"
                )
                vm.onIntent(CheckoutIntent.SelectDeliveryRate("sm-1"))
                runCurrent()
                assertNull(vm.state.value.delivery.selectedRateId)
                assertTrue(vm.state.value.delivery.ratesState is CheckoutDeliveryRatesState.Error)
                assertFalse(vm.state.value.canSubmit)

                // Повторно выбираем тариф, затем переключаемся на самовывоз — сервер сбрасывает тариф доставки.
                repo.nextSelectMethodError = null
                repo.nextSelectMethodFlow = deliveryFlow
                vm.onIntent(CheckoutIntent.SelectDeliveryRate("sm-1"))
                runCurrent()
                assertEquals("sm-1", vm.state.value.delivery.selectedRateId)

                repo.nextSelectMethodFlow = baseFlow(
                    selectedDeliveryMethodId = null,
                    shippingAmountMinor = 0L,
                    totalAmountMinor = 398L,
                    paymentReadiness = availablePayment()
                )
                vm.onIntent(CheckoutIntent.SelectFulfillment(FulfillmentType.PICKUP))
                runCurrent()

                assertEquals(FulfillmentType.PICKUP, vm.state.value.fulfillment)
                assertEquals(listOf("sm-1", "sm-1", null), repo.selectedMethods)
                assertEquals(Money.ofMinor(398L, usd), vm.state.value.summary.total)
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when price or stock availability changes before confirmation then review blocks submission`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val changedLine = sampleLine(
            quantity = 3,
            quantityAvailable = 1,
            priorUnitPrice = Money.ofMinor(150L, usd),
            issues = listOf(
                CartLineIssue.PriceChanged(Money.ofMinor(150L, usd), Money.ofMinor(199L, usd)),
                CartLineIssue.InsufficientStock(availableQuantity = 1)
            )
        )
        val flow = baseFlow(lines = listOf(changedLine), paymentReadiness = availablePayment())
        val repo = FakeCheckoutRepository(flow)
        var handlerCalls = 0
        val handler = CheckoutConfirmationHandler { _, _ ->
            handlerCalls += 1
            CheckoutConfirmationResult.DeferredForWave3()
        }
        val vm = createViewModel(sessionFlow, repo, handler)
        try {
            runCurrent()
            assertTrue(vm.state.value.priceReview is CheckoutPriceReviewState.Required)
            assertTrue(vm.state.value.lines.single().priceChanged)
            assertTrue(vm.state.value.lines.single().availabilityChanged)
            assertFalse(vm.state.value.canSubmit)
            assertEquals(CheckoutDockAction.RETURN_TO_CART, resolveCheckoutDockState(vm.state.value).action)

            vm.onIntent(CheckoutIntent.UpdateRecipientName("Алексей"))
            vm.onIntent(CheckoutIntent.SubmitOrder)
            runCurrent()
            assertEquals(0, handlerCalls)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when submitting valid checkout then double tap is ignored and wave 3 handler runs without auto order`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val repo = FakeCheckoutRepository(baseFlow(paymentReadiness = availablePayment()))
            val gate = CompletableDeferred<CheckoutConfirmationResult>()
            var handlerCalls = 0
            val handler = CheckoutConfirmationHandler { _, _ ->
                handlerCalls += 1
                gate.await()
            }
            val vm = createViewModel(sessionFlow, repo, handler)
            try {
                runCurrent()
                // Без имени получателя подтверждение блокируется и выставляет ошибку поля.
                vm.onIntent(CheckoutIntent.SubmitOrder)
                runCurrent()
                assertEquals(RecipientFieldError.NAME_REQUIRED, vm.state.value.recipientNameError)
                assertEquals(0, handlerCalls)

                vm.onIntent(CheckoutIntent.UpdateRecipientName("Алексей"))
                vm.onIntent(CheckoutIntent.SubmitOrder)
                vm.onIntent(CheckoutIntent.SubmitOrder)
                runCurrent()

                assertEquals(1, handlerCalls)
                assertEquals(CheckoutSubmissionState.Submitting, vm.state.value.submissionState)

                gate.complete(CheckoutConfirmationResult.VerificationRequired("Timeout"))
                runCurrent()
                assertTrue(vm.state.value.submissionState is CheckoutSubmissionState.VerifyingResult)

                vm.onIntent(CheckoutIntent.VerifyOrderResult)
                runCurrent()
                val confirmed = vm.state.value.submissionState as CheckoutSubmissionState.Confirmed
                assertEquals("1001", confirmed.orderNumber)
                assertEquals("ord-1", confirmed.orderId)
                assertEquals(FulfillmentType.PICKUP, confirmed.fulfillment)
                assertEquals(Money.ofMinor(398L, usd), confirmed.total)
                assertEquals("1K Central · Kazan, Baumana 1", confirmed.placeLabel)
                assertEquals(2, confirmed.itemCount)

                val effectDeferred = CompletableDeferred<CheckoutEffect>()
                val collector = launch { effectDeferred.complete(vm.effects.first()) }
                vm.onIntent(CheckoutIntent.OpenConfirmedOrder)
                runCurrent()
                assertEquals(CheckoutEffect.OpenConfirmedOrder("ord-1"), effectDeferred.await())
                collector.cancel()
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when submitting with default wave 3 handler then completeCheckout confirms server orderId`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val repo = FakeCheckoutRepository(baseFlow(paymentReadiness = availablePayment()))
        val vm = createViewModel(sessionFlow, repo)
        try {
            runCurrent()
            vm.onIntent(CheckoutIntent.UpdateRecipientName("Алексей"))
            vm.onIntent(CheckoutIntent.SubmitOrder)
            runCurrent()

            assertEquals(1, repo.completeCalls)
            val confirmed = vm.state.value.submissionState as CheckoutSubmissionState.Confirmed
            assertEquals("1001", confirmed.orderNumber)
            assertEquals("T3JkZXI6MQ==", confirmed.orderId)
            assertEquals(FulfillmentType.PICKUP, confirmed.fulfillment)
            assertEquals(Money.ofMinor(398L, usd), confirmed.total)
            assertEquals("1K Central · Kazan, Baumana 1", confirmed.placeLabel)
            assertEquals(2, confirmed.itemCount)
            assertFalse(vm.state.value.canSubmit)
            assertFalse(isCheckoutEditable(vm.state.value))

            val effectDeferred = CompletableDeferred<CheckoutEffect>()
            val collector = launch { effectDeferred.complete(vm.effects.first()) }
            vm.onIntent(CheckoutIntent.OpenConfirmedOrder)
            runCurrent()
            assertEquals(CheckoutEffect.OpenConfirmedOrder("T3JkZXI6MQ=="), effectDeferred.await())
            collector.cancel()
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when comment debounces and user logs out then pending jobs are cancelled and state resets`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val repo = FakeCheckoutRepository(baseFlow(paymentReadiness = availablePayment()))
        val vm = createViewModel(sessionFlow, repo)
        try {
            runCurrent()
            vm.onIntent(CheckoutIntent.UpdateComment("П"))
            advanceTimeBy(150L)
            vm.onIntent(CheckoutIntent.UpdateComment("Позвонить"))
            advanceTimeBy(400L)
            runCurrent()
            assertEquals(listOf("Позвонить"), repo.notes)

            // Запускаем debounced-обновления адреса и комментария и сразу выполняем выход из аккаунта.
            vm.onIntent(CheckoutIntent.SelectFulfillment(FulfillmentType.DELIVERY))
            vm.onIntent(CheckoutIntent.UpdateDeliveryAddress("Lenina 10"))
            vm.onIntent(CheckoutIntent.UpdateComment("Код 123"))
            sessionFlow.value = null
            advanceTimeBy(1_000L)
            runCurrent()

            assertTrue(vm.state.value.lines.isEmpty())
            assertEquals("", vm.state.value.delivery.address)
            assertEquals(0, repo.addressUpdates.size)
            assertEquals(1, repo.notes.size)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private fun createViewModel(
        sessionFlow: MutableStateFlow<AccessScope?>,
        repo: CheckoutRepository,
        handler: CheckoutConfirmationHandler? = null
    ): CheckoutViewModel {
        val sessionReader = object : SessionReader {
            override val access = sessionFlow.asStateFlow()
        }
        return if (handler == null) {
            CheckoutViewModel(
                session = sessionReader,
                checkoutRepository = repo,
                analytics = AnalyticsTracker { }
            )
        } else {
            CheckoutViewModel(
                session = sessionReader,
                checkoutRepository = repo,
                analytics = AnalyticsTracker { },
                confirmationHandler = handler
            )
        }
    }

    private fun availablePayment(): CheckoutPaymentReadiness =
        CheckoutPaymentReadiness.Available(listOf(CheckoutPaymentGateway("gw-test", "Test Pay")))

    @Test
    fun `when initial delivery fulfillment is selected before first load finishes then it is preserved until logout`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val repo = FakeCheckoutRepository(
                baseFlow(
                    activeFulfillment = FulfillmentType.PICKUP,
                    selectedDeliveryMethodId = null
                )
            )
            val vm = createViewModel(sessionFlow, repo)
            try {
                // Имитируем переход CartNavKey.Checkout(DELIVERY) до первого завершения loadFlow.
                vm.onIntent(CheckoutIntent.SelectFulfillment(FulfillmentType.DELIVERY))
                runCurrent()
                assertEquals(FulfillmentType.DELIVERY, vm.state.value.fulfillment)

                // После выхода выбор способа получения сбрасывается.
                sessionFlow.value = null
                runCurrent()
                assertEquals(FulfillmentType.PICKUP, vm.state.value.fulfillment)
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    private fun sampleLine(
        quantity: Int = 2,
        quantityAvailable: Int? = 20,
        priorUnitPrice: Money? = null,
        issues: List<CartLineIssue> = emptyList()
    ): CartLine = CartLine(
        lineId = "l1",
        productId = "p1",
        variantId = "v1",
        productName = "Apple Juice",
        variantName = "1L",
        quantity = quantity,
        unitPrice = Money.ofMinor(199L, usd),
        priorUnitPrice = priorUnitPrice,
        totalPrice = Money.ofMinor(199L * quantity, usd),
        quantityAvailable = quantityAvailable,
        issues = issues
    )

    private fun baseFlow(
        activeFulfillment: FulfillmentType = FulfillmentType.PICKUP,
        selectedDeliveryMethodId: String? = "wh-1",
        collectionPoints: List<CheckoutCollectionPoint> = listOf(
            CheckoutCollectionPoint("wh-1", "1K Central", "Kazan, Baumana 1"),
            CheckoutCollectionPoint("wh-2", "1K North", "Kazan, Chistopolskaya 48")
        ),
        shippingRates: List<CheckoutShippingRate> = emptyList(),
        shippingAddressSummary: String? = null,
        lines: List<CartLine> = listOf(sampleLine()),
        discountAmount: Money? = Money.ofMinor(0L, usd),
        shippingAmountMinor: Long = 0L,
        totalAmountMinor: Long = 398L,
        paymentReadiness: CheckoutPaymentReadiness = CheckoutPaymentReadiness.Unavailable,
        defaultCountryCode: String? = "US"
    ): CheckoutFlowState = CheckoutFlowState(
        scope = scopeKey,
        snapshot = CartSnapshot(
            scope = scopeKey,
            lines = lines,
            totalQuantity = lines.sumOf { it.quantity },
            subtotalPrice = Money.ofMinor(398L, usd),
            shippingPrice = Money.ofMinor(shippingAmountMinor, usd),
            totalPrice = Money.ofMinor(totalAmountMinor, usd),
            hasActiveCheckout = true
        ),
        isShippingRequired = true,
        activeFulfillment = activeFulfillment,
        selectedDeliveryMethodId = selectedDeliveryMethodId,
        collectionPoints = collectionPoints,
        shippingRates = shippingRates,
        shippingAddressSummary = shippingAddressSummary,
        discountAmount = discountAmount,
        paymentReadiness = paymentReadiness,
        defaultCountryCode = defaultCountryCode
    )

    private class FakeCheckoutRepository(initialFlow: CheckoutFlowState) : CheckoutRepository {
        var nextLoadFlow: CheckoutFlowState = initialFlow
        var nextAddressFlow: CheckoutFlowState? = null
        var nextSelectMethodFlow: CheckoutFlowState? = null
        var nextSelectMethodError: Throwable? = null
        var completeCalls: Int = 0
        val addressUpdates = mutableListOf<CheckoutAddressInput>()
        val selectedMethods = mutableListOf<String?>()
        val notes = mutableListOf<String>()

        override suspend fun loadCheckoutFlow(): Result<CheckoutFlowState> = Result.success(nextLoadFlow)

        override suspend fun updateShippingAddress(address: CheckoutAddressInput): Result<CheckoutFlowState> {
            addressUpdates += address
            return Result.success(nextAddressFlow ?: nextLoadFlow)
        }

        override suspend fun selectDeliveryMethod(deliveryMethodId: String?): Result<CheckoutFlowState> {
            selectedMethods += deliveryMethodId
            val error = nextSelectMethodError
            return if (error != null) {
                Result.failure(error)
            } else {
                Result.success(nextSelectMethodFlow ?: nextLoadFlow.copy(selectedDeliveryMethodId = deliveryMethodId))
            }
        }

        override suspend fun updateCustomerNote(customerNote: String): Result<CheckoutFlowState> {
            notes += customerNote
            return Result.success(nextLoadFlow.copy(customerNote = customerNote))
        }

        override suspend fun completeCheckout(): Result<CheckoutCompletionOutcome> {
            completeCalls += 1
            return Result.success(CheckoutCompletionOutcome.Confirmed("T3JkZXI6MQ==", "1001"))
        }

        override suspend fun verifySubmittedOrder(): Result<CheckoutOrderRecoveryResult> =
            Result.success(CheckoutOrderRecoveryResult.OrderConfirmed("ord-1", "1001"))
    }
}
