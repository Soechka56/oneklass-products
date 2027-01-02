package ru.oneklass.products.feature.stock.impl.data.mapper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.stock.api.domain.model.StockAmount
import ru.oneklass.products.feature.stock.api.domain.model.StockBatchSource
import ru.oneklass.products.feature.stock.api.domain.model.StockUnavailableException
import ru.oneklass.products.feature.stock.impl.data.dto.SaleorStocksResponseDto
import ru.oneklass.products.feature.stock.impl.data.sampleStockNodeJson
import ru.oneklass.products.feature.stock.impl.data.stockTestJson
import ru.oneklass.products.feature.stock.impl.presentation.inventory.BatchTrackingState
import ru.oneklass.products.feature.stock.impl.presentation.inventory.DefaultStockMessageProvider
import ru.oneklass.products.feature.stock.impl.presentation.inventory.StockQuantity
import ru.oneklass.products.feature.stock.impl.presentation.inventory.StockUiMapper

class SaleorStockMapperTest {
    private val storeA = StoreId("default-channel")

    @Test
    fun `when mapping exact zero and overallocated stocks then onHand reserved available and cap are accurate`() {
        val exactNode = sampleStockNodeJson(
            id = "stk-exact",
            variantId = "var-exact",
            quantity = 10,
            quantityAllocated = 3,
            quantityReserved = 2,
            channelQuantityAvailable = 50
        )
        val zeroNode = sampleStockNodeJson(
            id = "stk-zero",
            variantId = "var-zero",
            quantity = 0,
            quantityAllocated = 0,
            quantityReserved = 0,
            channelQuantityAvailable = 0
        )
        val overallocatedNode = sampleStockNodeJson(
            id = "stk-over",
            variantId = "var-over",
            quantity = 2,
            quantityAllocated = 4,
            quantityReserved = 1,
            channelQuantityAvailable = 0
        )
        val page = decodePage(listOf(exactNode, zeroNode, overallocatedNode), storeA)

        assertFalse(page.isServerWarehouseIsolationEnforced)
        val exact = page.items[0]
        assertEquals(StockAmount.Exact(10), exact.onHand)
        assertEquals(StockAmount.Exact(3), exact.allocated)
        assertEquals(StockAmount.Exact(2), exact.reserved)
        assertEquals(StockAmount.Exact(5), exact.totalReserved)
        assertEquals(StockAmount.Exact(5), exact.available)
        assertEquals(StockAmount.Exact(50), exact.channelQuantityAvailable)
        assertTrue(exact.isChannelQuantityCapped)
        assertTrue(exact.batchSource is StockBatchSource.Unsupported)

        val zero = page.items[1]
        assertEquals(StockAmount.Exact(0), zero.onHand)
        assertEquals(StockAmount.Exact(0), zero.totalReserved)
        assertEquals(StockAmount.Exact(0), zero.available)
        assertFalse(zero.isChannelQuantityCapped)

        assertEquals(StockAmount.Exact(0), page.items[2].available)
        assertEquals(StockQuantity.Exact(5), StockUiMapper.mapPositionItem(exact).warehouseAvailable)
        assertTrue(
            StockUiMapper.mapBatchTracking(exact.batchSource, DefaultStockMessageProvider)
                is BatchTrackingState.Unsupported
        )
    }

    @Test
    fun `when quantity or reserve fields are null then mapper keeps Unknown instead of zero or channel cap`() {
        val unknownQuantityNode = sampleStockNodeJson(
            id = "stk-unknown-qty",
            variantId = "var-unknown-qty",
            quantity = null,
            quantityAllocated = 2,
            quantityReserved = 1,
            channelQuantityAvailable = 50
        )
        val unknownReserveNode = sampleStockNodeJson(
            id = "stk-unknown-res",
            variantId = "var-unknown-res",
            quantity = 15,
            quantityAllocated = null,
            quantityReserved = null,
            channelQuantityAvailable = 15
        )
        val page = decodePage(listOf(unknownQuantityNode, unknownReserveNode), storeA)

        val unknownQty = page.items[0]
        assertEquals(StockAmount.Unknown, unknownQty.onHand)
        assertEquals(StockAmount.Exact(3), unknownQty.totalReserved)
        assertEquals(StockAmount.Unknown, unknownQty.available)
        assertEquals(StockAmount.Exact(50), unknownQty.channelQuantityAvailable)
        assertTrue(unknownQty.isChannelQuantityCapped)
        assertEquals(StockQuantity.Unknown, StockUiMapper.mapPositionItem(unknownQty).warehouseAvailable)

        val unknownRes = page.items[1]
        assertEquals(StockAmount.Exact(15), unknownRes.onHand)
        assertEquals(StockAmount.Unknown, unknownRes.allocated)
        assertEquals(StockAmount.Unknown, unknownRes.reserved)
        assertEquals(StockAmount.Unknown, unknownRes.totalReserved)
        assertEquals(StockAmount.Unknown, unknownRes.available)
    }

    @Test
    fun `when multiple warehouses exist in channel then isolation flag stays false and variants deduplicate`() {
        val wh1Node = sampleStockNodeJson(
            id = "stk-1",
            variantId = "var-1",
            quantity = 4,
            quantityAllocated = 0,
            quantityReserved = 0,
            warehouseId = "wh-1",
            warehouseName = "Warehouse One",
            warehouseSlug = "wh-1"
        )
        val wh2Node = sampleStockNodeJson(
            id = "stk-2",
            variantId = "var-1",
            quantity = 9,
            quantityAllocated = 1,
            quantityReserved = 0,
            warehouseId = "wh-2",
            warehouseName = "Warehouse Two",
            warehouseSlug = "wh-2"
        )
        val page = decodePage(listOf(wh1Node, wh2Node), StoreId("wh-2"))

        assertFalse(page.isServerWarehouseIsolationEnforced)
        assertEquals(2, page.warehouses.size)
        assertEquals(1, page.items.size)
        assertEquals("wh-2", page.items.first().warehouse?.slug)
        assertEquals(StockAmount.Exact(8), page.items.first().available)
    }

    @Test(expected = StockUnavailableException::class)
    fun `when stock quantity is negative then mapper fails unavailable`() {
        decodePage(listOf(sampleStockNodeJson(quantity = -1)), storeA)
    }

    private fun decodePage(nodes: List<String>, storeId: StoreId) = SaleorStockMapper.mapInventoryPage(
        response = stockTestJson.decodeFromString(
            SaleorStocksResponseDto.serializer(),
            """{"stocks":{"totalCount":${nodes.size},"pageInfo":{"hasNextPage":false,"endCursor":"c"},""" +
                """"edges":[${nodes.joinToString(",") { """{"node":$it}""" }}]}}"""
        ),
        storeId = storeId,
        afterCursor = null
    )
}
