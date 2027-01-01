package ru.oneklass.products.feature.cart.impl.presentation.checkout

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import ru.oneklass.products.feature.cart.api.domain.model.CartLine
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutAddressInput
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutCollectionPoint
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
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
    fun `when payment gateway is unavailable then submission is blocked and UC-02 verify works`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val flow = CheckoutFlowState(
            scope = scopeKey,
            snapshot = CartSnapshot(
                scope = scopeKey,
                lines = listOf(
                    CartLine(
                        lineId = "l1",
                        productId = "p1",
                        variantId = "v1",
                        productName = "Apple Juice",
                        variantName = "1L",
                        quantity = 2,
                        unitPrice = Money.ofMinor(199L, usd),
                        totalPrice = Money.ofMinor(398L, usd)
                    )
                ),
                totalQuantity = 2,
                subtotalPrice = Money.ofMinor(398L, usd),
                totalPrice = Money.ofMinor(398L, usd),
                hasActiveCheckout = true
            ),
            isShippingRequired = true,
            activeFulfillment = FulfillmentType.PICKUP,
            selectedDeliveryMethodId = "wh-1",
            collectionPoints = listOf(CheckoutCollectionPoint("wh-1", "1K Central", "Kazan, Baumana 1")),
            paymentReadiness = CheckoutPaymentReadiness.Unavailable
        )
        val repository = object : CheckoutRepository {
            override suspend fun loadCheckoutFlow(): Result<CheckoutFlowState> = Result.success(flow)

            override suspend fun updateShippingAddress(address: CheckoutAddressInput): Result<CheckoutFlowState> =
                Result.success(flow)

            override suspend fun selectDeliveryMethod(deliveryMethodId: String?): Result<CheckoutFlowState> =
                Result.success(flow.copy(selectedDeliveryMethodId = deliveryMethodId))

            override suspend fun updateCustomerNote(customerNote: String): Result<CheckoutFlowState> =
                Result.success(flow.copy(customerNote = customerNote))

            override suspend fun verifySubmittedOrder(): Result<CheckoutOrderRecoveryResult> =
                Result.success(CheckoutOrderRecoveryResult.OrderConfirmed("ord-1", "1001"))
        }

        val vm = CheckoutViewModel(
            session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            },
            checkoutRepository = repository,
            analytics = AnalyticsTracker { }
        )
        try {
            runCurrent()
            assertTrue(vm.state.value.paymentStatus is CheckoutPaymentStatus.Unavailable)
            assertTrue(vm.state.value.submissionState is CheckoutSubmissionState.PaymentUnavailable)
            assertFalse(vm.state.value.canSubmit)
            assertEquals(1, vm.state.value.pickupPoints.size)

            vm.onIntent(CheckoutIntent.SubmitOrder)
            runCurrent()
            assertTrue(vm.state.value.submissionState is CheckoutSubmissionState.PaymentUnavailable)

            vm.onIntent(CheckoutIntent.VerifyOrderResult)
            runCurrent()
            assertEquals(CheckoutSubmissionState.Confirmed("1001"), vm.state.value.submissionState)

            sessionFlow.value = null
            runCurrent()
            assertTrue(vm.state.value.lines.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }
}
