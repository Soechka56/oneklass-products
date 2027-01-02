package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.feature.orders.api.domain.model.CustomerOrderDetails
import ru.oneklass.products.feature.orders.api.domain.model.DeliveryStatusSource
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyState
import ru.oneklass.products.feature.orders.api.domain.model.OrderDeliveryInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderDeliveryPartnerClaim
import ru.oneklass.products.feature.orders.api.domain.model.OrderHistoryItemMeta
import ru.oneklass.products.feature.orders.api.domain.model.OrderLineItem
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentInfo
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentState
import ru.oneklass.products.feature.orders.api.domain.model.OrderPickupReadiness
import ru.oneklass.products.feature.orders.api.domain.model.OrderServerCapabilities
import ru.oneklass.products.feature.orders.api.domain.model.OrderShortageLineDiff
import ru.oneklass.products.feature.orders.api.domain.model.OrderShortageProposal
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary

class CustomerOrderUiMapperTest {
    private val buyer =
        AccessScope(UserId("buyer-1"), UserRole.CUSTOMER, StoreId("store-1"), generation = SessionGeneration.INITIAL)
    private val usd = CurrencyCode("USD")

    @Test
    fun `when paid placed pickup order maps to ui state then payment is shown while pickup code stays blocked`() {
        val details = sampleDetails(status = OrderStatus.Placed, pickupReadiness = OrderPickupReadiness.NOT_READY)

        val uiState = CustomerOrderUiMapper.mapDetailsToUiState(
            details = details,
            origin = buyer,
            showBackButton = true,
            paymentLabelProvider = OrderPaymentLabelProvider { "PAID_LABEL" }
        )

        assertEquals("1042", uiState.displayNumber)
        assertEquals("2027-01-01", uiState.createdAtLabel)
        assertEquals("PAID_LABEL", uiState.paymentStatusLabel)
        assertEquals(1, uiState.lines.size)
        assertEquals("Apple Juice · 1L", uiState.lines.single().title)
        assertFalse(uiState.pickupHandoff.canRequestCode)
        assertNull(uiState.pickupHandoff.serverIssuedCode)
        assertNull(uiState.review)
    }

    @Test
    fun `when pickup order is explicitly ready then handoff reflects server capability and server code only`() {
        val saleorDefaultReady =
            sampleDetails(status = OrderStatus.Ready, pickupReadiness = OrderPickupReadiness.READY_FOR_PICKUP)
        val defaultUi = CustomerOrderUiMapper.mapDetailsToUiState(
            details = saleorDefaultReady,
            origin = buyer,
            showBackButton = false,
            paymentLabelProvider = OrderPaymentLabelProvider { it.name }
        )
        assertTrue(defaultUi.pickupHandoff.isOwnerVerified)
        assertFalse(defaultUi.pickupHandoff.canRequestCode)
        assertTrue(defaultUi.pickupHandoff.isCodeIssuanceUnsupported)
        assertNull(defaultUi.pickupHandoff.serverIssuedCode)
        assertFalse(defaultUi.showBackButton)

        val capableReady = saleorDefaultReady.copy(
            capabilities = OrderServerCapabilities(canIssuePickupCode = true)
        )
        val capableUi = CustomerOrderUiMapper.mapDetailsToUiState(
            details = capableReady,
            origin = buyer,
            showBackButton = true,
            paymentLabelProvider = OrderPaymentLabelProvider { it.name }
        )
        assertTrue(capableUi.pickupHandoff.canRequestCode)
        assertFalse(capableUi.pickupHandoff.isCodeIssuanceUnsupported)
        assertNull(capableUi.pickupHandoff.serverIssuedCode)

        val serverCodeReady = saleorDefaultReady.copy(serverIssuedPickupCode = " 482910 ")
        val serverCodeUi = CustomerOrderUiMapper.mapDetailsToUiState(
            details = serverCodeReady,
            origin = buyer,
            showBackButton = true,
            paymentLabelProvider = OrderPaymentLabelProvider { it.name }
        )
        assertEquals("482910", serverCodeUi.pickupHandoff.serverIssuedCode)
        assertFalse(serverCodeUi.pickupHandoff.canRequestCode)
        assertFalse(serverCodeUi.pickupHandoff.isCodeIssuanceUnsupported)
    }

    @Test
    fun `when shortage proposal and delivery partner claim map then capabilities and sources stay honest`() {
        val proposal = OrderShortageProposal(
            changedLines = listOf(
                OrderShortageLineDiff(
                    lineId = "l1",
                    productName = "Apple Juice",
                    orderedQuantity = 2,
                    availableQuantity = 0,
                    originalLineTotal = Money.ofMinor(398L, usd),
                    recalculatedLineTotal = Money.ofMinor(0L, usd),
                    reason = "Out of stock"
                )
            ),
            originalTotal = Money.ofMinor(398L, usd),
            recalculatedTotal = Money.ofMinor(0L, usd),
            canAcceptOnServer = true,
            canCancelOnServer = true
        )
        val shortageDetails = sampleDetails(
            status = OrderStatus.NeedsReview,
            pickupReadiness = OrderPickupReadiness.NOT_READY
        ).copy(
            shortageProposal = proposal,
            capabilities = OrderServerCapabilities(canRespondToShortage = true, canCancelOrder = true)
        )
        val reviewUi = CustomerOrderUiMapper.mapDetailsToUiState(
            details = shortageDetails,
            origin = buyer,
            showBackButton = true,
            paymentLabelProvider = OrderPaymentLabelProvider { it.name }
        ).review!!
        assertTrue(reviewUi.isCompositionEmpty)
        assertTrue(reviewUi.canAcceptPermission)
        assertTrue(reviewUi.canCancelPermission)

        val deliveryDetails = sampleDetails(
            status = OrderStatus.InDelivery,
            pickupReadiness = OrderPickupReadiness.NOT_APPLICABLE
        ).copy(
            summary = sampleDetails(OrderStatus.InDelivery, OrderPickupReadiness.NOT_APPLICABLE).summary.copy(
                fulfillment = FulfillmentType.DELIVERY
            ),
            delivery = OrderDeliveryInfo(
                fulfillmentType = FulfillmentType.DELIVERY,
                storeId = StoreId("store-1"),
                shippingMethodName = "Partner Courier",
                trackingNumbers = listOf("TRK-1"),
                partnerClaim = OrderDeliveryPartnerClaim(
                    claimId = "f-10",
                    partnerName = "Partner Courier",
                    trackingNumbers = listOf("TRK-1"),
                    confirmedFulfillmentStatuses = listOf("FULFILLED"),
                    statusSource = DeliveryStatusSource.SALEOR_FULFILLMENT
                )
            )
        )
        val deliveryUi = CustomerOrderUiMapper.mapDetailsToUiState(
            details = deliveryDetails,
            origin = buyer,
            showBackButton = true,
            paymentLabelProvider = OrderPaymentLabelProvider { it.name }
        )
        assertFalse(deliveryUi.partnerIsDemo)
        assertEquals("f-10", deliveryUi.deliveryPartner?.claimId)
        assertEquals(listOf("FULFILLED"), deliveryUi.deliveryPartner?.confirmedStatuses)
        assertEquals(DeliveryStatusSource.SALEOR_FULFILLMENT, deliveryUi.deliveryPartner?.statusSource)
    }

    @Test
    fun `when history metadata and delivery breakdown map then totals tracking and assembly are preserved`() {
        val historyMeta = CustomerOrderUiMapper.mapHistoryMetadata(
            mapOf(
                "T3JkZXI6MQ==" to OrderHistoryItemMeta(
                    displayNumber = " 1042 ",
                    createdAtIso = "2027-01-01T12:30:00+00:00",
                    lineCount = 3,
                    storeName = " 1K Central "
                )
            )
        )
        assertEquals("1042", historyMeta["T3JkZXI6MQ=="]?.displayNumber)
        assertEquals("2027-01-01", historyMeta["T3JkZXI6MQ=="]?.createdAtLabel)
        assertEquals(3, historyMeta["T3JkZXI6MQ=="]?.lineCount)
        assertEquals("1K Central", historyMeta["T3JkZXI6MQ=="]?.storeName)

        val details = sampleDetails(
            status = OrderStatus.Picking,
            pickupReadiness = OrderPickupReadiness.NOT_READY
        ).copy(
            shippingPrice = Money.ofMinor(100L, usd),
            undiscountedTotal = Money.ofMinor(550L, usd),
            assembly = OrderAssemblyInfo(OrderAssemblyState.IN_PROGRESS, 2, 0),
            delivery = OrderDeliveryInfo(
                fulfillmentType = FulfillmentType.DELIVERY,
                storeId = StoreId("store-1"),
                shippingMethodName = "Courier",
                shippingAddressSummary = "Kazan, Lenina 10",
                shippingPrice = Money.ofMinor(100L, usd),
                trackingNumbers = listOf("TRK-1")
            )
        )
        val uiState = CustomerOrderUiMapper.mapDetailsToUiState(
            details = details,
            origin = buyer,
            showBackButton = true,
            paymentLabelProvider = OrderPaymentLabelProvider { "PAID" },
            assemblyLabelProvider = OrderAssemblyLabelProvider { "В процессе (0 из 2)" }
        )

        assertEquals(Money.ofMinor(398L, usd), uiState.subtotal)
        assertEquals(Money.ofMinor(100L, usd), uiState.shippingPrice)
        assertEquals(Money.ofMinor(152L, usd), uiState.discount)
        assertEquals("В процессе (0 из 2)", uiState.assemblyStatusLabel)
        assertEquals(listOf("TRK-1"), uiState.trackingNumbers)
        assertEquals(0, uiState.lines.single().pickedQuantity)
    }

    private fun sampleDetails(status: OrderStatus, pickupReadiness: OrderPickupReadiness): CustomerOrderDetails {
        val summary =
            OrderSummary(
                "ord-1",
                buyer.userId,
                StoreId("store-1"),
                FulfillmentType.PICKUP,
                status,
                Money.ofMinor(398L, usd)
            )
        return CustomerOrderDetails(
            summary = summary,
            number = "1042",
            createdAtIso = "2027-01-01T12:30:00+00:00",
            subtotal = Money.ofMinor(398L, usd),
            total = Money.ofMinor(398L, usd),
            currency = usd,
            lines = listOf(
                OrderLineItem(
                    lineId = "l1",
                    productName = "Apple Juice",
                    variantName = "1L",
                    orderedQuantity = 2,
                    fulfilledQuantity = 0,
                    unitPrice = Money.ofMinor(199L, usd),
                    totalPrice = Money.ofMinor(398L, usd)
                )
            ),
            delivery = OrderDeliveryInfo(FulfillmentType.PICKUP, StoreId("store-1"), storeName = "1K Central"),
            payment = OrderPaymentInfo(state = OrderPaymentState.PAID, isPaid = true),
            assembly = OrderAssemblyInfo(OrderAssemblyState.NOT_STARTED, 2, 0),
            pickupReadiness = pickupReadiness
        )
    }
}
