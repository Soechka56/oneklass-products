package ru.oneklass.products.feature.orders.api.domain.model

import org.junit.Assert.assertEquals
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
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when history page hasNextPage is true without cursor then construction fails`() {
        OrderHistoryPage(items = emptyList(), nextCursor = null, hasNextPage = true)
    }
}
