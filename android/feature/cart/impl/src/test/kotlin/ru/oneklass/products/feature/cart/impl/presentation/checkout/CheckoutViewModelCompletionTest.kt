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
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFailureReason
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutShippingRate
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository

@OptIn(ExperimentalCoroutinesApi::class)
class CheckoutViewModelCompletionTest {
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
    fun `when shop allows unpaid fulfillment then payment status shows unpaid mode and submit completes order`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val repo = CompletionFakeCheckoutRepository(
                nextLoadFlow = baseFlow(paymentReadiness = CheckoutPaymentReadiness.UnpaidAllowed()),
                nextCompleteResult = Result.success(CheckoutCompletionOutcome.Confirmed("T3JkZXI6OTA=", "1090"))
            )
            val vm = createViewModel(sessionFlow, repo)
            try {
                runCurrent()
                val payment = vm.state.value.paymentStatus as CheckoutPaymentStatus.Available
                assertTrue(payment.isUnpaidAllowed)
                assertTrue(vm.state.value.canSubmit)

                vm.onIntent(CheckoutIntent.UpdateRecipientName("Алексей"))
                vm.onIntent(CheckoutIntent.SubmitOrder)
                runCurrent()

                assertEquals(1, repo.completeCalls)
                val confirmed = vm.state.value.submissionState as CheckoutSubmissionState.Confirmed
                assertEquals("1090", confirmed.orderNumber)
                assertEquals("T3JkZXI6OTA=", confirmed.orderId)
                assertEquals(FulfillmentType.PICKUP, confirmed.fulfillment)
                assertEquals(Money.ofMinor(398L, usd), confirmed.total)
                assertEquals("1K Central · Kazan, Baumana 1", confirmed.placeLabel)
                assertEquals(2, confirmed.itemCount)
                assertFalse(isCheckoutEditable(vm.state.value))

                val effectDeferred = CompletableDeferred<CheckoutEffect>()
                val collector = launch { effectDeferred.complete(vm.effects.first()) }
                vm.onIntent(CheckoutIntent.OpenConfirmedOrder)
                runCurrent()
                assertEquals(CheckoutEffect.OpenConfirmedOrder("T3JkZXI6OTA="), effectDeferred.await())
                collector.cancel()
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `when confirmationNeeded returned then banner prompts verify and VerifyOrderResult confirms order`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val repo = CompletionFakeCheckoutRepository(
            nextLoadFlow = baseFlow(paymentReadiness = CheckoutPaymentReadiness.UnpaidAllowed()),
            nextCompleteResult = Result.success(
                CheckoutCompletionOutcome.ConfirmationRequired(
                    confirmationData = """{"action":"3ds"}""",
                    orderId = "T3JkZXI6OTE=",
                    orderNumber = "1091"
                )
            ),
            nextVerifyResult = Result.success(CheckoutOrderRecoveryResult.OrderConfirmed("T3JkZXI6OTE=", "1091"))
        )
        val vm = createViewModel(sessionFlow, repo)
        try {
            runCurrent()
            vm.onIntent(CheckoutIntent.UpdateRecipientName("Алексей"))
            vm.onIntent(CheckoutIntent.SubmitOrder)
            runCurrent()

            assertTrue(vm.state.value.submissionState is CheckoutSubmissionState.ConfirmationRequired)
            assertEquals(CheckoutDockAction.VERIFY_RESULT, resolveCheckoutDockState(vm.state.value).action)
            assertFalse(vm.state.value.canSubmit)

            // Повторное нажатие SubmitOrder в состоянии ConfirmationRequired игнорируется.
            vm.onIntent(CheckoutIntent.SubmitOrder)
            runCurrent()
            assertEquals(1, repo.completeCalls)

            vm.onIntent(CheckoutIntent.VerifyOrderResult)
            runCurrent()
            val confirmed = vm.state.value.submissionState as CheckoutSubmissionState.Confirmed
            assertEquals("1091", confirmed.orderNumber)
            assertEquals("T3JkZXI6OTE=", confirmed.orderId)
            assertEquals(FulfillmentType.PICKUP, confirmed.fulfillment)
            assertEquals(Money.ofMinor(398L, usd), confirmed.total)
            assertEquals("1K Central · Kazan, Baumana 1", confirmed.placeLabel)
            assertEquals(2, confirmed.itemCount)
            assertFalse(isCheckoutEditable(vm.state.value))

            val effectDeferred = CompletableDeferred<CheckoutEffect>()
            val collector = launch { effectDeferred.complete(vm.effects.first()) }
            vm.onIntent(CheckoutIntent.OpenConfirmedOrder)
            runCurrent()
            assertEquals(CheckoutEffect.OpenConfirmedOrder("T3JkZXI6OTE="), effectDeferred.await())
            collector.cancel()
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when completion fails with stock error then flow auto-reloads preserving form and showing review`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val initialFlow = baseFlow(paymentReadiness = CheckoutPaymentReadiness.UnpaidAllowed())
        val updatedLine = sampleLine(
            quantity = 2,
            quantityAvailable = 1,
            issues = listOf(CartLineIssue.InsufficientStock(availableQuantity = 1))
        )
        val repo = CompletionFakeCheckoutRepository(
            nextLoadFlow = initialFlow,
            nextCompleteResult = Result.failure(
                CartOperationException(
                    reason = CartErrorReason.INSUFFICIENT_STOCK,
                    message = "Insufficient stock",
                    errorCode = "INSUFFICIENT_STOCK"
                )
            )
        )
        val vm = createViewModel(sessionFlow, repo)
        try {
            runCurrent()
            assertEquals(1, repo.loadCalls)
            vm.onIntent(CheckoutIntent.UpdateRecipientName("Алексей"))

            repo.nextLoadFlow = initialFlow.copy(
                snapshot = initialFlow.snapshot.copy(lines = listOf(updatedLine))
            )
            vm.onIntent(CheckoutIntent.SubmitOrder)
            runCurrent()

            assertEquals("Stock error must trigger automatic CheckoutFlowState reload", 2, repo.loadCalls)
            assertEquals("Алексей", vm.state.value.recipientName)
            val failed = vm.state.value.submissionState as CheckoutSubmissionState.Failed
            assertEquals(CheckoutFailureReason.INSUFFICIENT_STOCK, failed.reason)
            assertTrue(vm.state.value.priceReview is CheckoutPriceReviewState.Required)
            assertFalse(vm.state.value.canSubmit)
            assertEquals(CheckoutDockAction.RETURN_TO_CART, resolveCheckoutDockState(vm.state.value).action)
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when completion fails with retryable error or user logs out mid-submit then state handles safely`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val repo = CompletionFakeCheckoutRepository(
            nextLoadFlow = baseFlow(paymentReadiness = CheckoutPaymentReadiness.UnpaidAllowed()),
            nextCompleteResult = Result.failure(
                CartOperationException(
                    reason = CartErrorReason.GRAPHQL_ERROR,
                    message = "Address incomplete",
                    errorCode = "BILLING_ADDRESS_NOT_SET"
                )
            )
        )
        val vm = createViewModel(sessionFlow, repo)
        try {
            runCurrent()
            vm.onIntent(CheckoutIntent.UpdateRecipientName("Алексей"))
            vm.onIntent(CheckoutIntent.SubmitOrder)
            runCurrent()

            val failed = vm.state.value.submissionState as CheckoutSubmissionState.Failed
            assertEquals(CheckoutFailureReason.ADDRESS_REQUIRED, failed.reason)
            assertEquals("Алексей", vm.state.value.recipientName)
            assertTrue(vm.state.value.canSubmit)

            // Повторная отправка с выходом из аккаунта посреди запроса отбрасывает устаревший результат.
            val gate = CompletableDeferred<Result<CheckoutCompletionOutcome>>()
            repo.completeGate = gate
            vm.onIntent(CheckoutIntent.SubmitOrder)
            runCurrent()
            assertEquals(CheckoutSubmissionState.Submitting, vm.state.value.submissionState)

            sessionFlow.value = null
            gate.complete(Result.success(CheckoutCompletionOutcome.Confirmed("T3JkZXI6OTI=", "1092")))
            runCurrent()

            assertEquals(CheckoutSubmissionState.Idle, vm.state.value.submissionState)
            assertTrue(vm.state.value.lines.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `when delivery order confirms then rich confirmed summary carries shipping address total and opens order`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
            val deliveryFlow = baseFlow(paymentReadiness = CheckoutPaymentReadiness.UnpaidAllowed()).copy(
                activeFulfillment = FulfillmentType.DELIVERY,
                selectedDeliveryMethodId = "rate-1",
                shippingAddressSummary = "Kazan, Lenina 10, Apt 4",
                shippingRates = listOf(CheckoutShippingRate("rate-1", "Courier", Money.ofMinor(150L, usd))),
                snapshot = baseFlow(CheckoutPaymentReadiness.UnpaidAllowed()).snapshot.copy(
                    shippingPrice = Money.ofMinor(150L, usd),
                    totalPrice = Money.ofMinor(548L, usd)
                )
            )
            val repo = CompletionFakeCheckoutRepository(
                nextLoadFlow = deliveryFlow,
                nextCompleteResult = Result.success(CheckoutCompletionOutcome.Confirmed("T3JkZXI6OTU=", "1095"))
            )
            val vm = createViewModel(sessionFlow, repo)
            try {
                runCurrent()
                vm.onIntent(CheckoutIntent.UpdateRecipientName("Алексей"))
                vm.onIntent(CheckoutIntent.SubmitOrder)
                runCurrent()

                val confirmed = vm.state.value.submissionState as CheckoutSubmissionState.Confirmed
                assertEquals("T3JkZXI6OTU=", confirmed.orderId)
                assertEquals("1095", confirmed.orderNumber)
                assertEquals(FulfillmentType.DELIVERY, confirmed.fulfillment)
                assertEquals(Money.ofMinor(548L, usd), confirmed.total)
                assertEquals("Kazan, Lenina 10, Apt 4", confirmed.placeLabel)
                assertEquals(2, confirmed.itemCount)
                assertFalse(isCheckoutEditable(vm.state.value))
                assertEquals(CheckoutDockAction.OPEN_ORDER, resolveCheckoutDockState(vm.state.value).action)

                val effectDeferred = CompletableDeferred<CheckoutEffect>()
                val collector = launch { effectDeferred.complete(vm.effects.first()) }
                vm.onIntent(CheckoutIntent.OpenConfirmedOrder)
                runCurrent()
                assertEquals(CheckoutEffect.OpenConfirmedOrder("T3JkZXI6OTU="), effectDeferred.await())
                collector.cancel()
            } finally {
                vm.viewModelScope.cancel()
                runCurrent()
                Dispatchers.resetMain()
            }
        }

    private fun createViewModel(
        sessionFlow: MutableStateFlow<AccessScope?>,
        repo: CheckoutRepository
    ): CheckoutViewModel = CheckoutViewModel(
        session = object : SessionReader {
            override val access = sessionFlow.asStateFlow()
        },
        checkoutRepository = repo,
        analytics = AnalyticsTracker { }
    )

    private fun sampleLine(
        quantity: Int = 2,
        quantityAvailable: Int? = 20,
        issues: List<CartLineIssue> = emptyList()
    ): CartLine = CartLine(
        lineId = "l1",
        productId = "p1",
        variantId = "v1",
        productName = "Apple Juice",
        variantName = "1L",
        quantity = quantity,
        unitPrice = Money.ofMinor(199L, usd),
        totalPrice = Money.ofMinor(199L * quantity, usd),
        quantityAvailable = quantityAvailable,
        issues = issues
    )

    private fun baseFlow(paymentReadiness: CheckoutPaymentReadiness): CheckoutFlowState = CheckoutFlowState(
        scope = scopeKey,
        snapshot = CartSnapshot(
            scope = scopeKey,
            lines = listOf(sampleLine()),
            totalQuantity = 2,
            subtotalPrice = Money.ofMinor(398L, usd),
            shippingPrice = Money.ofMinor(0L, usd),
            totalPrice = Money.ofMinor(398L, usd),
            hasActiveCheckout = true
        ),
        isShippingRequired = true,
        activeFulfillment = FulfillmentType.PICKUP,
        selectedDeliveryMethodId = "wh-1",
        collectionPoints = listOf(CheckoutCollectionPoint("wh-1", "1K Central", "Kazan, Baumana 1")),
        paymentReadiness = paymentReadiness,
        defaultCountryCode = "US"
    )

    private class CompletionFakeCheckoutRepository(
        var nextLoadFlow: CheckoutFlowState,
        var nextCompleteResult: Result<CheckoutCompletionOutcome>,
        var nextVerifyResult: Result<CheckoutOrderRecoveryResult> =
            Result.success(CheckoutOrderRecoveryResult.NotFound)
    ) : CheckoutRepository {
        var loadCalls: Int = 0
        var completeCalls: Int = 0
        var completeGate: CompletableDeferred<Result<CheckoutCompletionOutcome>>? = null

        override suspend fun loadCheckoutFlow(): Result<CheckoutFlowState> {
            loadCalls += 1
            return Result.success(nextLoadFlow)
        }

        override suspend fun updateShippingAddress(address: CheckoutAddressInput): Result<CheckoutFlowState> =
            Result.success(nextLoadFlow)

        override suspend fun selectDeliveryMethod(deliveryMethodId: String?): Result<CheckoutFlowState> =
            Result.success(nextLoadFlow.copy(selectedDeliveryMethodId = deliveryMethodId))

        override suspend fun updateCustomerNote(customerNote: String): Result<CheckoutFlowState> =
            Result.success(nextLoadFlow.copy(customerNote = customerNote))

        override suspend fun completeCheckout(): Result<CheckoutCompletionOutcome> {
            completeCalls += 1
            val gate = completeGate
            return gate?.await() ?: nextCompleteResult
        }

        override suspend fun verifySubmittedOrder(): Result<CheckoutOrderRecoveryResult> = nextVerifyResult
    }
}
