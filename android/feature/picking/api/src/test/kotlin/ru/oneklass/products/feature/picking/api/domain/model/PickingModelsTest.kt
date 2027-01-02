package ru.oneklass.products.feature.picking.api.domain.model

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

class PickingModelsTest {
    @Test
    fun `when inspecting default Saleor capabilities then supported and unsupported operations are explicit`() {
        val caps = PickingServerCapabilities.SALEOR_DEFAULT

        assertEquals(PickingIsolationScope.CHANNEL_ONLY, caps.serverIsolationScope)
        assertFalse(caps.isServerWarehouseIsolationEnforced)
        assertTrue(caps.canReadOrderQueue)
        assertTrue(caps.canReadOrderDetails)
        assertTrue(caps.canFulfillOrder)
        assertTrue(caps.canApproveFulfillment)
        assertTrue(caps.canCancelFulfillment)
        assertTrue(caps.canUpdateTracking)
        assertFalse(caps.canClaimTaskAtomically)
        assertFalse(caps.canScanBarcodePerPack)
        assertFalse(caps.canTrackBatchesAndExpiry)
        assertFalse(caps.canRecordShortageReview)
        assertFalse(caps.canVerifyPickupCode)
        assertFalse(caps.canDispatchPartnerCourier)
    }

    @Test
    fun `when checking store membership then mismatched channel or store fails closed`() {
        val summary = PickingOrderSummary(
            orderId = "T3JkZXI6MQ==",
            orderNumber = "1001",
            storeId = StoreId("default-channel"),
            channelSlug = "default-channel",
            status = OrderStatus.Placed,
            fulfillmentType = FulfillmentType.PICKUP,
            createdAtIso = "2027-01-02T09:00:00+00:00",
            isPaid = true,
            total = Money.ofMinor(500L, CurrencyCode.RUB)
        )

        assertTrue(summary.belongsToStore(StoreId("default-channel")))
        assertFalse(summary.belongsToStore(StoreId("other-channel")))
        assertFalse(summary.copy(channelSlug = "other-channel").belongsToStore(StoreId("default-channel")))
    }

    @Test
    fun `when creating picking line without batch source then batch and expiry stay null`() {
        val line = PickingOrderLine(
            lineId = "line-1",
            productName = "Молоко 3,2%",
            orderedQuantity = 3,
            fulfilledQuantity = 1
        )

        assertEquals(2, line.quantityToFulfill)
        assertNull(line.batchNumber)
        assertNull(line.expiryDateIso)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when queue page has next page without cursor then construction fails`() {
        PickingQueuePage(
            storeId = StoreId("default-channel"),
            items = emptyList(),
            nextCursor = null,
            hasNextPage = true
        )
    }

    @Test
    fun `when constructing fulfill request with valid inputs then fields are preserved`() {
        val request = PickingFulfillRequest(
            orderId = "T3JkZXI6MQ==",
            lines = listOf(
                PickingFulfillLineRequest(
                    orderLineId = "line-1",
                    stocks = listOf(PickingFulfillLineStock(warehouseId = "wh-1", quantity = 2))
                )
            ),
            notifyCustomer = true,
            allowStockToBeExceeded = false,
            trackingNumber = "TRK-100"
        )

        assertEquals("T3JkZXI6MQ==", request.orderId)
        assertEquals(1, request.lines.size)
        assertEquals(2, request.lines.first().stocks.first().quantity)
        assertEquals("TRK-100", request.trackingNumber)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when fulfill stock quantity is zero then construction fails`() {
        PickingFulfillLineStock(warehouseId = "wh-1", quantity = 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when fulfill stock warehouseId is blank then construction fails`() {
        PickingFulfillLineStock(warehouseId = " ", quantity = 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when fulfill request has empty lines then construction fails`() {
        PickingFulfillRequest(orderId = "T3JkZXI6MQ==", lines = emptyList())
    }
}
