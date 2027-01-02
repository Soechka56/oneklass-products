package ru.oneklass.products.feature.orders.api.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.model.OrderStatus
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.feature.orders.api.domain.repository.OrderSummary

class OrderModelsTest {

    @Test
    fun `when history page has next page with non-blank cursor then construction succeeds`() {
        val summary = OrderSummary(
            orderId = "ord-1",
            ownerId = UserId("buyer-1"),
            storeId = StoreId("store-1"),
            fulfillment = FulfillmentType.PICKUP,
            status = OrderStatus.Placed,
            total = Money.ofMinor(199L, CurrencyCode("USD"))
        )
        val page =
            OrderHistoryPage(items = listOf(summary), nextCursor = "cursor-1", hasNextPage = true, totalCount = 2)

        assertEquals(1, page.items.size)
        assertEquals("cursor-1", page.nextCursor)
        assertEquals(emptyMap<String, OrderHistoryItemMeta>(), page.metadataByOrderId)
    }

    @Test
    fun `when history page carries item metadata then metadata is preserved per orderId`() {
        val summary = OrderSummary(
            orderId = "T3JkZXI6MQ==",
            ownerId = UserId("buyer-1"),
            storeId = StoreId("store-1"),
            fulfillment = FulfillmentType.PICKUP,
            status = OrderStatus.Placed,
            total = Money.ofMinor(199L, CurrencyCode("USD"))
        )
        val meta = OrderHistoryItemMeta(
            displayNumber = "1042",
            createdAtIso = "2027-01-01T10:00:00+00:00",
            lineCount = 3,
            storeName = "1K Central"
        )
        val page = OrderHistoryPage(
            items = listOf(summary),
            nextCursor = null,
            hasNextPage = false,
            totalCount = 1,
            metadataByOrderId = mapOf(summary.orderId to meta)
        )

        assertEquals(meta, page.metadataByOrderId[summary.orderId])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when item metadata has negative lineCount then construction fails`() {
        OrderHistoryItemMeta(lineCount = -1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when history page hasNextPage is true without cursor then construction fails`() {
        OrderHistoryPage(items = emptyList(), nextCursor = null, hasNextPage = true)
    }

    @Test
    fun `when checking shortage proposal empty composition and capabilities then rules hold`() {
        val rub = CurrencyCode.RUB
        val milkLine = OrderLineItem(
            lineId = "l-milk",
            productName = "Молоко",
            orderedQuantity = 2,
            unitPrice = Money.ofMinor(1000L, rub),
            totalPrice = Money.ofMinor(2000L, rub)
        )
        val breadLine = OrderLineItem(
            lineId = "l-bread",
            productName = "Хлеб",
            orderedQuantity = 1,
            unitPrice = Money.ofMinor(500L, rub),
            totalPrice = Money.ofMinor(500L, rub)
        )
        val allZeroProposal = OrderShortageProposal(
            changedLines = listOf(
                OrderShortageLineDiff(
                    lineId = "l-milk",
                    productName = "Молоко",
                    orderedQuantity = 2,
                    availableQuantity = 0
                )
            ),
            originalTotal = Money.ofMinor(2000L, rub),
            recalculatedTotal = Money.ofMinor(0L, rub)
        )
        assertTrue(allZeroProposal.isCompositionEmpty(listOf(milkLine)))
        assertFalse(allZeroProposal.isCompositionEmpty(listOf(milkLine, breadLine)))
        assertTrue(allZeroProposal.isCompositionEmpty())

        val partialProposal = allZeroProposal.copy(
            changedLines = listOf(
                OrderShortageLineDiff(
                    lineId = "l-milk",
                    productName = "Молоко",
                    orderedQuantity = 2,
                    availableQuantity = 1
                )
            ),
            recalculatedTotal = Money.ofMinor(1000L, rub)
        )
        assertFalse(partialProposal.isCompositionEmpty(listOf(milkLine)))

        val defaults = OrderServerCapabilities.SALEOR_DEFAULT
        assertFalse(defaults.canRespondToShortage)
        assertFalse(defaults.canCancelOrder)
        assertFalse(defaults.canIssuePickupCode)
        assertFalse(defaults.hasDeliveryPartnerApi)
    }
}
