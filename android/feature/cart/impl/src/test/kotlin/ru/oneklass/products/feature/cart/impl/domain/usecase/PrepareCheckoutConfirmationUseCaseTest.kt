package ru.oneklass.products.feature.cart.impl.domain.usecase

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
import ru.oneklass.products.feature.cart.api.domain.model.CartLineIssue
import ru.oneklass.products.feature.cart.api.domain.model.CartScopeKey
import ru.oneklass.products.feature.cart.api.domain.model.CartSnapshot
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutCollectionPoint
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationBlocker
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationPreparation
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationRequest
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutConfirmationResult
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFlowState
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentGateway
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutPaymentReadiness
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutShippingRate

class PrepareCheckoutConfirmationUseCaseTest {
    private val store = StoreId("store-1")
    private val buyer = AccessScope(
        userId = UserId("buyer-1"),
        role = UserRole.CUSTOMER,
        activeStoreId = store,
        allowedStoreIds = setOf(store),
        generation = SessionGeneration.INITIAL
    )
    private val scope = CartScopeKey(buyer.userId, store, "default-channel")
    private val usd = CurrencyCode("USD")

    @Test
    fun `when pickup data and payment gateway are ready then prepared confirmation is returned`() = runTest {
        val useCase = PrepareCheckoutConfirmationUseCaseImpl(sessionOf(buyer))
        val flow = validPickupFlow()

        val result = useCase(
            origin = buyer,
            request = CheckoutConfirmationRequest(
                flowState = flow,
                fulfillment = FulfillmentType.PICKUP,
                recipientName = " Алексей ",
                selectedPickupPointId = "wh-1",
                customerNote = " Позвонить заранее "
            )
        )

        val ready = result as CheckoutConfirmationPreparation.Ready
        assertEquals(FulfillmentType.PICKUP, ready.confirmation.fulfillment)
        assertEquals("wh-1", ready.confirmation.deliveryMethodId)
        assertEquals("Алексей", ready.confirmation.recipientName)
        assertNull(ready.confirmation.deliveryAddress)
        assertEquals("Позвонить заранее", ready.confirmation.customerNote)
        assertEquals("gw-test", ready.confirmation.paymentGatewayId)
        assertFalse(ready.confirmation.toString().contains("chk-"))
    }

    @Test
    fun `when delivery address and shipping rate are confirmed then prepared confirmation is returned`() = runTest {
        val useCase = PrepareCheckoutConfirmationUseCaseImpl(sessionOf(buyer))
        val flow = validDeliveryFlow()

        val result = useCase(
            origin = buyer,
            request = CheckoutConfirmationRequest(
                flowState = flow,
                fulfillment = FulfillmentType.DELIVERY,
                recipientName = "Мария",
                deliveryAddress = "123 Main St, New York, 10001",
                selectedShippingRateId = "sm-1"
            )
        )

        val ready = result as CheckoutConfirmationPreparation.Ready
        assertEquals(FulfillmentType.DELIVERY, ready.confirmation.fulfillment)
        assertEquals("sm-1", ready.confirmation.deliveryMethodId)
        assertEquals("123 Main St, New York, 10001", ready.confirmation.deliveryAddress)
        assertEquals(Money.ofMinor(698L, usd), ready.confirmation.totalPrice)
    }

    @Test
    fun `when session is missing employee or stale then session blocker is returned`() = runTest {
        val staleOrigin = buyer.copy(generation = SessionGeneration.INITIAL)
        val currentSession = buyer.copy(generation = SessionGeneration.INITIAL.next())
        val useCase = PrepareCheckoutConfirmationUseCaseImpl(sessionOf(currentSession))
        val request = CheckoutConfirmationRequest(
            flowState = validPickupFlow(),
            fulfillment = FulfillmentType.PICKUP,
            recipientName = "Алексей",
            selectedPickupPointId = "wh-1"
        )

        val nullResult = useCase(null, request) as CheckoutConfirmationPreparation.Blocked
        val staleResult = useCase(staleOrigin, request) as CheckoutConfirmationPreparation.Blocked
        val staffScope = buyer.copy(role = UserRole.EMPLOYEE)
        val staffUseCase = PrepareCheckoutConfirmationUseCaseImpl(sessionOf(staffScope))
        val staffResult = staffUseCase(staffScope, request) as CheckoutConfirmationPreparation.Blocked

        assertEquals(listOf(CheckoutConfirmationBlocker.SessionUnavailable), nullResult.blockers)
        assertEquals(listOf(CheckoutConfirmationBlocker.SessionUnavailable), staleResult.blockers)
        assertEquals(listOf(CheckoutConfirmationBlocker.SessionUnavailable), staffResult.blockers)
    }

    @Test
    fun `when draft is absent or belongs to another scope then draft blocker is returned`() = runTest {
        val useCase = PrepareCheckoutConfirmationUseCaseImpl(sessionOf(buyer))
        val foreignFlow = validPickupFlow().copy(
            scope = CartScopeKey(UserId("buyer-2"), store, "default-channel")
        )

        val missingDraft = useCase(
            buyer,
            CheckoutConfirmationRequest(flowState = null, fulfillment = FulfillmentType.PICKUP, recipientName = "A")
        ) as CheckoutConfirmationPreparation.Blocked
        val foreignDraft = useCase(
            buyer,
            CheckoutConfirmationRequest(
                flowState = foreignFlow,
                fulfillment = FulfillmentType.PICKUP,
                recipientName = "A",
                selectedPickupPointId = "wh-1"
            )
        ) as CheckoutConfirmationPreparation.Blocked

        assertEquals(listOf(CheckoutConfirmationBlocker.DraftUnavailable), missingDraft.blockers)
        assertEquals(listOf(CheckoutConfirmationBlocker.DraftUnavailable), foreignDraft.blockers)
    }

    @Test
    fun `when price changed stock insufficient recipient blank or payment unavailable then all blockers returned`() =
        runTest {
            val useCase = PrepareCheckoutConfirmationUseCaseImpl(sessionOf(buyer))
            val problematicLine = sampleLine(
                quantity = 3,
                quantityAvailable = 1,
                priorUnitPrice = Money.ofMinor(150L, usd),
                issues = listOf(
                    CartLineIssue.PriceChanged(Money.ofMinor(150L, usd), Money.ofMinor(199L, usd)),
                    CartLineIssue.InsufficientStock(availableQuantity = 1)
                )
            )
            val flow = validPickupFlow().copy(
                snapshot = validPickupFlow().snapshot.copy(lines = listOf(problematicLine)),
                collectionPoints = emptyList(),
                selectedDeliveryMethodId = null,
                paymentReadiness = CheckoutPaymentReadiness.Unavailable
            )

            val result = useCase(
                buyer,
                CheckoutConfirmationRequest(
                    flowState = flow,
                    fulfillment = FulfillmentType.PICKUP,
                    recipientName = "   ",
                    selectedPickupPointId = "wh-1"
                )
            ) as CheckoutConfirmationPreparation.Blocked

            assertTrue(CheckoutConfirmationBlocker.PriceChanged in result.blockers)
            assertTrue(CheckoutConfirmationBlocker.AvailabilityIssue in result.blockers)
            assertTrue(CheckoutConfirmationBlocker.RecipientNameRequired in result.blockers)
            assertTrue(CheckoutConfirmationBlocker.PickupPointsUnavailable in result.blockers)
            assertTrue(CheckoutConfirmationBlocker.PaymentUnavailable in result.blockers)
        }

    @Test
    fun `when delivery has no rates or unconfirmed rate then delivery blockers are returned`() = runTest {
        val useCase = PrepareCheckoutConfirmationUseCaseImpl(sessionOf(buyer))

        val emptyRates = useCase(
            buyer,
            CheckoutConfirmationRequest(
                flowState = validDeliveryFlow().copy(shippingRates = emptyList(), selectedDeliveryMethodId = null),
                fulfillment = FulfillmentType.DELIVERY,
                recipientName = "Мария",
                deliveryAddress = " ",
                selectedShippingRateId = "sm-1"
            )
        ) as CheckoutConfirmationPreparation.Blocked

        assertTrue(CheckoutConfirmationBlocker.DeliveryAddressRequired in emptyRates.blockers)
        assertTrue(CheckoutConfirmationBlocker.DeliveryUnavailable in emptyRates.blockers)

        val unconfirmedRate = useCase(
            buyer,
            CheckoutConfirmationRequest(
                flowState = validDeliveryFlow().copy(selectedDeliveryMethodId = null),
                fulfillment = FulfillmentType.DELIVERY,
                recipientName = "Мария",
                deliveryAddress = "Lenina 10",
                selectedShippingRateId = "sm-1"
            )
        ) as CheckoutConfirmationPreparation.Blocked

        assertEquals(listOf(CheckoutConfirmationBlocker.ShippingRateRequired), unconfirmedRate.blockers)
    }

    @Test
    fun `when shop confirms fulfillmentAllowUnpaid without gateways then preparation succeeds with allowUnpaid`() =
        runTest {
            val useCase = PrepareCheckoutConfirmationUseCaseImpl(sessionOf(buyer))
            val flow = validPickupFlow().copy(paymentReadiness = CheckoutPaymentReadiness.UnpaidAllowed())

            val result = useCase(
                origin = buyer,
                request = CheckoutConfirmationRequest(
                    flowState = flow,
                    fulfillment = FulfillmentType.PICKUP,
                    recipientName = "Алексей",
                    selectedPickupPointId = "wh-1"
                )
            )

            val ready = result as CheckoutConfirmationPreparation.Ready
            assertNull(ready.confirmation.paymentGatewayId)
            assertTrue(ready.confirmation.allowUnpaid)
        }

    @Test
    fun `when deferred handler runs in wave 2 then no order is created automatically`() = runTest {
        val handler = DeferredCheckoutConfirmationHandler()
        val useCase = PrepareCheckoutConfirmationUseCaseImpl(sessionOf(buyer))
        val ready = useCase(
            buyer,
            CheckoutConfirmationRequest(
                flowState = validPickupFlow(),
                fulfillment = FulfillmentType.PICKUP,
                recipientName = "Алексей",
                selectedPickupPointId = "wh-1"
            )
        ) as CheckoutConfirmationPreparation.Ready

        val deferred = handler.confirm(buyer, ready.confirmation)
        assertTrue(deferred is CheckoutConfirmationResult.DeferredForWave3)

        val blocked = handler.confirm(buyer, ready.confirmation.copy(paymentGatewayId = " "))
        assertTrue(blocked is CheckoutConfirmationResult.BlockedPaymentUnavailable)
    }

    private fun sessionOf(scope: AccessScope?): SessionReader = object : SessionReader {
        override val access = MutableStateFlow(scope).asStateFlow()
    }

    private fun sampleLine(
        quantity: Int = 2,
        quantityAvailable: Int? = 10,
        priorUnitPrice: Money? = null,
        issues: List<CartLineIssue> = emptyList()
    ): CartLine = CartLine(
        lineId = "line-1",
        productId = "prod-1",
        variantId = "var-1",
        productName = "Apple Juice",
        variantName = "1L",
        quantity = quantity,
        unitPrice = Money.ofMinor(199L, usd),
        priorUnitPrice = priorUnitPrice,
        totalPrice = Money.ofMinor(199L * quantity, usd),
        quantityAvailable = quantityAvailable,
        issues = issues
    )

    private fun validPickupFlow(): CheckoutFlowState = CheckoutFlowState(
        scope = scope,
        snapshot = CartSnapshot(
            scope = scope,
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
        paymentReadiness = CheckoutPaymentReadiness.Available(listOf(CheckoutPaymentGateway("gw-test", "Test Pay")))
    )

    private fun validDeliveryFlow(): CheckoutFlowState = validPickupFlow().copy(
        activeFulfillment = FulfillmentType.DELIVERY,
        selectedDeliveryMethodId = "sm-1",
        shippingRates = listOf(CheckoutShippingRate("sm-1", "Courier", Money.ofMinor(300L, usd))),
        snapshot = validPickupFlow().snapshot.copy(
            shippingPrice = Money.ofMinor(300L, usd),
            totalPrice = Money.ofMinor(698L, usd)
        )
    )
}
