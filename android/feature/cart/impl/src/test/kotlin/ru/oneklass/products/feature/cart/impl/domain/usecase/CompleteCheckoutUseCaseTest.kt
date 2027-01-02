package ru.oneklass.products.feature.cart.impl.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.cart.api.domain.model.CartErrorReason
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutAddressInput
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutCompletionOutcome
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFailureReason
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutOrderRecoveryResult
import ru.oneklass.products.feature.cart.api.domain.model.PreparedCheckoutConfirmation
import ru.oneklass.products.feature.cart.api.domain.repository.CheckoutRepository

class CompleteCheckoutUseCaseTest {
    private val store = StoreId("store-1")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val scope = CartScopeKey(buyer.userId, store, "default-channel")

    @Test
    fun `when payment gateway or unpaid mode is ready then repository outcome maps cleanly`() = runTest {
        val repo = StubCheckoutRepository(
            completeResult = Result.success(CheckoutCompletionOutcome.Confirmed("T3JkZXI6NDI=", "1042"))
        )
        val useCase = CompleteCheckoutUseCaseImpl(sessionOf(buyer), repo)
        val handler = SaleorCheckoutConfirmationHandler(useCase)

        val gatewayResult = handler.confirm(buyer, prepared(paymentGatewayId = "gw-test", allowUnpaid = false))
        assertEquals(CheckoutConfirmationResult.Confirmed("T3JkZXI6NDI=", "1042"), gatewayResult)

        repo.completeResult = Result.success(CheckoutCompletionOutcome.Confirmed("T3JkZXI6NDM=", "1043"))
        val unpaidResult = useCase(buyer, prepared(paymentGatewayId = null, allowUnpaid = true))
        assertEquals(CheckoutConfirmationResult.Confirmed("T3JkZXI6NDM=", "1043"), unpaidResult)
        assertEquals(2, repo.completeCalls)

        repo.completeResult = Result.success(
            CheckoutCompletionOutcome.ConfirmationRequired(
                confirmationData = """{"action":"3ds"}""",
                orderId = "T3JkZXI6NDQ=",
                orderNumber = "1044"
            )
        )
        val confirmationNeeded = useCase(buyer, prepared())
        assertEquals(
            CheckoutConfirmationResult.ConfirmationRequired(
                confirmationData = """{"action":"3ds"}""",
                orderId = "T3JkZXI6NDQ=",
                orderNumber = "1044"
            ),
            confirmationNeeded
        )

        repo.completeResult = Result.success(CheckoutCompletionOutcome.VerificationRequired("Timeout"))
        assertEquals(CheckoutConfirmationResult.VerificationRequired("Timeout"), useCase(buyer, prepared()))

        repo.completeResult = Result.success(CheckoutCompletionOutcome.BlockedPaymentUnavailable("No gateway"))
        assertEquals(CheckoutConfirmationResult.BlockedPaymentUnavailable("No gateway"), useCase(buyer, prepared()))
    }

    @Test
    fun `when payment is not permitted or session is invalid then completeCheckout is never called`() = runTest {
        val repo = StubCheckoutRepository(
            completeResult = Result.success(CheckoutCompletionOutcome.Confirmed("T3JkZXI6MQ==", "1001"))
        )
        val useCase = CompleteCheckoutUseCaseImpl(sessionOf(buyer), repo)

        val blocked = useCase(buyer, prepared(paymentGatewayId = null, allowUnpaid = false))
        assertTrue(blocked is CheckoutConfirmationResult.BlockedPaymentUnavailable)

        val blankGateway = useCase(buyer, prepared(paymentGatewayId = "   ", allowUnpaid = false))
        assertTrue(blankGateway is CheckoutConfirmationResult.BlockedPaymentUnavailable)

        val staff = buyer.copy(role = UserRole.EMPLOYEE)
        val staffUseCase = CompleteCheckoutUseCaseImpl(sessionOf(staff), repo)
        val staffResult = staffUseCase(staff, prepared()) as CheckoutConfirmationResult.Failed
        assertEquals(CheckoutFailureReason.UNAUTHORIZED, staffResult.reason)

        val foreignScopeResult = useCase(
            buyer,
            prepared(scope = CartScopeKey(UserId("buyer-2"), store, "default-channel"))
        ) as CheckoutConfirmationResult.Failed
        assertEquals(CheckoutFailureReason.UNAUTHORIZED, foreignScopeResult.reason)

        val staleOrigin = buyer.copy(generation = SessionGeneration.INITIAL)
        val newerSession = buyer.copy(generation = SessionGeneration.INITIAL.next())
        val staleUseCase = CompleteCheckoutUseCaseImpl(sessionOf(newerSession), repo)
        val staleResult = staleUseCase(staleOrigin, prepared()) as CheckoutConfirmationResult.Failed
        assertEquals(CheckoutFailureReason.UNAUTHORIZED, staleResult.reason)

        assertEquals(0, repo.completeCalls)
    }

    @Test
    fun `when session switches mid-completion then cancellation is propagated and result discarded`() = runTest {
        val sessionFlow = MutableStateFlow<AccessScope?>(buyer)
        val repo = StubCheckoutRepository(
            completeResult = Result.success(CheckoutCompletionOutcome.Confirmed("T3JkZXI6NQ==", "1005")),
            onComplete = { sessionFlow.value = null }
        )
        val useCase = CompleteCheckoutUseCaseImpl(
            session = object : SessionReader {
                override val access = sessionFlow.asStateFlow()
            },
            checkoutRepository = repo
        )

        val cancelled = try {
            useCase(buyer, prepared())
            false
        } catch (_: CancellationException) {
            true
        }
        assertTrue("Session change mid-completion must cancel stale confirmation", cancelled)
    }

    @Test
    fun `when repository fails with Saleor business errors then typed reason and refresh flag map accurately`() =
        runTest {
            val cases = listOf(
                Triple("CHECKOUT_NOT_FULLY_PAID", CheckoutFailureReason.PAYMENT_NOT_COMPLETED, true),
                Triple("INSUFFICIENT_STOCK", CheckoutFailureReason.INSUFFICIENT_STOCK, true),
                Triple("PRODUCT_UNAVAILABLE_FOR_PURCHASE", CheckoutFailureReason.PRODUCT_UNAVAILABLE, true),
                Triple("SHIPPING_METHOD_NOT_SET", CheckoutFailureReason.DELIVERY_METHOD_REQUIRED, true),
                Triple("DELIVERY_METHOD_NOT_APPLICABLE", CheckoutFailureReason.DELIVERY_METHOD_NOT_APPLICABLE, true),
                Triple("BILLING_ADDRESS_NOT_SET", CheckoutFailureReason.ADDRESS_REQUIRED, false),
                Triple("SHIPPING_ADDRESS_NOT_SET", CheckoutFailureReason.ADDRESS_REQUIRED, false),
                Triple("NO_LINES", CheckoutFailureReason.EMPTY_CHECKOUT, true),
                Triple("NOT_FOUND", CheckoutFailureReason.CHECKOUT_NOT_FOUND, true)
            )

            cases.forEach { (errorCode, expectedReason, expectedRefresh) ->
                val repo = StubCheckoutRepository(
                    completeResult = Result.failure(
                        CartOperationException(
                            reason = CartErrorReason.GRAPHQL_ERROR,
                            message = "Saleor error $errorCode",
                            errorCode = errorCode
                        )
                    )
                )
                val useCase = CompleteCheckoutUseCaseImpl(sessionOf(buyer), repo)
                val result = useCase(buyer, prepared()) as CheckoutConfirmationResult.Failed
                assertEquals("Unexpected reason for $errorCode", expectedReason, result.reason)
                assertEquals("Unexpected refresh flag for $errorCode", expectedRefresh, result.requiresRefresh)
            }

            val securityRepo = StubCheckoutRepository(completeResult = Result.failure(SecurityException("No auth")))
            val securityResult = CompleteCheckoutUseCaseImpl(sessionOf(buyer), securityRepo)(buyer, prepared())
                as CheckoutConfirmationResult.Failed
            assertEquals(CheckoutFailureReason.UNAUTHORIZED, securityResult.reason)
            assertFalse(securityResult.requiresRefresh)
        }

    private fun sessionOf(scope: AccessScope?): SessionReader = object : SessionReader {
        override val access = MutableStateFlow(scope).asStateFlow()
    }

    private fun prepared(
        scope: CartScopeKey = this.scope,
        paymentGatewayId: String? = "gw-test",
        allowUnpaid: Boolean = false
    ): PreparedCheckoutConfirmation = PreparedCheckoutConfirmation(
        scope = scope,
        fulfillment = FulfillmentType.PICKUP,
        deliveryMethodId = "wh-1",
        recipientName = "Алексей",
        paymentGatewayId = paymentGatewayId,
        allowUnpaid = allowUnpaid
    )

    private class StubCheckoutRepository(
        var completeResult: Result<CheckoutCompletionOutcome>,
        private val onComplete: () -> Unit = {}
    ) : CheckoutRepository {
        var completeCalls: Int = 0

        override suspend fun loadCheckoutFlow(): Result<CheckoutFlowState> = error("Not used")

        override suspend fun updateShippingAddress(address: CheckoutAddressInput): Result<CheckoutFlowState> =
            error("Not used")

        override suspend fun selectDeliveryMethod(deliveryMethodId: String?): Result<CheckoutFlowState> =
            error("Not used")

        override suspend fun updateCustomerNote(customerNote: String): Result<CheckoutFlowState> = error("Not used")

        override suspend fun completeCheckout(): Result<CheckoutCompletionOutcome> {
            completeCalls += 1
            onComplete()
            return completeResult
        }

        override suspend fun verifySubmittedOrder(): Result<CheckoutOrderRecoveryResult> = error("Not used")
    }
}
