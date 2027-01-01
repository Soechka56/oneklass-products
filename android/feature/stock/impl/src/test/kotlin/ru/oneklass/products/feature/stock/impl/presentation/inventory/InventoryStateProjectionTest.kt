package ru.oneklass.products.feature.stock.impl.presentation.inventory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.StoreId

class InventoryStateProjectionTest {
    private val storeA = StoreId("store-a")
    private val storeB = StoreId("store-b")

    @Test
    fun `formatQuantityNumber formats zero small large and keeps non-breaking spaces`() {
        val cases = listOf(
            0 to "0",
            7 to "7",
            999 to "999",
            1000 to "1\u00A0000",
            1250 to "1\u00A0250",
            1_250_000 to "1\u00A0250\u00A0000"
        )
        cases.forEach { (input, expected) ->
            assertEquals(expected, formatQuantityNumber(input))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `formatQuantityNumber rejects negative values`() {
        formatQuantityNumber(-1)
    }

    @Test
    fun `exact zero remains distinct from unknown quantity`() {
        val zeroItem = samplePosition(variantId = "v-zero", warehouseAvailable = StockQuantity.Exact(0))
        val unknownItem = samplePosition(variantId = "v-unknown", warehouseAvailable = StockQuantity.Unknown)

        assertTrue(zeroItem.warehouseAvailable is StockQuantity.Exact)
        assertEquals(0, (zeroItem.warehouseAvailable as StockQuantity.Exact).value)
        assertTrue(unknownItem.warehouseAvailable is StockQuantity.Unknown)
        assertNull(unknownItem.warehouseOnHand)
        assertNull(unknownItem.reserved)
    }

    @Test
    fun `channel quantity does not populate unknown warehouse quantity`() {
        val item = samplePosition(
            variantId = "v-channel-only",
            warehouseAvailable = StockQuantity.Unknown,
            channelQuantityAvailable = StockQuantity.Exact(50),
            isChannelQuantityCapped = true
        )

        assertEquals(StockQuantity.Unknown, item.warehouseAvailable)
        assertEquals(StockQuantity.Exact(50), item.channelQuantityAvailable)
        assertTrue(item.isChannelQuantityCapped)
    }

    @Test
    fun `visibleStockItems clears previous store items when active store changes`() {
        val state = StockUiState(
            activeStoreId = storeB,
            contentStoreId = storeA,
            scopeId = "gen-2:store-b",
            contentScopeId = "gen-1:store-a",
            storeStatus = StockStoreStatus.Available,
            items = listOf(samplePosition("v-1"))
        )

        assertTrue(visibleStockItems(state).isEmpty())
        assertTrue(isListScopeTransitioning(state))
    }

    @Test
    fun `visibleStockItems clears previous items when scope changes on same store`() {
        val state = StockUiState(
            activeStoreId = storeA,
            contentStoreId = storeA,
            scopeId = "gen-2:store-a",
            contentScopeId = "gen-1:store-a",
            storeStatus = StockStoreStatus.Available,
            items = listOf(samplePosition("v-1"))
        )

        assertTrue(visibleStockItems(state).isEmpty())
        assertTrue(isListScopeTransitioning(state))
    }

    @Test
    fun `visibleStockItems returns empty when store is unavailable or unselected`() {
        val statuses = listOf(
            StockStoreStatus.Unavailable("Нет доступа"),
            StockStoreStatus.SelectionRequired,
            StockStoreStatus.NoAllowedStores
        )
        statuses.forEach { status ->
            val state = StockUiState(
                activeStoreId = storeA,
                contentStoreId = storeA,
                storeStatus = status,
                items = listOf(samplePosition("v-1"))
            )
            assertTrue(visibleStockItems(state).isEmpty())
            assertFalse(isListScopeTransitioning(state))
        }
    }

    @Test
    fun `resolveWideDetailPaneState hides disappeared row and mismatched store details`() {
        val validPosition = samplePosition("v-1")
        val validDetails = StockDetailsUiState(
            storeId = storeA,
            contentStoreId = storeA,
            scopeId = "gen-1",
            contentScopeId = "gen-1",
            storeStatus = StockStoreStatus.Available,
            loadState = StockLoadState.Ready,
            position = validPosition,
            batchTracking = BatchTrackingState.Supported(
                batches = listOf(sampleBatch("b-1", BatchExpiryStatus.VALID, isSelectable = true)),
                canSelectBatch = true
            ),
            selectedBatchId = "b-1"
        )
        val readyState = StockUiState(
            activeStoreId = storeA,
            contentStoreId = storeA,
            scopeId = "gen-1",
            contentScopeId = "gen-1",
            storeStatus = StockStoreStatus.Available,
            items = listOf(validPosition),
            selectedVariantId = "v-1",
            selectedDetails = validDetails
        )

        assertEquals(WideDetailPaneState.CONTENT, resolveWideDetailPaneState(readyState))
        assertFalse(resolveWideDetailState(readyState)!!.showBackButton)

        val disappearedRow = readyState.copy(items = listOf(samplePosition("v-2")))
        assertEquals(WideDetailPaneState.MISSING_POSITION, resolveWideDetailPaneState(disappearedRow))
        assertNull(resolveWideDetailState(disappearedRow))

        val noSelection = readyState.copy(selectedVariantId = null)
        assertEquals(WideDetailPaneState.EMPTY_SELECTION, resolveWideDetailPaneState(noSelection))
        assertNull(resolveWideDetailState(noSelection))

        val mismatchedDetailsStore = readyState.copy(
            selectedDetails = validDetails.copy(contentStoreId = storeB)
        )
        assertEquals(WideDetailPaneState.MISSING_POSITION, resolveWideDetailPaneState(mismatchedDetailsStore))
        assertNull(resolveWideDetailState(mismatchedDetailsStore))

        val writingLocked = readyState.copy(isWriting = true)
        assertTrue(resolveWideDetailState(writingLocked)!!.isWriting)
    }

    @Test
    fun `resolveWideDetailState allows loading state without exposing stale batch`() {
        val row = samplePosition("v-2")
        val loadingDetails = StockDetailsUiState(
            storeId = storeA,
            contentStoreId = null,
            scopeId = "gen-1",
            contentScopeId = null,
            storeStatus = StockStoreStatus.Available,
            loadState = StockLoadState.Loading,
            position = samplePosition("v-1"),
            batchTracking = BatchTrackingState.Supported(
                batches = listOf(sampleBatch("stale", BatchExpiryStatus.VALID, isSelectable = true)),
                canSelectBatch = true
            ),
            selectedBatchId = "stale"
        )
        val state = StockUiState(
            activeStoreId = storeA,
            contentStoreId = storeA,
            scopeId = "gen-1",
            contentScopeId = "gen-1",
            storeStatus = StockStoreStatus.Available,
            items = listOf(row),
            selectedVariantId = "v-2",
            selectedDetails = loadingDetails
        )

        // При загрузке новой позиции старая позиция и партия отбрасываются.
        assertNull(resolveWideDetailState(state))

        val cleanLoading = state.copy(selectedDetails = loadingDetails.copy(position = null, selectedBatchId = null))
        val resolved = resolveWideDetailState(cleanLoading)
        assertEquals(StockLoadState.Loading, resolved?.loadState)
        assertNull(resolved?.position)
        assertNull(resolved?.selectedBatchId)
        assertEquals(BatchTrackingState.Unknown, resolved?.batchTracking)
    }

    private fun samplePosition(
        variantId: String,
        warehouseAvailable: StockQuantity = StockQuantity.Exact(10),
        channelQuantityAvailable: StockQuantity? = null,
        isChannelQuantityCapped: Boolean = false,
        isStoreUnavailable: Boolean = false
    ): StockPositionItem = StockPositionItem(
        variantId = variantId,
        productName = "Молоко пастеризованное 3,2%",
        variantName = "Бутылка 1 л",
        sku = "SKU-DAIRY-FARM-2027-0001234567890-LONG-CODE",
        unit = "шт.",
        warehouseAvailable = warehouseAvailable,
        channelQuantityAvailable = channelQuantityAvailable,
        isChannelQuantityCapped = isChannelQuantityCapped,
        isStoreUnavailable = isStoreUnavailable
    )

    private fun sampleBatch(batchId: String, expiryStatus: BatchExpiryStatus, isSelectable: Boolean): StockBatchItem =
        StockBatchItem(
            batchId = batchId,
            batchNumber = "MLK-001-$batchId",
            quantity = StockQuantity.Exact(5),
            unit = "шт.",
            expiryDateLabel = "15.01.2027",
            expiryStatus = expiryStatus,
            isSelectable = isSelectable
        )
}
