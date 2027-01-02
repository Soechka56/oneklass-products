package ru.oneklass.products.feature.orders.impl.data.mapper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.feature.orders.api.domain.model.DeliveryStatusSource
import ru.oneklass.products.feature.orders.api.domain.model.OrderAssemblyState
import ru.oneklass.products.feature.orders.api.domain.model.OrderPaymentState
import ru.oneklass.products.feature.orders.api.domain.model.OrderPickupReadiness
import ru.oneklass.products.feature.orders.api.domain.model.OrderServerCapabilities
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrderDto
import ru.oneklass.products.feature.orders.impl.data.dto.SaleorOrdersHistoryResponseDto
import ru.oneklass.products.feature.orders.impl.data.ordersTestJson
import ru.oneklass.products.feature.orders.impl.data.sampleOrderJson

class SaleorOrderMapperTest {
    private val buyerId = UserId("buyer-1")

    @Test
    fun `when paid unfulfilled pickup order is mapped then payment assembly and pickup readiness stay separate`() {
        val dto = ordersTestJson.decodeFromString(
            SaleorOrderDto.serializer(),
            sampleOrderJson(
                id = "ord-paid",
                status = "UNFULFILLED",
                paymentStatus = "FULLY_CHARGED",
                isPaid = true,
                isPickup = true
            )
        )

        val details = SaleorOrderMapper.mapOrderDetails(dto, expectedOrderId = "ord-paid", expectedOwnerId = buyerId)
        val usd = CurrencyCode("USD")

        assertEquals(OrderStatus.Placed, details.summary.status)
        assertEquals(OrderPaymentState.PAID, details.payment.state)
        assertTrue(details.payment.isPaid)
        assertEquals(OrderAssemblyState.NOT_STARTED, details.assembly.state)
        assertEquals(OrderPickupReadiness.NOT_READY, details.pickupReadiness)
        assertFalse(details.summary.status.allowsPickupCodeDisplay)

        assertEquals(Money.ofMinor(1250L, usd), details.total)
        assertEquals(Money.ofMinor(1050L, usd), details.subtotal)
        assertEquals(Money.ofMinor(200L, usd), details.shippingPrice)
        assertEquals(Money.ofMinor(-150L, usd), details.payment.totalBalance)
        assertEquals("FRESH10", details.voucherCode)
        assertEquals("Ring bell", details.customerNote)
        assertEquals(1, details.lines.size)
        assertEquals(2, details.lines.single().orderedQuantity)
        assertEquals(1, details.lines.single().fulfilledQuantity)
    }

    @Test
    fun `when order status is unknown or future value then mapper returns Unknown without crashing`() {
        val dto = ordersTestJson.decodeFromString(
            SaleorOrderDto.serializer(),
            sampleOrderJson(
                id = "ord-unknown",
                status = "FUTURE_CUSTOM_WORKFLOW",
                paymentStatus = "PENDING",
                isPaid = false,
                isPickup = true
            )
        )

        val details = SaleorOrderMapper.mapOrderDetails(dto, expectedOrderId = "ord-unknown", expectedOwnerId = buyerId)

        assertEquals(OrderStatus.Unknown("FUTURE_CUSTOM_WORKFLOW"), details.summary.status)
        assertFalse(details.summary.status.isKnown)
        assertEquals(OrderPaymentState.PENDING, details.payment.state)
        assertEquals(OrderAssemblyState.UNKNOWN, details.assembly.state)
        assertEquals(OrderPickupReadiness.UNKNOWN, details.pickupReadiness)
    }

    @Test
    fun `when pickup has explicit ready marker vs delivery fulfilled then pickup readiness differs accurately`() {
        val readyPickupDto = ordersTestJson.decodeFromString(
            SaleorOrderDto.serializer(),
            sampleOrderJson(
                id = "ord-ready",
                status = "FULFILLED",
                isPickup = true,
                metadataJson = """{ "key": "oneklass_pickup_ready", "value": "true" }"""
            )
        )
        val readyPickup = SaleorOrderMapper.mapOrderDetails(readyPickupDto, "ord-ready", buyerId)
        assertEquals(OrderStatus.Ready, readyPickup.summary.status)
        assertEquals(OrderAssemblyState.COMPLETED, readyPickup.assembly.state)
        assertEquals(OrderPickupReadiness.READY_FOR_PICKUP, readyPickup.pickupReadiness)
        assertTrue(readyPickup.summary.status.allowsPickupCodeDisplay)
        assertNull(readyPickup.serverIssuedPickupCode)
        assertEquals(OrderServerCapabilities.SALEOR_DEFAULT, readyPickup.capabilities)
        assertNull(readyPickup.delivery.partnerClaim)

        val deliveryDto = ordersTestJson.decodeFromString(
            SaleorOrderDto.serializer(),
            sampleOrderJson(
                id = "ord-del",
                status = "FULFILLED",
                isPickup = false,
                fulfillmentsJson = """{ "id": "f-1", "status": "FULFILLED", "trackingNumber": "TRK-99" }"""
            )
        )
        val delivery = SaleorOrderMapper.mapOrderDetails(deliveryDto, "ord-del", buyerId)
        assertEquals(FulfillmentType.DELIVERY, delivery.summary.fulfillment)
        assertEquals(OrderStatus.Delivered, delivery.summary.status)
        assertEquals(OrderPickupReadiness.NOT_APPLICABLE, delivery.pickupReadiness)
        assertEquals(listOf("TRK-99"), delivery.delivery.trackingNumbers)
        assertEquals("Kazan, Lenina 10, Apt 4", delivery.delivery.shippingAddressSummary)
        val claim = delivery.delivery.partnerClaim!!
        assertEquals("f-1", claim.claimId)
        assertEquals("Partner Courier", claim.partnerName)
        assertEquals(listOf("TRK-99"), claim.trackingNumbers)
        assertEquals(listOf("FULFILLED"), claim.confirmedFulfillmentStatuses)
        assertEquals(DeliveryStatusSource.SALEOR_FULFILLMENT, claim.statusSource)

        val unfulfilledDeliveryDto = ordersTestJson.decodeFromString(
            SaleorOrderDto.serializer(),
            sampleOrderJson(
                id = "ord-del-new",
                status = "UNFULFILLED",
                isPickup = false,
                fulfillmentsJson = ""
            )
        )
        val unfulfilledDelivery = SaleorOrderMapper.mapOrderDetails(unfulfilledDeliveryDto, "ord-del-new", buyerId)
        val emptyClaim = unfulfilledDelivery.delivery.partnerClaim!!
        assertNull(emptyClaim.claimId)
        assertEquals("Partner Courier", emptyClaim.partnerName)
        assertTrue(emptyClaim.trackingNumbers.isEmpty())
        assertTrue(emptyClaim.confirmedFulfillmentStatuses.isEmpty())
        assertEquals(DeliveryStatusSource.NONE, emptyClaim.statusSource)
    }

    @Test
    fun `when history page is mapped then metadataByOrderId includes number date lineCount and storeName`() {
        val ord1 = sampleOrderJson(id = "T3JkZXI6MQ==", ownerId = buyerId.value, number = "1042", isPickup = true)
        val ord2WithoutLines = """
            {
              "id": "T3JkZXI6Mg==",
              "number": "1043",
              "created": "2027-01-02T14:30:00+00:00",
              "status": "UNFULFILLED",
              "user": { "id": "${buyerId.value}" },
              "shippingMethodName": "Courier",
              "deliveryMethod": { "__typename": "ShippingMethod", "id": "sm-1", "name": "Courier" },
              "total": { "gross": { "amount": 5.00, "currency": "USD" } }
            }
        """.trimIndent()
        val responseJson = """
            {
              "me": {
                "id": "${buyerId.value}",
                "orders": {
                  "totalCount": 2,
                  "pageInfo": { "hasNextPage": false, "endCursor": "c2" },
                  "edges": [
                    { "cursor": "c1", "node": $ord1 },
                    { "cursor": "c2", "node": $ord2WithoutLines }
                  ]
                }
              }
            }
        """.trimIndent()

        val dto = ordersTestJson.decodeFromString(SaleorOrdersHistoryResponseDto.serializer(), responseJson)
        val page = SaleorOrderMapper.mapHistoryPage(dto, expectedOwnerId = buyerId, afterCursor = null)

        assertEquals(listOf("T3JkZXI6MQ==", "T3JkZXI6Mg=="), page.items.map { it.orderId })
        val meta1 = page.metadataByOrderId["T3JkZXI6MQ=="]!!
        assertEquals("1042", meta1.displayNumber)
        assertEquals("2027-01-01T10:00:00+00:00", meta1.createdAtIso)
        assertEquals(1, meta1.lineCount)
        assertEquals("1K Central", meta1.storeName)

        val meta2 = page.metadataByOrderId["T3JkZXI6Mg=="]!!
        assertEquals("1043", meta2.displayNumber)
        assertEquals("2027-01-02T14:30:00+00:00", meta2.createdAtIso)
        assertNull(meta2.lineCount)
        assertNull(meta2.storeName)
    }
}
