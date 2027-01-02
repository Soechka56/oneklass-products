package ru.oneklass.products.feature.picking.impl.data.mapper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.picking.api.domain.model.PickingAccessDeniedException
import ru.oneklass.products.feature.picking.api.domain.model.PickingIsolationScope
import ru.oneklass.products.feature.picking.api.domain.model.PickingUnavailableException
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingOrderDetailsResponseDto
import ru.oneklass.products.feature.picking.impl.data.dto.SaleorPickingQueueResponseDto
import ru.oneklass.products.feature.picking.impl.data.pickingTestJson
import ru.oneklass.products.feature.picking.impl.data.sampleStaffOrderJson

class SaleorPickingMapperTest {
    private val defaultChannel = StoreId("default-channel")

    @Test
    fun `when mapping queue and details then server order id number lines status and capabilities match contract`() {
        val orderJson = sampleStaffOrderJson(
            id = "T3JkZXI6NDQ=",
            number = "2044",
            status = "PARTIALLY_FULFILLED",
            isPickup = true,
            fulfillmentsJson = """
                {
                  "id": "ful-1",
                  "status": "FULFILLED",
                  "trackingNumber": "TRK-44",
                  "created": "2027-01-02T09:10:00+00:00",
                  "warehouse": { "id": "wh-1", "name": "1K Central", "slug": "wh-central" }
                }
            """.trimIndent()
        )
        val queueJson = """{"orders":{"totalCount":1,"pageInfo":{"hasNextPage":true,"endCursor":"cur-1"},""" +
            """"edges":[{"node":$orderJson}]}}"""
        val queueDto = pickingTestJson.decodeFromString(SaleorPickingQueueResponseDto.serializer(), queueJson)
        val detailsDto = pickingTestJson.decodeFromString(
            SaleorPickingOrderDetailsResponseDto.serializer(),
            """{"order":$orderJson}"""
        ).order!!

        val queuePage = SaleorPickingMapper.mapQueuePage(queueDto, defaultChannel, afterCursor = null)
        val details = SaleorPickingMapper.mapOrderDetails(detailsDto, defaultChannel, expectedOrderId = "T3JkZXI6NDQ=")

        assertEquals(1, queuePage.items.size)
        assertEquals("T3JkZXI6NDQ=", queuePage.items.first().orderId)
        assertEquals("2044", queuePage.items.first().orderNumber)
        assertEquals(OrderStatus.Picking, queuePage.items.first().status)
        assertEquals(FulfillmentType.PICKUP, queuePage.items.first().fulfillmentType)
        assertEquals(Money.ofMinor(1250L, CurrencyCode("USD")), queuePage.items.first().total)
        assertEquals(PickingIsolationScope.CHANNEL_ONLY, queuePage.serverIsolationScope)
        assertFalse(queuePage.isServerWarehouseIsolationEnforced)

        assertEquals("T3JkZXI6NDQ=", details.orderId)
        assertEquals("2044", details.orderNumber)
        assertEquals(1, details.lines.size)
        val line = details.lines.first()
        assertEquals("line-1", line.lineId)
        assertEquals("Apple Juice", line.productName)
        assertEquals("SKU-JUICE-1L", line.sku)
        assertEquals(2, line.orderedQuantity)
        assertEquals(1, line.fulfilledQuantity)
        assertEquals(1, line.quantityToFulfill)
        assertEquals(1, line.allocations.size)
        assertNull(line.batchNumber)
        assertNull(line.expiryDateIso)
        assertEquals(listOf("TRK-44"), details.trackingNumbers)

        assertTrue(details.capabilities.canReadOrderQueue)
        assertTrue(details.capabilities.canReadOrderDetails)
        assertTrue(details.capabilities.canFulfillOrder)
        assertTrue(details.capabilities.canApproveFulfillment)
        assertTrue(details.capabilities.canCancelFulfillment)
        assertTrue(details.capabilities.canUpdateTracking)
        assertFalse(details.capabilities.canClaimTaskAtomically)
        assertFalse(details.capabilities.canScanBarcodePerPack)
        assertFalse(details.capabilities.canTrackBatchesAndExpiry)
        assertFalse(details.capabilities.canRecordShortageReview)
        assertFalse(details.capabilities.canVerifyPickupCode)
        assertFalse(details.capabilities.canDispatchPartnerCourier)
    }

    @Test
    fun `when mapping Saleor order statuses then rules stay identical to customer orders contract`() {
        assertStatus(
            "UNCONFIRMED",
            isPickup = true,
            expectedStatus = OrderStatus.Placed,
            expectedType = FulfillmentType.PICKUP
        )
        assertStatus(
            "UNFULFILLED",
            isPickup = false,
            expectedStatus = OrderStatus.Placed,
            expectedType = FulfillmentType.DELIVERY
        )
        assertStatus(
            status = "PARTIALLY_FULFILLED",
            isPickup = true,
            expectedStatus = OrderStatus.Picking,
            expectedType = FulfillmentType.PICKUP
        )
        assertStatus(
            status = "UNFULFILLED",
            isPickup = true,
            fulfillmentsJson = """{ "id": "f1", "status": "WAITING_FOR_APPROVAL" }""",
            expectedStatus = OrderStatus.NeedsReview,
            expectedType = FulfillmentType.PICKUP
        )
        assertStatus(
            "FULFILLED",
            isPickup = true,
            expectedStatus = OrderStatus.Issued,
            expectedType = FulfillmentType.PICKUP
        )
        assertStatus(
            "FULFILLED",
            isPickup = false,
            expectedStatus = OrderStatus.Delivered,
            expectedType = FulfillmentType.DELIVERY
        )
        assertStatus(
            "CANCELED",
            isPickup = true,
            expectedStatus = OrderStatus.Cancelled,
            expectedType = FulfillmentType.PICKUP
        )
        assertStatus(
            "EXPIRED",
            isPickup = false,
            expectedStatus = OrderStatus.Cancelled,
            expectedType = FulfillmentType.DELIVERY
        )
        assertStatus(
            status = "DRAFT",
            isPickup = true,
            expectedStatus = OrderStatus.Unknown("DRAFT"),
            expectedType = FulfillmentType.PICKUP
        )
    }

    @Test
    fun `when mapping metadata override statuses then pickup ready and explicit domain status take priority`() {
        assertStatus(
            status = "FULFILLED",
            isPickup = true,
            metadataJson = """{ "key": "oneklass_pickup_ready", "value": "true" }""",
            expectedStatus = OrderStatus.Ready,
            expectedType = FulfillmentType.PICKUP
        )
        assertStatus(
            status = "UNFULFILLED",
            isPickup = false,
            metadataJson = """{ "key": "oneklass_order_status", "value": "IN_DELIVERY" }""",
            expectedStatus = OrderStatus.InDelivery,
            expectedType = FulfillmentType.DELIVERY
        )
        assertStatus(
            status = "UNFULFILLED",
            isPickup = true,
            metadataJson = """{ "key": "oneklass_status", "value": "READY" }""",
            expectedStatus = OrderStatus.Ready,
            expectedType = FulfillmentType.PICKUP
        )
    }

    private fun assertStatus(
        status: String,
        isPickup: Boolean,
        metadataJson: String = "",
        fulfillmentsJson: String = "",
        expectedStatus: OrderStatus,
        expectedType: FulfillmentType
    ) {
        val json = sampleStaffOrderJson(
            status = status,
            isPickup = isPickup,
            metadataJson = metadataJson,
            fulfillmentsJson = fulfillmentsJson
        )
        val dto = pickingTestJson.decodeFromString(
            SaleorPickingOrderDetailsResponseDto.serializer(),
            """{"order":$json}"""
        ).order!!
        val details = SaleorPickingMapper.mapOrderDetails(dto, defaultChannel, expectedOrderId = "T3JkZXI6MTAwMQ==")
        assertEquals(expectedStatus, details.status)
        assertEquals(expectedType, details.fulfillmentType)
    }

    @Test(expected = PickingAccessDeniedException::class)
    fun `when order channel does not match requested store then mapper fails closed`() {
        val foreignOrderJson = sampleStaffOrderJson(channelSlug = "other-channel")
        val dto = pickingTestJson.decodeFromString(
            SaleorPickingOrderDetailsResponseDto.serializer(),
            """{"order":$foreignOrderJson}"""
        ).order!!

        SaleorPickingMapper.mapOrderDetails(dto, defaultChannel, expectedOrderId = "T3JkZXI6MTAwMQ==")
    }

    @Test(expected = PickingAccessDeniedException::class)
    fun `when returned order id does not match requested id then mapper fails closed`() {
        val orderJson = sampleStaffOrderJson(id = "T3JkZXI6OTk5")
        val dto = pickingTestJson.decodeFromString(
            SaleorPickingOrderDetailsResponseDto.serializer(),
            """{"order":$orderJson}"""
        ).order!!

        SaleorPickingMapper.mapOrderDetails(dto, defaultChannel, expectedOrderId = "T3JkZXI6MTAwMQ==")
    }

    @Test(expected = PickingUnavailableException::class)
    fun `when pagination returns repeating cursor then mapper rejects loop`() {
        val orderJson = sampleStaffOrderJson()
        val raw = """{"orders":{"totalCount":2,"pageInfo":{"hasNextPage":true,"endCursor":"same-cur"},""" +
            """"edges":[{"node":$orderJson}]}}"""
        val queueDto = pickingTestJson.decodeFromString(SaleorPickingQueueResponseDto.serializer(), raw)

        SaleorPickingMapper.mapQueuePage(queueDto, defaultChannel, afterCursor = "same-cur")
    }
}
