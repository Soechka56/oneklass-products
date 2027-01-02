package ru.oneklass.products.feature.stock.api.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.StoreId

class StockModelsTest {
    @Test
    fun `when comparing exact zero and unknown stock amounts then they are strictly distinct`() {
        val zero: StockAmount = StockAmount.Exact(0)
        val unknown: StockAmount = StockAmount.Unknown

        assertNotEquals(zero, unknown)
        assertTrue(zero is StockAmount.Exact)
        assertEquals(0, (zero as StockAmount.Exact).value)
        assertTrue(unknown is StockAmount.Unknown)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when exact amount is negative then construction fails`() {
        StockAmount.Exact(-1)
    }

    @Test
    fun `when creating position and page then batches are unsupported and warehouse isolation is false`() {
        val position = StockPosition(
            stockId = "stk-1",
            variantId = "var-1",
            productId = "prod-1",
            productName = "Кефир 2,5%"
        )
        val page = StockInventoryPage(
            storeId = StoreId("default-channel"),
            items = listOf(position),
            nextCursor = null,
            hasNextPage = false
        )

        assertTrue(position.batchSource is StockBatchSource.Unsupported)
        assertEquals(StockAmount.Unknown, position.onHand)
        assertEquals(StockAmount.Unknown, position.totalReserved)
        assertEquals(StockAmount.Unknown, position.available)
        assertFalse(page.isServerWarehouseIsolationEnforced)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `when inventory page has next page without cursor then construction fails`() {
        StockInventoryPage(
            storeId = StoreId("default-channel"),
            items = emptyList(),
            nextCursor = null,
            hasNextPage = true
        )
    }
}
